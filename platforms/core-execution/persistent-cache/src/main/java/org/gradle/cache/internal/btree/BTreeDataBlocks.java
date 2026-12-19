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

import org.gradle.internal.serialize.Serializer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;

/**
 * The data blocks, which hold the serialized values.
 * Payload: int capacity recorded when the block was created, int value length, value bytes.
 * A value is overwritten in place while it fits the capacity, else it moves to a new block.
 */
final class BTreeDataBlocks<V> {
    static final String NAME = "DataBlock";
    // Returned by overwrite() when the value stayed in its block; no block starts at -1
    static final long IN_PLACE = -1;
    private static final byte TYPE = 0x33;
    private static final int CAPACITY_OFFSET = BTreeBlockImage.HEADER_SIZE;
    private static final int LENGTH_OFFSET = CAPACITY_OFFSET + 4;
    private static final int VALUE_OFFSET = LENGTH_OFFSET + 4;
    private static final int MIN_PAYLOAD_SIZE = VALUE_OFFSET - BTreeBlockImage.HEADER_SIZE;
    // One read gets most values whole; a larger value takes a second read
    private static final int SPECULATIVE_READ = 1024;
    private static final int MAX_RETAINED_READ = 64 * 1024;

    private final BTreeFile file;
    private final BTreeFreeList freeList;
    private final BTreeValueCodec<V> codec;
    // Allocated on first use and dropped on close: a build holds many cache instances, most of them idle
    private byte @Nullable [] readBuffer;
    // Filled by readHead()
    private int headBlockSize;
    private int headCapacity;
    private int headLength;

    BTreeDataBlocks(BTreeFile file, BTreeFreeList freeList, Serializer<V> serializer) {
        this.file = file;
        this.freeList = freeList;
        this.codec = new BTreeValueCodec<V>(serializer, VALUE_OFFSET);
    }

    /**
     * Serializes a value for the next {@link #writeNew(int)} or {@link #overwrite(long, int)}, and returns its length.
     */
    int encode(V value) throws Exception {
        return codec.encode(value);
    }

    long writeNew(int length) throws IOException {
        return writeNew(codec.encoded(BTreeBlockImage.TRAILER_SIZE), length);
    }

    /**
     * Returns {@link #IN_PLACE} if the value fits the block at {@code pos}, else frees that block and returns the position of a new block.
     */
    long overwrite(long pos, int length) throws IOException {
        return overwrite(pos, codec.encoded(BTreeBlockImage.TRAILER_SIZE), length);
    }

    /**
     * A data block image for a value of the given length, to be filled from {@link #valueOffset()} on.
     */
    static byte[] newBlock(int length) {
        int used = usedSize(length);
        byte[] block = new byte[used];
        block[0] = TYPE;
        BTreeBlockImage.putInt(block, CAPACITY_OFFSET, length);
        BTreeBlockImage.putInt(block, LENGTH_OFFSET, length);
        BTreeBlockImage.putTrailer(block, used);
        return block;
    }

    static int valueOffset() {
        return VALUE_OFFSET;
    }

    /**
     * Writes a block image whose value bytes start at {@link #valueOffset()}, and whose capacity is its length.
     */
    long writeNew(byte[] block, int length) throws IOException {
        int used = usedSize(length);
        long pos = freeList.allocate(used);
        int blockSize = freeList.allocatedSize();
        block[0] = TYPE;
        BTreeBlockImage.setPayloadSize(block, blockSize - BTreeBlockImage.BLOCK_OVERHEAD);
        BTreeBlockImage.putInt(block, CAPACITY_OFFSET, length);
        BTreeBlockImage.putInt(block, LENGTH_OFFSET, length);
        BTreeBlockImage.putTrailer(block, used);
        file.writeBlock(pos, block, 0, used, blockSize);
        return pos;
    }

    long overwrite(long pos, byte[] block, int length) throws IOException {
        readHead(pos, false);
        if (length > headCapacity) {
            int oldBlockSize = headBlockSize;
            long newPos = writeNew(block, length);
            freeList.free(pos, oldBlockSize);
            return newPos;
        }
        // Type, payload size and capacity stay as they are in the file
        BTreeBlockImage.putInt(block, LENGTH_OFFSET, length);
        BTreeBlockImage.putTrailer(block, usedSize(length));
        file.write(pos + LENGTH_OFFSET, block, LENGTH_OFFSET, 4 + length + BTreeBlockImage.TRAILER_SIZE);
        return IN_PLACE;
    }

    @Nullable
    V read(long pos) throws Exception {
        byte[] buffer = readBuffer();
        int read = readBlockStart(pos, buffer, SPECULATIVE_READ);
        int length = checkedLength(pos, buffer);
        int used = usedSize(length);
        if (used > read) {
            byte[] larger = new byte[used];
            System.arraycopy(buffer, 0, larger, 0, read);
            if (file.read(pos + read, larger, read, used - read) < used - read) {
                throw file.corrupted(NAME, pos);
            }
            if (used <= MAX_RETAINED_READ) {
                readBuffer = larger;
            }
            buffer = larger;
        }
        if (!BTreeBlockImage.hasTrailer(buffer, used)) {
            throw file.corrupted(NAME, pos);
        }
        return codec.decode(buffer, VALUE_OFFSET, length);
    }

    /**
     * Copies the value of a block of exactly {@code value.length} bytes into {@code value}. Returns false if the length differs.
     */
    boolean readValueOfLength(long pos, byte[] value) throws IOException {
        readHead(pos, true);
        if (headLength != value.length) {
            return false;
        }
        System.arraycopy(readBuffer(), VALUE_OFFSET, value, 0, value.length);
        return true;
    }

    void free(long pos) throws IOException {
        readHead(pos, true);
        freeList.free(pos, headBlockSize);
    }

    /**
     * The size of an intact block.
     */
    int blockSize(long pos) throws IOException {
        readHead(pos, true);
        return headBlockSize;
    }

    /**
     * Copies a block to the end of the target file, in slices of the buffer, and returns its position there.
     */
    long copyTo(BTreeDataBlocks<?> target, long pos, byte[] buffer) throws IOException {
        int read = readBlockStart(pos, buffer, SPECULATIVE_READ);
        checkedCapacity(pos, buffer);
        int length = checkedLength(pos, buffer);
        int used = usedSize(length);
        if (used > read && used <= buffer.length) {
            if (file.read(pos + read, buffer, read, used - read) < used - read) {
                throw file.corrupted(NAME, pos);
            }
            read = used;
        }
        long targetPos = target.freeList.allocate(used);
        // A new block has no room to spare, as a put of a new key writes it
        BTreeBlockImage.setPayloadSize(buffer, target.freeList.allocatedSize() - BTreeBlockImage.BLOCK_OVERHEAD);
        BTreeBlockImage.putInt(buffer, CAPACITY_OFFSET, length);
        if (used <= read) {
            if (!BTreeBlockImage.hasTrailer(buffer, used)) {
                throw file.corrupted(NAME, pos);
            }
            target.file.write(targetPos, buffer, 0, used);
            return targetPos;
        }
        target.file.write(targetPos, buffer, 0, read);
        for (long done = read; done < used;) {
            int n = (int) Math.min(buffer.length, used - done);
            if (file.read(pos + done, buffer, 0, n) < n) {
                throw file.corrupted(NAME, pos);
            }
            target.file.write(targetPos + done, buffer, 0, n);
            done += n;
        }
        int trailerAt = used - BTreeBlockImage.TRAILER_SIZE;
        if (file.read(pos + trailerAt, buffer, 0, BTreeBlockImage.TRAILER_SIZE) < BTreeBlockImage.TRAILER_SIZE || BTreeBlockImage.getInt(buffer, 0) != trailerAt) {
            throw file.corrupted(NAME, pos);
        }
        return targetPos;
    }

    void releaseLargeBuffers() {
        codec.releaseLargeBuffers();
    }

    void releaseBuffers() {
        readBuffer = null;
        codec.releaseBuffers();
    }

    /**
     * Reads and checks the head of a block into the start of the read buffer, and the trailer if asked to.
     * With the trailer, the start of the value is in the read buffer too.
     */
    private void readHead(long pos, boolean checkTrailer) throws IOException {
        byte[] head = readBuffer();
        int read = readBlockStart(pos, head, checkTrailer ? SPECULATIVE_READ : VALUE_OFFSET);
        int payloadSize = BTreeBlockImage.payloadSize(head);
        headCapacity = checkedCapacity(pos, head);
        headLength = checkedLength(pos, head);
        headBlockSize = payloadSize + BTreeBlockImage.BLOCK_OVERHEAD;
        if (checkTrailer) {
            int used = usedSize(headLength);
            int trailerAt = used - BTreeBlockImage.TRAILER_SIZE;
            if (used > read) {
                trailerAt = VALUE_OFFSET;
                if (file.read(pos + used - BTreeBlockImage.TRAILER_SIZE, head, trailerAt, BTreeBlockImage.TRAILER_SIZE) < BTreeBlockImage.TRAILER_SIZE) {
                    throw file.corrupted(NAME, pos);
                }
            }
            if (BTreeBlockImage.getInt(head, trailerAt) != used - BTreeBlockImage.TRAILER_SIZE) {
                throw file.corrupted(NAME, pos);
            }
        }
    }

    private int readBlockStart(long pos, byte[] buffer, int maxRead) throws IOException {
        return file.readBlockStart(NAME, TYPE, pos, buffer, maxRead, VALUE_OFFSET, MIN_PAYLOAD_SIZE);
    }

    private int checkedCapacity(long pos, byte[] head) {
        int capacity = BTreeBlockImage.getInt(head, CAPACITY_OFFSET);
        if (capacity < 0 || capacity > BTreeBlockImage.payloadSize(head) - MIN_PAYLOAD_SIZE) {
            throw file.corrupted(NAME, pos);
        }
        return capacity;
    }

    private int checkedLength(long pos, byte[] head) {
        int length = BTreeBlockImage.getInt(head, LENGTH_OFFSET);
        if (length < 0 || length > BTreeBlockImage.payloadSize(head) - MIN_PAYLOAD_SIZE) {
            throw file.corrupted(NAME, pos);
        }
        return length;
    }

    private static int usedSize(int length) {
        return VALUE_OFFSET + length + BTreeBlockImage.TRAILER_SIZE;
    }

    private byte[] readBuffer() {
        byte[] buffer = readBuffer;
        if (buffer == null) {
            buffer = new byte[SPECULATIVE_READ];
            readBuffer = buffer;
        }
        return buffer;
    }
}
