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
 * The block after the root free-list block: the position of the root index block and the maximum entries per index block.
 * Payload: long root position, short maximum index entries.
 */
final class BTreeHeaderBlock {
    static final String NAME = "BTreeHeaderBlock";
    private static final byte TYPE = 0x55;
    private static final int ROOT_OFFSET = BTreeBlockImage.HEADER_SIZE;
    private static final int MAX_ENTRIES_OFFSET = ROOT_OFFSET + 8;
    static final int USED_SIZE = MAX_ENTRIES_OFFSET + 2 + BTreeBlockImage.TRAILER_SIZE;

    final long pos;
    final int blockSize;
    private long rootPos;
    private boolean dirty;

    private BTreeHeaderBlock(long pos, int blockSize, long rootPos) {
        this.pos = pos;
        this.blockSize = blockSize;
        this.rootPos = rootPos;
    }

    /**
     * A header for a new file. Its root is set before the first flush.
     */
    static BTreeHeaderBlock create(long pos, int blockSize) {
        return new BTreeHeaderBlock(pos, blockSize, BTreeBlockImage.NO_BLOCK);
    }

    static BTreeHeaderBlock read(BTreeFile file, long pos, short maxIndexEntries) throws IOException {
        byte[] bytes = new byte[USED_SIZE];
        file.readBlockStart(NAME, TYPE, pos, bytes, USED_SIZE, USED_SIZE, 0);
        long rootPos = BTreeBlockImage.getLong(bytes, ROOT_OFFSET);
        if (rootPos < BTreeBlockImage.NO_BLOCK || BTreeBlockImage.getShort(bytes, MAX_ENTRIES_OFFSET) != maxIndexEntries || !BTreeBlockImage.hasTrailer(bytes, USED_SIZE)) {
            throw file.corrupted(NAME, pos);
        }
        return new BTreeHeaderBlock(pos, BTreeBlockImage.payloadSize(bytes) + BTreeBlockImage.BLOCK_OVERHEAD, rootPos);
    }

    long rootPos() {
        return rootPos;
    }

    void setRootPos(long rootPos) {
        this.rootPos = rootPos;
        dirty = true;
    }

    boolean isDirty() {
        return dirty;
    }

    void write(BTreeFile file, short maxIndexEntries) throws IOException {
        byte[] bytes = new byte[USED_SIZE];
        bytes[0] = TYPE;
        BTreeBlockImage.setPayloadSize(bytes, blockSize - BTreeBlockImage.BLOCK_OVERHEAD);
        BTreeBlockImage.putLong(bytes, ROOT_OFFSET, rootPos);
        BTreeBlockImage.putShort(bytes, MAX_ENTRIES_OFFSET, maxIndexEntries);
        BTreeBlockImage.putTrailer(bytes, USED_SIZE);
        file.writeBlock(pos, bytes, 0, USED_SIZE, blockSize);
        dirty = false;
    }
}
