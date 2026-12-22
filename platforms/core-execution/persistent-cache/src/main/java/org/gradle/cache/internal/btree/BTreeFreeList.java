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

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * The free space of the file: a chain of blocks, starting at position 0, of (position, size) entries sorted by size.
 * A block also records the largest size held by the blocks after it, so a search can skip the chain.
 * Payload: long next block position, int largest size in the next blocks, int count, count entries of (long position, int size).
 * A freed block is listed only by {@link #flushFrees()}, once the file no longer points at it, so it is not reused by the operation that freed it.
 */
final class BTreeFreeList {
    static final byte TYPE = 0x44;
    private static final int NEXT_OFFSET = BTreeBlockImage.HEADER_SIZE;
    private static final int LARGEST_OFFSET = NEXT_OFFSET + 8;
    private static final int COUNT_OFFSET = LARGEST_OFFSET + 4;
    private static final int ENTRIES_OFFSET = COUNT_OFFSET + 4;
    private static final int ENTRY_SIZE = 12;
    private static final String BLOCK_NAME = "FreeListBlock";
    private static final long NO_NEXT = BTreeBlockImage.NO_BLOCK;

    private final BTreeFile file;
    private final int maxEntries;
    private final List<Block> dirty = new ArrayList<>();
    private final LongArrayList pendingPos = new LongArrayList();
    private final IntArrayList pendingSize = new IntArrayList();
    private @Nullable Block root;
    private int allocatedSize;
    // The block whose write stops listing the last block allocated from a free entry
    private @Nullable Block allocatedFrom;
    // The block that lists the free entry a new block of the current round of flushFrees() took
    private @Nullable Block unlistedByRound;

    BTreeFreeList(BTreeFile file, int maxEntries) {
        this.file = file;
        this.maxEntries = maxEntries;
    }

    /**
     * Writes an empty free list at the start of an empty file.
     */
    void create() throws IOException {
        Block block = new Block(maxEntries);
        block.blockSize = blockSize();
        block.pos = file.allocate(block.blockSize);
        block.markNew();
        changed(block);
        root = block;
        flush();
    }

    void open() throws IOException {
        root = load(0);
    }

    void close() {
        root = null;
        dirty.clear();
        pendingPos.clear();
        pendingSize.clear();
        allocatedFrom = null;
        unlistedByRound = null;
    }

    /**
     * The size of the first block, which the header block follows.
     */
    int rootBlockSize() {
        return root().blockSize;
    }

    /**
     * Allocates a block, from a free entry if one is large enough, else at the end of the file.
     * Returns its position; {@link #allocatedSize()} is its size, which can be larger than requested.
     */
    long allocate(int requiredSize) throws IOException {
        long pos = allocateFromEntries(requiredSize);
        if (pos < 0) {
            allocatedSize = requiredSize;
            return file.allocate(requiredSize);
        }
        return pos;
    }

    int allocatedSize() {
        return allocatedSize;
    }

    int maxEntries() {
        return maxEntries;
    }

    /**
     * The bytes in free entries and in the free list's own blocks. Reads the whole chain. Call only between operations, when no free is pending.
     */
    long totalBytes() throws IOException {
        long total = 0;
        for (Block block = root(); ; block = next(block)) {
            total += block.blockSize;
            for (int i = 0; i < block.count; i++) {
                total += block.entrySize(i);
            }
            if (block.nextPos() == NO_NEXT) {
                return total;
            }
        }
    }

    private long allocateFromEntries(int requiredSize) throws IOException {
        Block target = root();
        while (target.count == 0 || requiredSize <= target.largestInNext()) {
            if (target.nextPos() == NO_NEXT) {
                return -1;
            }
            target = next(target);
        }
        int index = target.search(requiredSize);
        if (index < 0) {
            index = -index - 1;
        }
        if (index == target.count) {
            return -1;
        }
        long pos = target.entryPos(index);
        int size = target.entrySize(index);
        if (size < requiredSize) {
            // Only possible with entries out of order
            throw file.corrupted(BLOCK_NAME, target.pos);
        }
        target.remove(index);
        changed(target);
        allocatedFrom = target;
        if (target.count == 0 && target.prev != null) {
            allocatedFrom = target.prev;
            unlink(target);
        }
        allocatedSize = size;
        return pos;
    }

    /**
     * Removes an emptied block other than the root from the chain, and frees it once the chain no longer holds it in the file.
     */
    private void unlink(Block block) throws IOException {
        Block prev = requireNonNull(block.prev);
        Block next = block.next;
        prev.setNextPos(block.nextPos());
        prev.setLargestInNext(block.largestInNext());
        prev.next = next;
        if (next != null) {
            next.prev = prev;
        }
        changed(prev);
        block.markRemoved();
        free(block.pos, block.blockSize);
    }

    void free(long pos, int size) {
        if (size > 0) {
            pendingPos.add(pos);
            pendingSize.add(size);
        }
    }

    private void insertFree(long pos, int size) throws IOException {
        Block target = root();
        while (size < target.largestInNext()) {
            target = next(target);
        }
        insert(target, pos, size);
    }

    private void insert(Block block, long pos, int size) throws IOException {
        int index = block.search(size);
        if (index < 0) {
            index = -index - 1;
        }
        block.insert(index, pos, size);
        if (block.count > maxEntries) {
            Block newBlock = new Block(maxEntries);
            newBlock.setLargestInNext(block.largestInNext());
            newBlock.setNextPos(block.nextPos());
            newBlock.prev = block;
            newBlock.next = block.next;
            if (block.next != null) {
                block.next.prev = newBlock;
            }
            block.next = newBlock;
            block.moveLowerHalfTo(newBlock);
            block.setLargestInNext(newBlock.entrySize(newBlock.count - 1));
            allocateBlock(newBlock);
            block.setNextPos(newBlock.pos);
        }
        changed(block);
    }

    /**
     * Places a new block of a round of {@link #flushFrees()}. Only one per round comes from a free entry,
     * so one write stops listing it before any block that links a new block is written.
     */
    private void allocateBlock(Block block) throws IOException {
        int size = blockSize();
        long pos = unlistedByRound == null ? allocateFromEntries(size) : -1;
        if (pos < 0) {
            block.pos = file.allocate(size);
            block.blockSize = size;
        } else {
            block.pos = pos;
            block.blockSize = allocatedSize;
            unlistedByRound = allocatedFrom;
        }
        if (block.isRemoved()) {
            // Only possible with at most 2 entries per block
            throw new IllegalStateException("A new free list block was used up by its own allocation in " + file + ".");
        }
        block.markNew();
        changed(block);
    }

    private int blockSize() {
        return ENTRIES_OFFSET + maxEntries * ENTRY_SIZE + BTreeBlockImage.TRAILER_SIZE;
    }

    private Block next(Block block) throws IOException {
        Block next = block.next;
        if (next == null) {
            long nextPos = block.nextPos();
            if (nextPos == NO_NEXT || isInChainUpTo(block, nextPos)) {
                // A new block has no position yet; the damage is reported at the root
                throw file.corrupted(BLOCK_NAME, block.pos >= 0 ? block.pos : 0);
            }
            next = load(nextPos);
            next.prev = block;
            block.next = next;
        }
        return next;
    }

    private boolean isInChainUpTo(Block last, long pos) {
        for (Block block = root; block != null; block = block.next) {
            if (!block.isRemoved() && block.pos == pos) {
                return true;
            }
            if (block == last) {
                break;
            }
        }
        return false;
    }

    private void changed(Block block) {
        if (!block.isDirty()) {
            block.markDirty();
            dirty.add(block);
        }
    }

    void flush() throws IOException {
        flushAllocations();
        flushFrees();
    }

    /**
     * Writes the blocks changed by allocations, which no longer list the allocated blocks.
     * Call before anything in the file points at those blocks.
     */
    void flushAllocations() throws IOException {
        writeDirty(false);
        dirty.clear();
    }

    /**
     * Lists the blocks freed since the last call, and writes the changed blocks.
     * Call once nothing in the file points at those blocks anymore.
     */
    void flushFrees() throws IOException {
        while (!pendingPos.isEmpty()) {
            listPendingFrees();
        }
    }

    /**
     * A block emptied by an allocation here is freed by the next round, once the chain without it is written.
     */
    private void listPendingFrees() throws IOException {
        int count = pendingPos.size();
        unlistedByRound = null;
        for (int i = 0; i < count; i++) {
            insertFree(pendingPos.getLong(i), pendingSize.getInt(i));
        }
        pendingPos.removeElements(0, count);
        pendingSize.removeElements(0, count);
        // A new block holds entries moved from the block that links to it
        writeDirty(true);
        Block unlisting = unlistedByRound;
        if (unlisting != null && unlisting.isToBeWritten()) {
            unlisting.write(file, BLOCK_NAME);
        }
        unlistedByRound = null;
        writeDirty(false);
        dirty.clear();
    }

    private void writeDirty(boolean onlyNew) throws IOException {
        for (int i = 0; i < dirty.size(); i++) {
            Block block = dirty.get(i);
            if (block.isToBeWritten() && (!onlyNew || block.isNew())) {
                block.write(file, BLOCK_NAME);
            }
        }
    }

    private Block root() {
        Block root = this.root;
        if (root == null) {
            throw new IllegalStateException("Store has not been opened or has already been closed");
        }
        return root;
    }

    private Block load(long pos) throws IOException {
        byte[] head = new byte[ENTRIES_OFFSET];
        int minPayloadSize = ENTRIES_OFFSET - BTreeBlockImage.HEADER_SIZE;
        file.readBlockStart(BLOCK_NAME, TYPE, pos, head, ENTRIES_OFFSET, ENTRIES_OFFSET, minPayloadSize);
        int payloadSize = BTreeBlockImage.payloadSize(head);
        int count = BTreeBlockImage.getInt(head, COUNT_OFFSET);
        long nextPos = BTreeBlockImage.getLong(head, NEXT_OFFSET);
        if (count < 0 || count > (payloadSize - minPayloadSize) / ENTRY_SIZE || nextPos < NO_NEXT) {
            throw file.corrupted(BLOCK_NAME, pos);
        }
        Block block = new Block(Math.max(count, maxEntries));
        System.arraycopy(head, 0, block.bytes, 0, ENTRIES_OFFSET);
        int used = Block.usedSize(count);
        if (file.read(pos + ENTRIES_OFFSET, block.bytes, ENTRIES_OFFSET, used - ENTRIES_OFFSET) < used - ENTRIES_OFFSET
            || !BTreeBlockImage.hasTrailer(block.bytes, used)) {
            throw file.corrupted(BLOCK_NAME, pos);
        }
        long fileLength = file.length();
        block.count = count;
        block.pos = pos;
        block.blockSize = payloadSize + BTreeBlockImage.BLOCK_OVERHEAD;
        int previousSize = 0;
        for (int i = 0; i < count; i++) {
            long entryPos = block.entryPos(i);
            int size = block.entrySize(i);
            if (entryPos <= 0 || size <= 0 || entryPos > fileLength - size || size < previousSize) {
                throw file.corrupted(BLOCK_NAME, pos);
            }
            previousSize = size;
        }
        return block;
    }

    /**
     * A free list block. {@link #prev} and {@link #next} link the blocks loaded so far, which are a prefix of the chain in the file.
     */
    static final class Block extends BTreeBlockImage {
        int count;
        @Nullable Block prev;
        @Nullable Block next;

        Block(int capacity) {
            super(new byte[usedSize(capacity + 1)]);
            bytes[0] = TYPE;
            putLong(bytes, NEXT_OFFSET, NO_NEXT);
        }

        static int usedSize(int count) {
            return ENTRIES_OFFSET + count * ENTRY_SIZE + TRAILER_SIZE;
        }

        @Override
        int headEnd() {
            return ENTRIES_OFFSET;
        }

        @Override
        int usedSize() {
            return usedSize(count);
        }

        long nextPos() {
            return getLong(bytes, NEXT_OFFSET);
        }

        void setNextPos(long pos) {
            putLong(bytes, NEXT_OFFSET, pos);
            headChanged();
        }

        int largestInNext() {
            return getInt(bytes, LARGEST_OFFSET);
        }

        void setLargestInNext(int size) {
            putInt(bytes, LARGEST_OFFSET, size);
            headChanged();
        }

        long entryPos(int index) {
            return getLong(bytes, ENTRIES_OFFSET + index * ENTRY_SIZE);
        }

        int entrySize(int index) {
            return getInt(bytes, ENTRIES_OFFSET + index * ENTRY_SIZE + 8);
        }

        /**
         * The same search as {@link java.util.Collections#binarySearch} on a list: with equal sizes, the index found depends on the probes.
         */
        int search(int size) {
            int low = 0;
            int high = count - 1;
            while (low <= high) {
                int mid = (low + high) >>> 1;
                int midSize = entrySize(mid);
                if (midSize < size) {
                    low = mid + 1;
                } else if (midSize > size) {
                    high = mid - 1;
                } else {
                    return mid;
                }
            }
            return -(low + 1);
        }

        void insert(int index, long pos, int size) {
            ensureCapacity(usedSize(count + 1));
            int at = ENTRIES_OFFSET + index * ENTRY_SIZE;
            System.arraycopy(bytes, at, bytes, at + ENTRY_SIZE, (count - index) * ENTRY_SIZE);
            putLong(bytes, at, pos);
            putInt(bytes, at + 8, size);
            setCount(count + 1);
            changed(at, usedSize());
        }

        void remove(int index) {
            int at = ENTRIES_OFFSET + index * ENTRY_SIZE;
            System.arraycopy(bytes, at + ENTRY_SIZE, bytes, at, (count - index - 1) * ENTRY_SIZE);
            setCount(count - 1);
            changed(at, usedSize());
        }

        void moveLowerHalfTo(Block other) {
            int moved = count / 2;
            other.ensureCapacity(usedSize(moved));
            System.arraycopy(bytes, ENTRIES_OFFSET, other.bytes, ENTRIES_OFFSET, moved * ENTRY_SIZE);
            other.setCount(moved);
            System.arraycopy(bytes, ENTRIES_OFFSET + moved * ENTRY_SIZE, bytes, ENTRIES_OFFSET, (count - moved) * ENTRY_SIZE);
            setCount(count - moved);
            changed(ENTRIES_OFFSET, usedSize());
        }

        private void setCount(int count) {
            this.count = count;
            putInt(bytes, COUNT_OFFSET, count);
            headChanged();
        }
    }
}
