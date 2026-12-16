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
import org.gradle.internal.UncheckedException;
import org.gradle.internal.serialize.Serializer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;

/**
 * A persistent map from keys to values in one file: an {@link BTreeIndex} over 64 bit key hashes, pointing at {@link BTreeDataBlocks}.
 * Every put and remove writes its changes to the file before it returns. A damaged file is discarded and rebuilt empty.
 * The file format is the one of all earlier Gradle versions; the file starts with the {@link BTreeFreeList}, followed by the {@link BTreeHeaderBlock}.
 */
public class BTreePersistentIndexedCache<K, V> {
    private static final Logger LOGGER = LoggerFactory.getLogger(BTreePersistentIndexedCache.class);

    // About 330 full index blocks of 512 entries
    static final long NODE_CACHE_BYTES = 4L * 1024 * 1024;

    private final File cacheFile;
    private final BTreeKeyHasher<K> keyHasher;
    private final BTreeFile file;
    private final BTreeFreeList freeList;
    private final BTreeIndexNodeStore nodes;
    private final BTreeIndex tree;
    private final BTreeDataBlocks<V> dataBlocks;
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

    @SuppressWarnings("this-escape")
    BTreePersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer,
                                short maxChildIndexEntries, int maxFreeListEntries, long nodeCacheBytes) {
        this.cacheFile = cacheFile;
        this.keyHasher = new BTreeKeyHasher<K>(keySerializer);
        this.file = new BTreeFile(cacheFile);
        this.freeList = new BTreeFreeList(file, maxFreeListEntries);
        this.nodes = new BTreeIndexNodeStore(file, freeList, maxChildIndexEntries, nodeCacheBytes);
        this.tree = new BTreeIndex(nodes, maxChildIndexEntries);
        this.dataBlocks = new BTreeDataBlocks<V>(file, freeList, valueSerializer);
        try {
            open();
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(new IOException(String.format("Could not open %s.", this), e), true);
        }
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
        if (isNewFile) {
            freeList.create();
            nodes.create();
            flush();
        } else {
            freeList.open();
            nodes.open();
        }
    }

    private long hash(K key) throws Exception {
        return keyHasher.getHashCode(key);
    }

    @Nullable
    public V get(K key) {
        try {
            try {
                BTreeIndexPath path = tree.find(hash(key));
                V value = null;
                if (path.isFound()) {
                    value = dataBlocks.read(path.data());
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
            long movedTo = dataBlocks.overwrite(path.data(), length);
            if (movedTo == BTreeDataBlocks.IN_PLACE) {
                flush();
                return;
            }
            tree.put(path, hash, movedTo);
        } else {
            tree.put(path, hash, dataBlocks.writeNew(length));
        }
        flush();
    }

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
        long dataPos = path.data();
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

    @VisibleForTesting
    BTreeFile file() {
        return file;
    }
}
