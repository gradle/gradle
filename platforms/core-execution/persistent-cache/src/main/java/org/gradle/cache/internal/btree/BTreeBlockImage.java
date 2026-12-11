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

import java.io.IOException;

/**
 * A block held in memory as the bytes it has in the file. Changes are recorded as one byte range, so a write sends only what changed.
 * <pre>
 * [type:1][payload size:4][written payload][trailer:4][reserve]
 * |&lt;------------------ used size --------------------&gt;|
 * |&lt;------------------ block size = payload size + 9 -----------&gt;|
 * </pre>
 * The trailer holds used size - 4. It follows the written bytes, not the end of the block; the reserve keeps stale bytes.
 */
abstract class BTreeBlockImage {
    static final int HEADER_SIZE = 5;
    static final int TRAILER_SIZE = 4;
    static final int BLOCK_OVERHEAD = HEADER_SIZE + TRAILER_SIZE;
    static final long NO_BLOCK = -1;
    private static final int PAYLOAD_SIZE_OFFSET = 1;

    long pos = NO_BLOCK;
    int blockSize;
    byte[] bytes;
    private boolean dirty;
    private boolean removed;
    // A new block is written whole, with its payload size; an existing one only from changedFrom to changedTo
    private boolean isNew;
    private int changedFrom = Integer.MAX_VALUE;
    private int changedTo;

    BTreeBlockImage(byte[] bytes) {
        this.bytes = bytes;
    }

    /**
     * The end of the fixed fields after the block header.
     */
    abstract int headEnd();

    /**
     * The number of bytes the block occupies when written, through the trailer.
     */
    abstract int usedSize();

    final void headChanged() {
        changed(HEADER_SIZE, headEnd());
    }

    final void changed(int from, int to) {
        changedFrom = Math.min(changedFrom, from);
        changedTo = Math.max(changedTo, to);
    }

    final void markNew() {
        isNew = true;
    }

    /**
     * Whether the block was placed by the current operation and is written whole.
     */
    final boolean isNew() {
        return isNew;
    }

    final void markDirty() {
        dirty = true;
    }

    final void markClean() {
        dirty = false;
    }

    final boolean isDirty() {
        return dirty;
    }

    final void markRemoved() {
        removed = true;
        dirty = false;
    }

    final boolean isRemoved() {
        return removed;
    }

    final boolean isToBeWritten() {
        return dirty && !removed;
    }

    final void ensureCapacity(int size) {
        if (size > bytes.length) {
            bytes = java.util.Arrays.copyOf(bytes, Math.max(size, bytes.length + (bytes.length >> 1)));
        }
    }

    final void write(BTreeFile file, String blockName) throws IOException {
        int used = usedSize();
        if (used > blockSize) {
            // Only a damaged block can get here; writing it would overwrite the next block
            throw file.corrupted(blockName, pos);
        }
        putInt(bytes, used - TRAILER_SIZE, used - TRAILER_SIZE);
        if (isNew) {
            putInt(bytes, PAYLOAD_SIZE_OFFSET, blockSize - BLOCK_OVERHEAD);
            file.writeBlock(pos, bytes, 0, used, blockSize);
        } else {
            // One write call per block: rewriting the unchanged bytes in between costs less than a second call
            int to = Math.min(changedTo, used);
            if (changedFrom < to) {
                file.write(pos + changedFrom, bytes, changedFrom, to - changedFrom);
            }
        }
        isNew = false;
        changedFrom = Integer.MAX_VALUE;
        changedTo = 0;
        markClean();
    }

    static int payloadSize(byte[] block) {
        return getInt(block, PAYLOAD_SIZE_OFFSET);
    }

    static void setPayloadSize(byte[] block, int payloadSize) {
        putInt(block, PAYLOAD_SIZE_OFFSET, payloadSize);
    }

    /**
     * Whether the trailer of a block whose used size is {@code usedSize} is intact.
     */
    static boolean hasTrailer(byte[] block, int usedSize) {
        return getInt(block, usedSize - TRAILER_SIZE) == usedSize - TRAILER_SIZE;
    }

    static void putTrailer(byte[] block, int usedSize) {
        putInt(block, usedSize - TRAILER_SIZE, usedSize - TRAILER_SIZE);
    }

    static int getInt(byte[] bytes, int offset) {
        return (bytes[offset] << 24) | ((bytes[offset + 1] & 0xff) << 16) | ((bytes[offset + 2] & 0xff) << 8) | (bytes[offset + 3] & 0xff);
    }

    static long getLong(byte[] bytes, int offset) {
        return ((long) getInt(bytes, offset) << 32) | (getInt(bytes, offset + 4) & 0xffffffffL);
    }

    static void putInt(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value >>> 24);
        bytes[offset + 1] = (byte) (value >>> 16);
        bytes[offset + 2] = (byte) (value >>> 8);
        bytes[offset + 3] = (byte) value;
    }

    static void putLong(byte[] bytes, int offset, long value) {
        putInt(bytes, offset, (int) (value >>> 32));
        putInt(bytes, offset + 4, (int) value);
    }

    static void putShort(byte[] bytes, int offset, short value) {
        bytes[offset] = (byte) (value >>> 8);
        bytes[offset + 1] = (byte) value;
    }

    static short getShort(byte[] bytes, int offset) {
        return (short) ((bytes[offset] << 8) | (bytes[offset + 1] & 0xff));
    }
}
