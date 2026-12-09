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
package org.gradle.cache.internal.loghash;

import org.gradle.cache.internal.loghash.io.LogHashFileSystem;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;

/**
 * The 64-byte header at the start of the cache file.
 *
 * <pre>
 *    0  magic:4           "LGH3"
 *    4  bucketCount:4     power of two, at least {@link HashIndex#MIN_BUCKET_COUNT}
 *    8  fixedCrc:4        CRC32 of bytes [0,8)
 *   12  flags:4           bit 0 = dirty
 *   16  entryCount:4
 *   20  occupiedSlots:4   live buckets and tombstones
 *   24  deadBytes:8       bytes of the log no bucket points at any more (a lower bound)
 *   32  calendarDay:4     latest UTC epoch day the clock counted, 0 without expiry
 *   36  cacheDay:4        see {@link ExpiryClock}
 *   40  lastSweepDay:4    cache day of the last sweep for expired entries
 *   44  stateCrc:4        CRC32 of bytes [12,44)
 *   48  zeros up to 64
 * </pre>
 *
 * <p>The state block [12,48) is rewritten in place with one write. Its crc detects a torn write.</p>
 */
final class FileHeader {
    static final int MAGIC = 0x4C474833; // "LGH3"
    static final int HEADER_SIZE = 64;

    static final int HDR_MAGIC = 0;
    static final int HDR_BUCKET_COUNT = 4;
    static final int HDR_FIXED_CRC = 8;
    static final int HDR_FLAGS = 12;
    static final int HDR_ENTRY_COUNT = 16;
    static final int HDR_OCCUPIED_SLOTS = 20;
    static final int HDR_DEAD_BYTES = 24;
    static final int HDR_CALENDAR_DAY = 32;
    static final int HDR_CACHE_DAY = 36;
    static final int HDR_LAST_SWEEP_DAY = 40;
    static final int HDR_STATE_CRC = 44;
    static final int STATE_BLOCK_SIZE = 36;
    static final int FLAG_DIRTY = 1;

    private final byte[] headerBytes = new byte[HEADER_SIZE];
    private final ByteBuffer header = ByteBuffer.wrap(headerBytes);
    private final byte[] stateBytes = new byte[STATE_BLOCK_SIZE];
    private final ByteBuffer state = ByteBuffer.wrap(stateBytes);
    private final CRC32 crc = new CRC32();
    private long fileSize;

    /** Returns false if the fixed part is invalid or does not fit the file: then nothing in it can be trusted. */
    boolean read(LogHashFileSystem.Channel ch, long fileSize) throws IOException {
        this.fileSize = fileSize;
        header.clear();
        int read = ch.readUpTo(header, 0);
        int bucketCount = bucketCount();
        return read == HEADER_SIZE
            && header.getInt(HDR_MAGIC) == MAGIC
            && header.getInt(HDR_FIXED_CRC) == crcOf(headerBytes, 0, HDR_FIXED_CRC)
            && HashIndex.isValidBucketCount(bucketCount)
            && fileSize >= HashIndex.dataStartFor(bucketCount);
    }

    int bucketCount() {
        return header.getInt(HDR_BUCKET_COUNT);
    }

    boolean hasCleanState() {
        int entryCount = entryCount();
        int occupiedSlots = occupiedSlots();
        boolean countersPlausible = 0 <= entryCount && entryCount <= occupiedSlots && occupiedSlots <= bucketCount() && deadBytesPlausible();
        return isClockIntact() && countersPlausible && (header.getInt(HDR_FLAGS) & FLAG_DIRTY) == 0;
    }

    boolean isClockIntact() {
        return isStateIntact() && ExpiryClock.isPlausible(calendarDay(), cacheDay(), lastSweepDay());
    }

    int calendarDay() {
        return header.getInt(HDR_CALENDAR_DAY);
    }

    int cacheDay() {
        return header.getInt(HDR_CACHE_DAY);
    }

    int lastSweepDay() {
        return header.getInt(HDR_LAST_SWEEP_DAY);
    }

    int entryCount() {
        return header.getInt(HDR_ENTRY_COUNT);
    }

    int occupiedSlots() {
        return header.getInt(HDR_OCCUPIED_SLOTS);
    }

    long deadBytes() {
        return header.getLong(HDR_DEAD_BYTES);
    }

    /** Dead bytes cannot be recounted, but the value written with the dirty flag is still a lower bound. */
    long deadBytesAfterUncleanClose() {
        return isStateIntact() && deadBytesPlausible() ? deadBytes() : 0;
    }

    private boolean isStateIntact() {
        return header.getInt(HDR_STATE_CRC) == crcOf(headerBytes, HDR_FLAGS, HDR_STATE_CRC - HDR_FLAGS);
    }

    private boolean deadBytesPlausible() {
        long deadBytes = deadBytes();
        return 0 <= deadBytes && deadBytes <= fileSize;
    }

    void writeState(LogHashFileSystem.Channel ch, boolean dirty, int entryCount, int occupiedSlots, long deadBytes, ExpiryClock clock) throws IOException {
        state.clear();
        state.putInt(dirty ? FLAG_DIRTY : 0);
        state.putInt(entryCount);
        state.putInt(occupiedSlots);
        state.putLong(deadBytes);
        state.putInt(clock.calendarDay());
        state.putInt(clock.cacheDay());
        state.putInt(clock.lastSweepDay());
        state.putInt(crcOf(stateBytes, 0, HDR_STATE_CRC - HDR_FLAGS));
        state.flip();
        ch.writeFully(state, HDR_FLAGS);
    }

    /** For a new file without tombstones or dead space. */
    void fillClean(byte[] bytes, int bucketCount, int entryCount, ExpiryClock clock) {
        ByteBuffer target = ByteBuffer.wrap(bytes);
        target.putInt(HDR_MAGIC, MAGIC);
        target.putInt(HDR_BUCKET_COUNT, bucketCount);
        target.putInt(HDR_FIXED_CRC, crcOf(bytes, 0, HDR_FIXED_CRC));
        target.putInt(HDR_FLAGS, 0);
        target.putInt(HDR_ENTRY_COUNT, entryCount);
        target.putInt(HDR_OCCUPIED_SLOTS, entryCount);
        target.putLong(HDR_DEAD_BYTES, 0);
        target.putInt(HDR_CALENDAR_DAY, clock.calendarDay());
        target.putInt(HDR_CACHE_DAY, clock.cacheDay());
        target.putInt(HDR_LAST_SWEEP_DAY, clock.lastSweepDay());
        target.putInt(HDR_STATE_CRC, crcOf(bytes, HDR_FLAGS, HDR_STATE_CRC - HDR_FLAGS));
    }

    private int crcOf(byte[] bytes, int offset, int length) {
        crc.reset();
        crc.update(bytes, offset, length);
        return (int) crc.getValue();
    }
}
