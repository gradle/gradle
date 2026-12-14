/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gradle.cache.internal.btree;

import com.google.common.annotations.VisibleForTesting;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Rewrites a cache file without its free space: copies the entries in hash order into a new file next to it,
 * through the normal insert path, then moves the new file over the cache file.
 */
final class BTreeCompactor {
    private static final Logger LOGGER = LoggerFactory.getLogger(BTreeCompactor.class);

    // Compaction pays off once at least this much and at least half of the file is free blocks
    static final long MIN_FREE_BYTES = 1024 * 1024;
    private static final int COPY_BUFFER_SIZE = 64 * 1024;
    // The copy is written without write-through: it flushes its index after this many inserts
    private static final int COPY_FLUSH_INTERVAL = 128;

    private final File cacheFile;
    private final BTreeIndex tree;
    private final BTreeDataBlocks<?> dataBlocks;
    private final BTreeEntryExpiry expiry;
    private int copiesSinceFlush;

    @VisibleForTesting
    int lastCopySetLengthCalls;
    @VisibleForTesting
    @Nullable Runnable beforeMove;
    @VisibleForTesting
    BTreeFile.@Nullable WriteObserver beforeCopyWrite;

    BTreeCompactor(File cacheFile, BTreeIndex tree, BTreeDataBlocks<?> dataBlocks, BTreeEntryExpiry expiry) {
        this.cacheFile = cacheFile;
        this.tree = tree;
        this.dataBlocks = dataBlocks;
        this.expiry = expiry;
    }

    static boolean isWorthCompacting(long freeBytes, long fileEnd) {
        return freeBytes >= MIN_FREE_BYTES && freeBytes * 2 > fileEnd;
    }

    File copyFile() {
        return new File(cacheFile.getPath() + ".new");
    }

    void deleteCopy() {
        try {
            Files.deleteIfExists(copyFile().toPath());
        } catch (IOException e) {
            LOGGER.debug("Could not delete {}.", copyFile(), e);
        }
    }

    /**
     * Copies the entries into the empty cache {@code copy} and closes it. On failure, deletes it.
     */
    void copyEntries(BTreePersistentIndexedCache<?, ?> copy, long expectedBytes, boolean dropExpired) throws Exception {
        BTreeFile target = copy.file();
        long liveBytes = Math.max(0, expectedBytes);
        copiesSinceFlush = 0;
        boolean isCopied = false;
        try {
            target.beforeWrite = beforeCopyWrite;
            target.reserve(liveBytes, Math.max(BTreeFile.FILE_GROWTH_CHUNK_SIZE, liveBytes / 4));
            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            tree.forEachEntry((hash, data) -> {
                if (!dropExpired || !expiry.isExpired(hash, data)) {
                    long copyPos = dataBlocks.copyTo(copy.dataBlocks(), tree.dataPos(data), buffer);
                    insert(copy, hash, copyPos, BTreeIndexNode.stamp(data));
                }
            });
            copy.flush();
            target.sync();
            copy.close();
            lastCopySetLengthCalls = target.setLengthCalls;
            isCopied = true;
        } finally {
            if (!isCopied) {
                target.abandon();
                deleteCopy();
            }
        }
    }

    private void insert(BTreePersistentIndexedCache<?, ?> copy, long hash, long dataPos, int stamp) throws IOException {
        BTreeIndexPath path = copy.tree().find(hash);
        if (path.isFound()) {
            throw new IllegalStateException(String.format("Duplicate key hash %d while compacting %s.", hash, copy));
        }
        copy.tree().put(path, hash, dataPos, stamp);
        if (++copiesSinceFlush == COPY_FLUSH_INTERVAL) {
            copiesSinceFlush = 0;
            copy.flush();
        }
    }

    /**
     * Moves the copy over the cache file, atomically where the file system can.
     */
    void replaceCacheFile() throws IOException {
        Runnable beforeMove = this.beforeMove;
        if (beforeMove != null) {
            beforeMove.run();
        }
        try {
            Files.move(copyFile().toPath(), cacheFile.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicMoveFailure) {
            try {
                Files.move(copyFile().toPath(), cacheFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                e.addSuppressed(atomicMoveFailure);
                throw e;
            }
        }
    }
}
