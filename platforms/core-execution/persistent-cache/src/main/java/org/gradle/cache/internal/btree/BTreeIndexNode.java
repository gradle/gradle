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
import java.util.Arrays;

/**
 * An index block of the tree, kept as its file image. See {@link BTreeIndex} for the shape of the tree.
 * Payload: int count, count entries of (long key hash, long data, long child position), long tail position.
 * Entries are sorted by hash. Children are numbered 0 to count: child i is the one of entry i, child count is the tail.
 * Data is the position of the entry's data block. With entry expiry, the position is in the low 48 bits
 * and the cache day of the entry's last use, its stamp, in the top 16 bits.
 */
final class BTreeIndexNode extends BTreeBlockImage {
    static final String NAME = "IndexBlock";
    private static final int STAMP_SHIFT = 48;
    static final long STAMPED_POSITION_MASK = (1L << STAMP_SHIFT) - 1;
    private static final byte TYPE = 0x77;
    private static final int COUNT_OFFSET = HEADER_SIZE;
    private static final int ENTRIES_OFFSET = COUNT_OFFSET + 4;
    private static final int ENTRY_SIZE = 24;
    private static final int DATA = 8;
    private static final int CHILD = 16;
    // Room for a few inserts before a loaded node has to grow its image
    private static final int SPARE_ENTRIES = 8;

    int count;
    int cachedBytes;
    @Nullable BTreeIndexNode older;
    @Nullable BTreeIndexNode newer;

    BTreeIndexNode(byte[] bytes, int count) {
        super(bytes);
        this.count = count;
    }

    static BTreeIndexNode empty(int capacity) {
        byte[] bytes = new byte[usedSize(capacity)];
        bytes[0] = TYPE;
        BTreeIndexNode node = new BTreeIndexNode(bytes, 0);
        node.setTailUnchanged(NO_BLOCK);
        return node;
    }

    /**
     * Reads an index block. The format allows one entry more than the maximum, which a block holds just before it splits.
     */
    static BTreeIndexNode read(BTreeFile file, long pos, byte[] buffer, short maxEntries) throws IOException {
        int read = file.readBlockStart(NAME, TYPE, pos, buffer, buffer.length, ENTRIES_OFFSET, 0);
        int count = getInt(buffer, COUNT_OFFSET);
        if (count < 0 || count > maxEntries + 1) {
            throw new CorruptedCacheException(String.format("Corrupted index block with %d entries found in %s.", count, file.cacheFile()));
        }
        int used = usedSize(count);
        if (used > read || !hasTrailer(buffer, used)) {
            throw file.corrupted(NAME, pos);
        }
        BTreeIndexNode node = new BTreeIndexNode(Arrays.copyOf(buffer, imageSizeForLoad(count)), count);
        if (!node.hasValidPositions()) {
            throw file.corrupted(NAME, pos);
        }
        node.pos = pos;
        node.blockSize = payloadSize(buffer) + BLOCK_OVERHEAD;
        return node;
    }

    private boolean hasValidPositions() {
        for (int i = 0; i < count; i++) {
            if (data(i) < NO_BLOCK || child(i) < NO_BLOCK) {
                return false;
            }
        }
        return tail() >= NO_BLOCK;
    }

    /**
     * The size of a read buffer that holds any valid index block.
     */
    static int readBufferSize(short maxEntries) {
        return usedSize(maxEntries + 1);
    }

    static int usedSize(int count) {
        return ENTRIES_OFFSET + count * ENTRY_SIZE + 8 + TRAILER_SIZE;
    }

    static int imageSizeForLoad(int count) {
        return usedSize(count + SPARE_ENTRIES);
    }

    @Override
    int headEnd() {
        return ENTRIES_OFFSET;
    }

    @Override
    int usedSize() {
        return usedSize(count);
    }

    private static int offset(int index) {
        return ENTRIES_OFFSET + index * ENTRY_SIZE;
    }

    /**
     * The same search as {@link java.util.Arrays#binarySearch(long[], long)}: the index of the hash, or -(insertion point) - 1.
     */
    int search(long hash) {
        byte[] bytes = this.bytes;
        int low = 0;
        int high = count - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            long midHash = getLong(bytes, ENTRIES_OFFSET + mid * ENTRY_SIZE);
            if (midHash < hash) {
                low = mid + 1;
            } else if (midHash > hash) {
                high = mid - 1;
            } else {
                return mid;
            }
        }
        return -(low + 1);
    }

    long hash(int index) {
        return getLong(bytes, offset(index));
    }

    long data(int index) {
        return getLong(bytes, offset(index) + DATA);
    }

    static int stamp(long data) {
        return (int) (data >>> STAMP_SHIFT);
    }

    static long data(long dataPos, int stamp) {
        return dataPos | (long) stamp << STAMP_SHIFT;
    }

    long child(int index) {
        return getLong(bytes, offset(index) + CHILD);
    }

    long tail() {
        return getLong(bytes, offset(count));
    }

    /**
     * Child {@code index} for 0 &lt;= index &lt;= count, where child count is the tail.
     */
    long childAt(int index) {
        return index == count ? tail() : child(index);
    }

    void setChildAt(int index, long pos) {
        if (index == count) {
            setTail(pos);
        } else {
            setChild(index, pos);
        }
    }

    boolean isLeaf() {
        return count == 0 || child(0) == NO_BLOCK;
    }

    void setData(int index, long pos) {
        int at = offset(index) + DATA;
        putLong(bytes, at, pos);
        changed(at, at + 8);
    }

    /**
     * Sets the stamp of an entry's data without marking the node changed, and returns the offset of its two bytes in the image.
     */
    int setStampUnchanged(int index, int stamp) {
        int at = offset(index) + DATA;
        putShort(bytes, at, (short) stamp);
        return at;
    }

    void setChild(int index, long pos) {
        int at = offset(index) + CHILD;
        putLong(bytes, at, pos);
        changed(at, at + 8);
    }

    void setTail(long pos) {
        int at = offset(count);
        putLong(bytes, at, pos);
        changed(at, at + 8);
    }

    private void setTailUnchanged(long pos) {
        putLong(bytes, offset(count), pos);
    }

    void insert(int index, long hash, long data, long child) {
        ensureCapacity(usedSize(count + 1));
        int at = offset(index);
        // Moves the tail pointer along with the entries
        System.arraycopy(bytes, at, bytes, at + ENTRY_SIZE, offset(count) + 8 - at);
        putLong(bytes, at, hash);
        putLong(bytes, at + DATA, data);
        putLong(bytes, at + CHILD, child);
        setCount(count + 1);
        changed(at, usedSize());
    }

    void remove(int index) {
        int at = offset(index);
        System.arraycopy(bytes, at + ENTRY_SIZE, bytes, at, offset(count) + 8 - at - ENTRY_SIZE);
        setCount(count - 1);
        changed(at, usedSize());
    }

    /**
     * Appends an entry in front of the tail pointer.
     */
    void append(long hash, long data, long child) {
        insert(count, hash, data, child);
    }

    /**
     * Appends the entries [from, to) of another node in front of the tail pointer.
     */
    void appendAll(BTreeIndexNode other, int from, int to) {
        int n = to - from;
        long tail = tail();
        ensureCapacity(usedSize(count + n));
        int at = offset(count);
        System.arraycopy(other.bytes, offset(from), bytes, at, n * ENTRY_SIZE);
        setCount(count + n);
        setTailUnchanged(tail);
        changed(at, usedSize());
    }

    /**
     * Drops the entries from {@code newCount} on and keeps the tail pointer.
     */
    void truncate(int newCount) {
        long tail = tail();
        setCount(newCount);
        setTailUnchanged(tail);
        changed(offset(newCount), usedSize());
    }

    private void setCount(int count) {
        this.count = count;
        putInt(bytes, COUNT_OFFSET, count);
        headChanged();
    }
}
