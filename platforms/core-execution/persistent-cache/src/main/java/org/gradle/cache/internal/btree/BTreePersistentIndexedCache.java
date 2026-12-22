/*
 * Copyright 2010 the original author or authors.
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
import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.gradle.cache.internal.indexed.PersistentIndexedCache;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.serialize.Serializer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

/**
 * A persistent map from keys to values in one file: an {@link BTreeIndex} over 64 bit key hashes, pointing at {@link BTreeDataBlocks}.
 * Every put and remove writes its changes to the file before it returns. A damaged file is discarded and rebuilt empty.
 * The file format is the one of all earlier Gradle versions; the file starts with the {@link BTreeFreeList}, followed by the {@link BTreeHeaderBlock}.
 * With expiry, an entry that was not used for more than the given number of cache days is removed by a later {@link #expireAndCompact()}, see {@link BTreeEntryExpiry}.
 */
public class BTreePersistentIndexedCache<K, V> implements PersistentIndexedCache<K, V> {
    private static final Logger LOGGER = LoggerFactory.getLogger(BTreePersistentIndexedCache.class);

    // About 330 full index blocks of 512 entries
    static final long NODE_CACHE_BYTES = 4L * 1024 * 1024;

    private final File cacheFile;
    private final Serializer<K> keySerializer;
    private final Serializer<V> valueSerializer;
    private final BTreeKeyHasher<K> keyHasher;
    private final BTreeFile file;
    private final BTreeFreeList freeList;
    private final BTreeIndexNodeStore nodes;
    private final BTreeIndex tree;
    private final BTreeDataBlocks<V> dataBlocks;
    private final BTreeEntryExpiry expiry;
    private final BTreeCompactor compactor;
    private boolean open;
    @VisibleForTesting
    int rebuilds;

    public BTreePersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer) {
        this(cacheFile, keySerializer, valueSerializer, (short) 512, 512);
    }

    public BTreePersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer,
                                       short maxChildIndexEntries, int maxFreeListEntries) {
        this(cacheFile, keySerializer, valueSerializer, maxChildIndexEntries, maxFreeListEntries, NODE_CACHE_BYTES);
    }

    /**
     * {@code unusedEntryExpiryDays} 0 keeps entries until they are removed. A file with expiry cannot be read without it,
     * so only version-specific caches may use it, see {@link org.gradle.cache.IndexedCacheParameters#withUnusedEntryExpiry}.
     */
    public BTreePersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer, int unusedEntryExpiryDays) {
        this(cacheFile, keySerializer, valueSerializer, (short) 512, 512, NODE_CACHE_BYTES, unusedEntryExpiryDays, BTreePersistentIndexedCache::currentEpochDay);
    }

    BTreePersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer,
                                short maxChildIndexEntries, int maxFreeListEntries, long nodeCacheBytes) {
        this(cacheFile, keySerializer, valueSerializer, maxChildIndexEntries, maxFreeListEntries, nodeCacheBytes, 0, BTreePersistentIndexedCache::currentEpochDay);
    }

    @SuppressWarnings("this-escape")
    BTreePersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer,
                                short maxChildIndexEntries, int maxFreeListEntries, long nodeCacheBytes,
                                int unusedEntryExpiryDays, IntSupplier currentEpochDay) {
        if (unusedEntryExpiryDays < 0) {
            throw new IllegalArgumentException("Expiry days must not be negative: " + unusedEntryExpiryDays);
        }
        this.cacheFile = cacheFile;
        this.keySerializer = keySerializer;
        this.valueSerializer = valueSerializer;
        this.keyHasher = new BTreeKeyHasher<K>(keySerializer);
        this.file = new BTreeFile(cacheFile);
        this.freeList = new BTreeFreeList(file, maxFreeListEntries);
        this.nodes = new BTreeIndexNodeStore(file, freeList, maxChildIndexEntries, nodeCacheBytes);
        this.tree = new BTreeIndex(nodes, maxChildIndexEntries, unusedEntryExpiryDays > 0);
        this.dataBlocks = new BTreeDataBlocks<V>(file, freeList, valueSerializer);
        this.expiry = new BTreeEntryExpiry(new BTreeExpiryClock(unusedEntryExpiryDays, currentEpochDay), file, tree, dataBlocks, this::flush, this);
        this.compactor = new BTreeCompactor(cacheFile, tree, dataBlocks, expiry);
        try {
            open();
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(new IOException(String.format("Could not open %s.", this), e), true);
        }
    }

    private static int currentEpochDay() {
        return (int) Math.floorDiv(System.currentTimeMillis(), TimeUnit.DAYS.toMillis(1));
    }

    @Override
    public String toString() {
        return "cache " + cacheFile.getName() + " (" + cacheFile + ")";
    }

    private void open() throws Exception {
        LOGGER.debug("Opening {}", this);
        boolean isCompleted = false;
        try {
            try {
                doOpen();
            } catch (CorruptedCacheException e) {
                rebuild();
            }
            isCompleted = true;
        } finally {
            if (!isCompleted) {
                closeAfterFailure();
            }
        }
    }

    private void doOpen() throws Exception {
        open = true;
        boolean isNewFile = file.open();
        if (file.isWritable()) {
            compactor.deleteCopy();
        }
        if (isNewFile) {
            freeList.create();
            nodes.create();
            flush();
        } else {
            freeList.open();
            nodes.open();
        }
        expiry.open(isNewFile);
    }

    private long hash(K key) throws Exception {
        return expiry.hash(keyHasher.getHashCode(key));
    }

    @Nullable
    @Override
    public V get(K key) {
        try {
            try {
                BTreeIndexPath path = tree.find(hash(key));
                V value = null;
                if (path.isFound()) {
                    value = dataBlocks.read(path.dataPos());
                    expiry.touchIfDue(path);
                }
                nodes.trim();
                return value;
            } catch (CorruptedCacheException e) {
                rebuild();
                return null;
            }
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(new IOException(String.format("Could not read entry '%s' from %s.", key, this), e), true);
        }
    }

    @Override
    public void put(K key, V value) {
        boolean isCompleted = false;
        try {
            try {
                doPut(key, value);
            } catch (CorruptedCacheException e) {
                rebuild();
                if (isOpen()) {
                    doPut(key, value);
                }
            }
            isCompleted = true;
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(new IOException(String.format("Could not add entry '%s' to %s.", key, this), e), true);
        } finally {
            if (!isCompleted) {
                discardMemoryChanges();
            }
        }
    }

    private void doPut(K key, V value) throws Exception {
        long hash = hash(key);
        BTreeIndexPath path = tree.find(hash);
        int length = dataBlocks.encode(value);
        if (path.isFound()) {
            long movedTo = dataBlocks.overwrite(path.dataPos(), length);
            if (movedTo == BTreeDataBlocks.IN_PLACE) {
                expiry.touchIfDue(path);
                flush();
                return;
            }
            tree.put(path, hash, movedTo, expiry.currentStamp());
        } else {
            tree.put(path, hash, dataBlocks.writeNew(length), expiry.currentStamp());
        }
        flush();
    }

    @Override
    public void remove(K key) {
        boolean isCompleted = false;
        try {
            try {
                doRemove(hash(key));
            } catch (CorruptedCacheException e) {
                rebuild();
            }
            isCompleted = true;
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(new IOException(String.format("Could not remove entry '%s' from %s.", key, this), e), true);
        } finally {
            if (!isCompleted) {
                discardMemoryChanges();
            }
        }
    }

    private void doRemove(long hash) throws IOException {
        BTreeIndexPath path = tree.find(hash);
        if (!path.isFound()) {
            return;
        }
        long dataPos = path.dataPos();
        tree.remove(path);
        dataBlocks.free(dataPos);
        flush();
    }

    void flush() throws IOException {
        nodes.flush();
        dataBlocks.releaseLargeBuffers();
    }

    /**
     * Drops what a failed operation changed in memory and reads the file again, so that no later flush writes a half-done change.
     * Blocks the operation placed or wrote stay unused. Closes the cache if the file cannot be read.
     */
    private void discardMemoryChanges() {
        if (!open) {
            return;
        }
        try {
            nodes.close();
            freeList.close();
            tree.clearPath();
            freeList.open();
            nodes.open();
        } catch (Throwable e) {
            // The failure of the operation is the one thrown
            LOGGER.warn("{} couldn't be read again after a failed write. Closing.", this, e);
            closeAfterFailure();
        }
    }

    public void reset() {
        closeFile();
        try {
            open();
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }

    @Override
    public void close() {
        closeFile();
    }

    /**
     * Every completed operation has flushed its changes, and a failed one has discarded them, so there is nothing to write.
     */
    private void closeFile() {
        LOGGER.debug("Closing {}", this);
        if (!open) {
            return;
        }
        open = false;
        nodes.close();
        freeList.close();
        tree.clearPath();
        dataBlocks.releaseBuffers();
        keyHasher.releaseBuffers();
        try {
            file.close();
        } catch (IOException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }

    /**
     * Closes without hiding the failure being thrown.
     */
    private void closeAfterFailure() {
        try {
            closeFile();
        } catch (Throwable e) {
            LOGGER.warn("{} couldn't be closed.", this, e);
        }
    }

    public boolean isOpen() {
        return open;
    }

    private void rebuild() {
        rebuilds++;
        LOGGER.warn("{} is corrupt. Discarding.", this);
        try {
            clear();
        } catch (Exception e) {
            LOGGER.warn("{} couldn't be rebuilt. Closing.", this);
            closeFile();
        }
    }

    public void clear() {
        boolean isCompleted = false;
        try {
            nodes.discardAll();
            freeList.close();
            file.clear();
            closeFile();
            doOpen();
            isCompleted = true;
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(e);
        } finally {
            if (!isCompleted) {
                closeAfterFailure();
            }
        }
    }

    public void verify() {
        try {
            try {
                new BTreeVerifier(nodes, dataBlocks, tree).verify();
            } finally {
                nodes.trim();
            }
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(new IOException(String.format("Some problems were found when checking the integrity of %s.", this), e), true);
        }
    }

    @Override
    public void expireAndCompact() {
        if (open && nodes.hasHeader() && expiry.isSweepDue()) {
            expireUnusedEntries();
        } else {
            compact();
        }
    }

    /**
     * Removes the entries that expired, then compacts. When most of them expired, rewrites the file without them instead.
     */
    private void expireUnusedEntries() {
        try {
            LongArrayList expired = new LongArrayList();
            int entries = expiry.collectExpired(expired);
            LOGGER.debug("Expiring {} of {} entries of {}.", expired.size(), entries, this);
            if (BTreeEntryExpiry.isRewriteCheaperThanRemoval(expired.size(), entries)) {
                expiry.storeClock();
                long usedBytes = file.end() - freeList.totalBytes();
                rewrite(usedBytes / entries * (entries - expired.size()), true);
                return;
            }
            for (int i = 0; i < expired.size(); i++) {
                doRemove(expired.getLong(i));
            }
            expiry.storeClock();
            compact();
        } catch (CorruptedCacheException e) {
            rebuild();
        } catch (Exception e) {
            expiry.suspend();
            LOGGER.debug("Could not expire unused entries of {}.", this, e);
        }
    }

    /**
     * Rewrites the file without its free space when that is worth the cost.
     */
    private void compact() {
        if (!open || !nodes.hasHeader() || !file.isWritable()) {
            return;
        }
        try {
            long freeBytes = freeList.totalBytes();
            if (BTreeCompactor.isWorthCompacting(freeBytes, file.end())) {
                LOGGER.debug("Compacting {}: {} free bytes in a file of {} bytes.", this, freeBytes, file.end());
                rewrite(file.end() - freeBytes, false);
            }
        } catch (Exception e) {
            LOGGER.debug("Could not compact {}.", this, e);
        }
    }

    /**
     * The cache file stays as it was until the copy is moved over it.
     */
    private void rewrite(long expectedBytes, boolean dropExpired) throws Exception {
        File copyFile = compactor.copyFile();
        compactor.deleteCopy();
        BTreePersistentIndexedCache<K, V> copy = new BTreePersistentIndexedCache<>(copyFile, keySerializer, valueSerializer, tree.maxEntries(), freeList.maxEntries(), NODE_CACHE_BYTES);
        compactor.copyEntries(copy, expectedBytes, dropExpired);
        closeFile();
        try {
            compactor.replaceCacheFile();
        } finally {
            compactor.deleteCopy();
            open();
        }
    }

    BTreeIndex tree() {
        return tree;
    }

    BTreeDataBlocks<V> dataBlocks() {
        return dataBlocks;
    }

    @VisibleForTesting
    BTreeFile file() {
        return file;
    }

    @VisibleForTesting
    BTreeCompactor compactor() {
        return compactor;
    }

    @VisibleForTesting
    void compactUnconditionally() throws Exception {
        rewrite(file.end() - freeList.totalBytes(), false);
    }

    @VisibleForTesting
    BTreeExpiryClock expiryClock() {
        return expiry.clock();
    }

    /**
     * The cache day of the entry's last recorded use, 0 if it has none, or -1 if there is no entry.
     */
    @VisibleForTesting
    int stamp(K key) throws Exception {
        BTreeIndexPath path = tree.find(hash(key));
        return path.isFound() ? path.stamp() : -1;
    }
}
