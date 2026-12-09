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
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;

import static org.gradle.cache.internal.loghash.ValueCodec.MAX_RETAINED_BUFFER;

/**
 * The append-only data log after the index. Each entry is
 * {@code [keyHash:8][capacity:4][valueLen:4][crc:4][value: capacity bytes]}; the crc covers the first 16 bytes
 * and the first {@code valueLen} value bytes.
 *
 * <p>An entry moves only when a rewrite copies it. A value that fits its capacity overwrites it in place, and
 * the entry keeps its capacity. Nothing read from the file is trusted: a value is returned only if its offset,
 * key hash, lengths and crc check out.</p>
 */
final class EntryLog<V> {
    private static final Logger LOGGER = LoggerFactory.getLogger(LogHashPersistentIndexedCache.class);

    static final int ENTRY_HEADER_SIZE = 20;
    static final int ENTRY_CAPACITY = 8;
    static final int ENTRY_VALUE_LEN = 12;
    static final int ENTRY_CRC = 16;
    static final long COMPACTION_MIN_DEAD_BYTES = 1024 * 1024;
    static final int SLACK_MIN_VALUE_SIZE = 128;

    private static final int SPECULATIVE_READ_SIZE = 512;
    private static final int CHUNK_SIZE = 64 * 1024;
    private static final byte[] NO_BYTES = new byte[0];

    interface ChunkConsumer {
        void accept(byte[] chunk, int length) throws IOException;
    }

    private final File cacheFile;
    private final ValueCodec<V> codec;
    private final CRC32 crc = new CRC32();
    private final ByteBuffer headerBuffer = ByteBuffer.allocate(ENTRY_HEADER_SIZE);
    private byte[] readBuffer = NO_BYTES;
    private ByteBuffer readByteBuffer = ByteBuffer.wrap(readBuffer);
    private long dataStart;
    private long appendPosition;
    private long deadBytes;
    private boolean warnedAboutDamage;

    EntryLog(File cacheFile, ValueCodec<V> codec) {
        this.cacheFile = cacheFile;
        this.codec = codec;
    }

    void reset(long dataStart, long appendPosition, long deadBytes) {
        this.dataStart = dataStart;
        this.appendPosition = appendPosition;
        this.deadBytes = deadBytes;
    }

    long appendPosition() {
        return appendPosition;
    }

    long size() {
        return appendPosition - dataStart;
    }

    long deadBytes() {
        return deadBytes;
    }

    void addDeadEntry(int capacity) {
        deadBytes += entrySize(capacity);
    }

    boolean isCompactionDue() {
        return deadBytes >= COMPACTION_MIN_DEAD_BYTES && deadBytes * 2 > size();
    }

    boolean isEntryOffset(long offset) {
        return offset >= dataStart && offset <= appendPosition - ENTRY_HEADER_SIZE;
    }

    /** Expects the entry header at index 0 of {@code header}. */
    boolean isValidHeader(ByteBuffer header, long offset, long hash) {
        int capacity = header.getInt(ENTRY_CAPACITY);
        int valueLen = header.getInt(ENTRY_VALUE_LEN);
        return header.getLong(0) == hash && 0 <= valueLen && valueLen <= capacity && offset + ENTRY_HEADER_SIZE + capacity <= appendPosition;
    }

    /** Returns -1 if there is no valid entry for {@code hash}. Does not verify the crc. */
    int capacityIfValid(LogHashFileSystem.Channel ch, long offset, long hash) throws IOException {
        if (!isEntryOffset(offset)) {
            return -1;
        }
        ByteBuffer header = headerBuffer;
        header.clear();
        if (ch.readUpTo(header, offset) < ENTRY_HEADER_SIZE || !isValidHeader(header, offset, hash)) {
            return -1;
        }
        return header.getInt(ENTRY_CAPACITY);
    }

    /** Returns null if the entry is damaged. */
    @Nullable
    V read(LogHashFileSystem.Channel ch, long hash, long offset) throws Exception {
        int firstRead = (int) Math.min(SPECULATIVE_READ_SIZE, appendPosition - offset);
        byte[] bytes = ensureReadBuffer(firstRead, 0);
        ByteBuffer buffer = readByteBuffer;
        buffer.clear();
        buffer.limit(firstRead);
        int read = ch.readUpTo(buffer, offset);
        if (read < ENTRY_HEADER_SIZE) {
            return damaged("truncated entry", offset);
        }
        int valueLen = buffer.getInt(ENTRY_VALUE_LEN);
        int storedCrc = buffer.getInt(ENTRY_CRC);
        if (!isValidHeader(buffer, offset, hash)) {
            return damaged("invalid entry header", offset);
        }

        int entryLength = ENTRY_HEADER_SIZE + valueLen;
        if (entryLength > MAX_RETAINED_BUFFER) {
            return readLargeValue(ch, offset, valueLen, storedCrc);
        }
        if (entryLength > read) {
            bytes = ensureReadBuffer(entryLength, read);
            buffer = readByteBuffer;
            buffer.clear();
            buffer.position(read);
            buffer.limit(entryLength);
            if (ch.readUpTo(buffer, offset + read) < entryLength - read) {
                return damaged("truncated entry", offset);
            }
        }
        if (crcOf(bytes, valueLen) != storedCrc) {
            return damaged("checksum mismatch", offset);
        }
        return codec.decode(bytes, ENTRY_HEADER_SIZE, valueLen);
    }

    /** Verifies the checksum in chunks before allocating a buffer for the whole value. */
    @Nullable
    private V readLargeValue(LogHashFileSystem.Channel ch, long offset, int valueLen, int storedCrc) throws Exception {
        crc.reset();
        crc.update(readBuffer, 0, ENTRY_CRC);
        if (!updateCrcFromFile(ch, offset + ENTRY_HEADER_SIZE, valueLen, crc) || (int) crc.getValue() != storedCrc) {
            return damaged("checksum mismatch", offset);
        }
        byte[] value = new byte[valueLen];
        if (ch.readUpTo(ByteBuffer.wrap(value), offset + ENTRY_HEADER_SIZE) < valueLen) {
            return damaged("truncated entry", offset);
        }
        return codec.decode(value, 0, valueLen);
    }

    @Nullable
    private V damaged(String problem, long offset) {
        reportDamage(problem + " at offset " + offset, null);
        return null;
    }

    void reportDamage(String problem, @Nullable Throwable failure) {
        String cache = LogHashPersistentIndexedCache.describe(cacheFile);
        if (!warnedAboutDamage) {
            warnedAboutDamage = true;
            LOGGER.warn("{} is damaged or could not be read ({}). Affected entries are treated as missing.", cache, problem);
        }
        LOGGER.debug("{}: {}", cache, problem, failure);
    }

    /** Returns false if the file ends early. */
    boolean updateCrcFromFile(LogHashFileSystem.Channel ch, long position, int length, CRC32 target) throws IOException {
        return readInChunks(ch, position, length, (chunk, n) -> target.update(chunk, 0, n));
    }

    /** Returns false if the file ends early. */
    boolean readInChunks(LogHashFileSystem.Channel ch, long position, int length, ChunkConsumer consumer) throws IOException {
        byte[] chunk = ensureReadBuffer(CHUNK_SIZE, 0);
        ByteBuffer buffer = readByteBuffer;
        long done = 0;
        while (done < length) {
            int n = (int) Math.min(CHUNK_SIZE, length - done);
            buffer.clear();
            buffer.limit(n);
            if (ch.readUpTo(buffer, position + done) < n) {
                return false;
            }
            consumer.accept(chunk, n);
            done += n;
        }
        return true;
    }

    /** Writes the last encoded value and keeps the entry's capacity. */
    void overwrite(LogHashFileSystem.Channel ch, long offset, long hash, int capacity, int valueLen) throws IOException {
        writeEntry(ch, offset, hash, capacity, valueLen, ENTRY_HEADER_SIZE + valueLen);
    }

    /** Writes the last encoded value, padded to {@code capacity}. */
    long append(LogHashFileSystem.Channel ch, long hash, int capacity, int valueLen) throws IOException {
        long offset = appendPosition;
        int length = ENTRY_HEADER_SIZE + valueLen;
        if (capacity > valueLen) {
            length = ENTRY_HEADER_SIZE + capacity;
            codec.encoded().zeroFill(ENTRY_HEADER_SIZE + valueLen, length);
        }
        writeEntry(ch, offset, hash, capacity, valueLen, length);
        appendPosition = offset + entrySize(capacity);
        return offset;
    }

    /** Writes the entry with one {@link LogHashFileSystem.Channel#writeFully} call. */
    private void writeEntry(LogHashFileSystem.Channel ch, long offset, long hash, int capacity, int valueLen, int length) throws IOException {
        byte[] bytes = codec.encoded().array();
        ByteBuffer entry = ByteBuffer.wrap(bytes, 0, length);
        entry.putLong(0, hash);
        entry.putInt(ENTRY_CAPACITY, capacity);
        entry.putInt(ENTRY_VALUE_LEN, valueLen);
        entry.putInt(ENTRY_CRC, crcOf(bytes, valueLen));
        ch.writeFully(entry, offset);
    }

    static int capacityWithSlack(int valueLen) {
        if (valueLen < SLACK_MIN_VALUE_SIZE) {
            return valueLen;
        }
        return (int) Math.min(Integer.MAX_VALUE - ENTRY_HEADER_SIZE, valueLen + (long) (valueLen / 8));
    }

    private static long entrySize(int capacity) {
        return ENTRY_HEADER_SIZE + (long) capacity;
    }

    private int crcOf(byte[] entry, int valueLen) {
        crc.reset();
        crc.update(entry, 0, ENTRY_CRC);
        crc.update(entry, ENTRY_HEADER_SIZE, valueLen);
        return (int) crc.getValue();
    }

    /** Callers never ask for more than {@link ValueCodec#MAX_RETAINED_BUFFER}. */
    private byte[] ensureReadBuffer(int size, int keep) {
        byte[] bytes = readBuffer;
        if (bytes.length < size) {
            byte[] grown = new byte[Math.min(MAX_RETAINED_BUFFER, Math.max(Math.max(SPECULATIVE_READ_SIZE, size), bytes.length * 2))];
            System.arraycopy(bytes, 0, grown, 0, keep);
            bytes = grown;
            readBuffer = bytes;
            readByteBuffer = ByteBuffer.wrap(bytes);
        }
        return bytes;
    }

    int readBufferSize() {
        return readBuffer.length;
    }

    void releaseReadBuffer() {
        if (readBuffer.length > 0) {
            readBuffer = NO_BYTES;
            readByteBuffer = ByteBuffer.wrap(readBuffer);
        }
    }
}
