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

import static org.gradle.cache.internal.loghash.FileHeader.HEADER_SIZE;

/**
 * The on-disk open-addressing hash index after the header: buckets of {@code [keyHash:8][offset:8]}.
 * Key hash 0 marks an empty bucket, offset {@link #TOMBSTONE} a removed key.
 *
 * <p>A key's chain runs linearly from bucket {@code hash & (bucketCount - 1)} to the first empty bucket.
 * Tombstones keep chains intact; only a rewrite drops them.</p>
 */
final class HashIndex {
    static final int BUCKET_SIZE = 16;
    static final int MIN_BUCKET_COUNT = 4096;
    // Keeps the index that a rewrite builds in memory at 1 GB or less.
    static final int MAX_BUCKET_COUNT = 1 << 26;
    static final long TOMBSTONE = -1L;

    private static final int PROBE_CHUNK_BUCKETS = 8;
    private static final int SCAN_CHUNK_BUCKETS = 4096;

    private final ByteBuffer probeBuffer = ByteBuffer.allocate(PROBE_CHUNK_BUCKETS * BUCKET_SIZE);
    private final ByteBuffer bucketBuffer = ByteBuffer.allocate(BUCKET_SIZE);
    private final Slot slot = new Slot();
    private int bucketCount;
    private int bucketMask;
    private int entryCount;
    private int occupiedSlots;

    /** Where a lookup ended. Valid until the next lookup. */
    static final class Slot {
        private enum Kind { EMPTY, MATCH, FULL }

        private Kind kind = Kind.FULL;
        private long bucketPosition;
        private long entryOffset;

        private Slot set(Kind kind, long bucketPosition, long entryOffset) {
            this.kind = kind;
            this.bucketPosition = bucketPosition;
            this.entryOffset = entryOffset;
            return this;
        }

        boolean isEmpty() {
            return kind == Kind.EMPTY;
        }

        /** Its offset may be a tombstone or point at an invalid entry. */
        boolean isMatch() {
            return kind == Kind.MATCH;
        }

        boolean isFull() {
            return kind == Kind.FULL;
        }

        long bucketPosition() {
            return bucketPosition;
        }

        /** The offset stored in a matching bucket, {@link HashIndex#TOMBSTONE} otherwise. */
        long entryOffset() {
            return entryOffset;
        }
    }

    interface BucketVisitor {
        void visit(long hash, long offset);
    }

    /** With 0 buckets every lookup misses without reading. */
    void reset(int bucketCount, int entryCount, int occupiedSlots) {
        this.bucketCount = bucketCount;
        this.bucketMask = bucketCount - 1;
        this.entryCount = entryCount;
        this.occupiedSlots = occupiedSlots;
    }

    int bucketCount() {
        return bucketCount;
    }

    int entryCount() {
        return entryCount;
    }

    int occupiedSlots() {
        return occupiedSlots;
    }

    Slot find(LogHashFileSystem.Channel ch, long hash) throws IOException {
        int start = (int) (hash & bucketMask);
        int probed = 0;
        while (probed < bucketCount) {
            int bucket = (start + probed) & bucketMask;
            int count = Math.min(PROBE_CHUNK_BUCKETS, Math.min(bucketCount - probed, bucketCount - bucket));
            long position = bucketPosition(bucket);
            ByteBuffer buffer = probeBuffer;
            buffer.clear();
            buffer.limit(count * BUCKET_SIZE);
            ch.readFully(buffer, position);
            for (int i = 0; i < count; i++) {
                long stored = buffer.getLong(i * BUCKET_SIZE);
                if (stored == 0) {
                    return slot.set(Slot.Kind.EMPTY, position + (long) i * BUCKET_SIZE, TOMBSTONE);
                }
                if (stored == hash) {
                    return slot.set(Slot.Kind.MATCH, position + (long) i * BUCKET_SIZE, buffer.getLong(i * BUCKET_SIZE + 8));
                }
            }
            probed += count;
        }
        return slot.set(Slot.Kind.FULL, -1, TOMBSTONE);
    }

    void writeBucket(LogHashFileSystem.Channel ch, long position, long hash, long offset) throws IOException {
        ByteBuffer bucket = bucketBuffer;
        bucket.clear();
        bucket.putLong(hash);
        bucket.putLong(offset);
        bucket.flip();
        ch.writeFully(bucket, position);
    }

    /** Takes the slot of the lookup that preceded the write. */
    void countPut(Slot slot) {
        if (slot.isEmpty()) {
            occupiedSlots++;
            entryCount++;
        } else if (slot.entryOffset() < 0) {
            entryCount++;
        }
    }

    void countRemove() {
        if (entryCount > 0) {
            entryCount--;
        }
    }

    /** Whether a new key would occupy more than 75 % of the buckets, and a rewrite would help. */
    boolean isGrowthNeeded() {
        if ((occupiedSlots + 1) * 4L <= bucketCount * 3L) {
            return false;
        }
        // At the maximum size a rewrite only helps by dropping tombstones.
        return bucketCountFor(entryCount + 1) > bucketCount || occupiedSlots > entryCount;
    }

    void recount(LogHashFileSystem.Channel ch, EntryLog<?> log) throws IOException {
        entryCount = 0;
        occupiedSlots = 0;
        forEachOccupiedBucket(ch, (hash, offset) -> {
            occupiedSlots++;
            if (log.isEntryOffset(offset)) {
                entryCount++;
            }
        });
    }

    /** Visits tombstones too. */
    void forEachOccupiedBucket(LogHashFileSystem.Channel ch, BucketVisitor visitor) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(Math.min(SCAN_CHUNK_BUCKETS, bucketCount) * BUCKET_SIZE);
        for (int bucket = 0; bucket < bucketCount; bucket += SCAN_CHUNK_BUCKETS) {
            int count = Math.min(SCAN_CHUNK_BUCKETS, bucketCount - bucket);
            buffer.clear();
            buffer.limit(count * BUCKET_SIZE);
            ch.readFully(buffer, bucketPosition(bucket));
            for (int i = 0; i < count; i++) {
                long hash = buffer.getLong(i * BUCKET_SIZE);
                if (hash != 0) {
                    visitor.visit(hash, buffer.getLong(i * BUCKET_SIZE + 8));
                }
            }
        }
    }

    /** {@code file} holds the file from its start. Returns true if a bucket with the same hash was replaced. */
    static boolean insert(ByteBuffer file, int bucketCount, long hash, long offset) {
        int mask = bucketCount - 1;
        int start = (int) (hash & mask);
        for (int probe = 0; probe < bucketCount; probe++) {
            int position = (int) bucketPosition((start + probe) & mask);
            long stored = file.getLong(position);
            if (stored == 0 || stored == hash) {
                file.putLong(position, hash);
                file.putLong(position + 8, offset);
                return stored != 0;
            }
        }
        throw new IllegalStateException("The rewritten index is full.");
    }

    static boolean isValidBucketCount(int bucketCount) {
        return bucketCount >= MIN_BUCKET_COUNT && bucketCount <= MAX_BUCKET_COUNT && (bucketCount & (bucketCount - 1)) == 0;
    }

    /** At most 50% load, within [MIN_BUCKET_COUNT, MAX_BUCKET_COUNT]. */
    static int bucketCountFor(int liveEntries) {
        long wanted = Math.max(MIN_BUCKET_COUNT, 2L * liveEntries);
        if (wanted >= MAX_BUCKET_COUNT) {
            return MAX_BUCKET_COUNT;
        }
        return Integer.highestOneBit((int) wanted - 1) << 1;
    }

    static long dataStartFor(int bucketCount) {
        return HEADER_SIZE + (long) bucketCount * BUCKET_SIZE;
    }

    private static long bucketPosition(int bucket) {
        return HEADER_SIZE + (long) bucket * BUCKET_SIZE;
    }
}
