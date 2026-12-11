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

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * The index nodes in the file and in memory: loads and caches them, places and frees them, and writes the changed ones
 * together with the free list and the header block, which points at the root node.
 */
final class BTreeIndexNodeStore {
    private final BTreeFile file;
    private final BTreeFreeList freeList;
    private final BTreeIndexNodeCache cache;
    private final short maxEntries;
    private final List<BTreeIndexNode> changed = new ArrayList<>();
    // Allocated on first use and dropped on close: a build holds many cache instances, most of them idle
    private byte @Nullable [] readBuffer;
    // Stays null when the cache could neither be opened nor rebuilt
    private @Nullable BTreeHeaderBlock header;

    BTreeIndexNodeStore(BTreeFile file, BTreeFreeList freeList, short maxEntries, long cacheBytes) {
        this.file = file;
        this.freeList = freeList;
        this.maxEntries = maxEntries;
        this.cache = new BTreeIndexNodeCache(cacheBytes);
    }

    /**
     * Places the header and an empty root node in a new file, after the free list.
     */
    void create() throws IOException {
        long headerPos = freeList.allocate(BTreeHeaderBlock.USED_SIZE);
        BTreeHeaderBlock header = BTreeHeaderBlock.create(headerPos, freeList.allocatedSize());
        this.header = header;
        header.setRootPos(allocate().pos);
    }

    void open() throws IOException {
        header = readHeader();
    }

    /**
     * Reads the header from the file again, ignoring the one in memory.
     */
    BTreeHeaderBlock readHeader() throws IOException {
        return BTreeHeaderBlock.read(file, freeList.rootBlockSize(), maxEntries);
    }

    boolean hasHeader() {
        return header != null;
    }

    long rootPos() {
        return requireNonNull(header).rootPos();
    }

    void setRootPos(long pos) {
        requireNonNull(header).setRootPos(pos);
    }

    BTreeIndexNode load(long pos) throws IOException {
        BTreeIndexNode node = cache.get(pos);
        if (node == null) {
            node = BTreeIndexNode.read(file, pos, readBuffer(), maxEntries);
            cache.put(node);
        }
        return node;
    }

    BTreeIndexNode allocate() throws IOException {
        long pos = freeList.allocate(BTreeIndexNode.usedSize(maxEntries));
        BTreeIndexNode node = BTreeIndexNode.empty(0);
        node.pos = pos;
        node.blockSize = freeList.allocatedSize();
        node.markNew();
        changed(node);
        cache.put(node);
        return node;
    }

    void discard(BTreeIndexNode node) throws IOException {
        node.markRemoved();
        cache.remove(node);
        freeList.free(node.pos, node.blockSize);
    }

    void changed(BTreeIndexNode node) {
        if (!node.isDirty()) {
            node.markDirty();
            changed.add(node);
        }
    }

    CorruptedCacheException corrupted(long pos) {
        return file.corrupted(BTreeIndexNode.NAME, pos);
    }

    void flush() throws IOException {
        // A crash between two writes must not leave a pointer to a block that is not written yet,
        // nor a block that is in use and free at once
        freeList.flushNew();
        writeChanged(true);
        if (freeList.hasOnlyFreed()) {
            writeChanged(false);
            freeList.flushChanged();
        } else {
            freeList.flushChanged();
            writeChanged(false);
        }
        changed.clear();
        BTreeHeaderBlock header = this.header;
        if (header != null && header.isDirty()) {
            header.write(file, maxEntries);
        }
        cache.trim();
    }

    /**
     * Applies the memory bound of the node cache. Call only between operations, when no node is in use.
     */
    void trim() {
        cache.trim();
    }

    /**
     * Forgets the nodes in memory. The header stays, for {@link #hasHeader()}.
     */
    void close() {
        cache.clear();
        changed.clear();
        readBuffer = null;
    }

    void discardAll() {
        changed.clear();
        cache.clear();
        header = null;
    }

    private void writeChanged(boolean onlyNew) throws IOException {
        for (int i = 0; i < changed.size(); i++) {
            BTreeIndexNode node = changed.get(i);
            if (node.isToBeWritten() && (!onlyNew || node.isNew())) {
                node.write(file, BTreeIndexNode.NAME);
                cache.resized(node);
            }
        }
    }

    private byte[] readBuffer() {
        byte[] buffer = readBuffer;
        if (buffer == null) {
            buffer = new byte[BTreeIndexNode.readBufferSize(maxEntries)];
            readBuffer = buffer;
        }
        return buffer;
    }
}
