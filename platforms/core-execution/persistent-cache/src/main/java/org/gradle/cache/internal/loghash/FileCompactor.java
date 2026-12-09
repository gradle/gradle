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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;

import static org.gradle.cache.internal.loghash.EntryLog.ENTRY_CAPACITY;
import static org.gradle.cache.internal.loghash.EntryLog.ENTRY_CRC;
import static org.gradle.cache.internal.loghash.EntryLog.ENTRY_HEADER_SIZE;
import static org.gradle.cache.internal.loghash.EntryLog.ENTRY_VALUE_LEN;
import static org.gradle.cache.internal.loghash.ValueCodec.MAX_RETAINED_BUFFER;

/**
 * Rewrites the cache file to grow the index or to drop dead space: copies the live entries into
 * {@code <file>.new} behind a fresh index, forces it to disk and moves it over the cache file.
 * A failed step deletes the copy and leaves the cache file as it was.
 */
final class FileCompactor {
    private static final Logger LOGGER = LoggerFactory.getLogger(LogHashPersistentIndexedCache.class);
    private static final int WRITE_BUFFER_SIZE = 64 * 1024;

    private final LogHashFileSystem fileSystem;
    private final File cacheFile;
    private final File tempFile;
    private final FileHeader header;
    private final HashIndex index;
    private final EntryLog<?> log;
    private final ExpiryClock clock;
    private final CRC32 crc = new CRC32();

    private int copyBucketCount;
    private int copyEntryCount;
    private long copyAppendPosition;

    FileCompactor(LogHashFileSystem fileSystem, File cacheFile, FileHeader header, HashIndex index, EntryLog<?> log, ExpiryClock clock) {
        this.fileSystem = fileSystem;
        this.cacheFile = cacheFile;
        this.tempFile = new File(cacheFile.getPath() + ".new");
        this.header = header;
        this.index = index;
        this.log = log;
        this.clock = clock;
    }

    /** Sizes the index for the live entries plus {@code extraEntries}. */
    void writeCopy(LogHashFileSystem.Channel source, int extraEntries) throws IOException {
        LivePointers live = collectLivePointers(source);
        live.sortByOffset();
        int newBucketCount = HashIndex.bucketCountFor(live.count + extraEntries);
        long newDataStart = HashIndex.dataStartFor(newBucketCount);
        byte[] head = new byte[(int) newDataStart];
        ByteBuffer headBuffer = ByteBuffer.wrap(head);

        int copied = 0;
        long newAppendPosition = newDataStart;
        LogHashFileSystem.Channel out = fileSystem.open(tempFile, true);
        try {
            out.truncate(0);
            SequentialReader reader = new SequentialReader(source, log.appendPosition());
            SequentialWriter writer = new SequentialWriter(out, newDataStart);
            for (int i = 0; i < live.count; i++) {
                long offset = live.offsets[i];
                long hash = live.hashes[i];
                if (i > 0 && offset == live.offsets[i - 1] && hash == live.hashes[i - 1]) {
                    continue;
                }
                int length = copyEntry(reader, offset, hash, writer);
                if (length < 0) {
                    log.reportDamage("dropping invalid entry at offset " + offset + " while rewriting", null);
                    continue;
                }
                // Several buckets with the same hash only come from damage: the later entry wins, the other is left as dead space.
                if (!HashIndex.insert(headBuffer, newBucketCount, hash, newAppendPosition, live.stamps[i])) {
                    copied++;
                }
                newAppendPosition += length;
            }
            writer.flush();
            header.fillClean(head, newBucketCount, copied, clock);
            out.writeFully(ByteBuffer.wrap(head), 0);
            out.force();
            out.close();
        } catch (IOException | RuntimeException e) {
            closeQuietly(out);
            deleteCopy();
            throw e;
        }
        copyBucketCount = newBucketCount;
        copyEntryCount = copied;
        copyAppendPosition = newAppendPosition;
    }

    /** The cache file's channels must be closed. */
    void moveCopyIntoPlace() throws IOException {
        try {
            fileSystem.move(tempFile, cacheFile);
        } catch (IOException e) {
            deleteCopy();
            throw e;
        }
        index.reset(copyBucketCount, copyEntryCount, copyEntryCount);
        log.reset(HashIndex.dataStartFor(copyBucketCount), copyAppendPosition, 0);
    }

    void deleteCopy() {
        try {
            fileSystem.deleteIfExists(tempFile);
        } catch (IOException e) {
            LOGGER.debug("Could not delete {}.", tempFile, e);
        }
    }

    private LivePointers collectLivePointers(LogHashFileSystem.Channel source) throws IOException {
        LivePointers live = new LivePointers(Math.max(16, Math.min(index.entryCount(), index.bucketCount())));
        index.forEachOccupiedBucket(source, (position, hash, offset, stamp) -> {
            if (log.isEntryOffset(offset)) {
                live.add(offset, hash, stamp);
            }
        });
        return live;
    }

    /** Trims the capacity to the value. Returns the bytes written, or -1 if the entry is invalid. */
    private int copyEntry(SequentialReader reader, long offset, long hash, SequentialWriter writer) throws IOException {
        int at = reader.load(offset, ENTRY_HEADER_SIZE);
        if (at < 0) {
            return -1;
        }
        byte[] window = reader.window;
        ByteBuffer oldHeader = ByteBuffer.wrap(window, at, ENTRY_HEADER_SIZE).slice();
        int capacity = oldHeader.getInt(ENTRY_CAPACITY);
        int valueLen = oldHeader.getInt(ENTRY_VALUE_LEN);
        int storedCrc = oldHeader.getInt(ENTRY_CRC);
        if (!log.isValidHeader(oldHeader, offset, hash)) {
            return -1;
        }
        byte[] newHeader = Arrays.copyOfRange(window, at, at + ENTRY_HEADER_SIZE);
        ByteBuffer.wrap(newHeader).putInt(ENTRY_CAPACITY, valueLen);
        int entryLength = ENTRY_HEADER_SIZE + valueLen;

        if (entryLength <= window.length) {
            at = reader.load(offset, entryLength);
            if (at < 0 || crcOf(window, at, window, at + ENTRY_HEADER_SIZE, valueLen) != storedCrc) {
                return -1;
            }
            if (capacity != valueLen) {
                ByteBuffer.wrap(newHeader).putInt(ENTRY_CRC, crcOf(newHeader, 0, window, at + ENTRY_HEADER_SIZE, valueLen));
            }
            writer.write(newHeader, 0, ENTRY_HEADER_SIZE);
            writer.write(window, at + ENTRY_HEADER_SIZE, valueLen);
            return entryLength;
        }

        LogHashFileSystem.Channel source = reader.channel;
        long valueOffset = offset + ENTRY_HEADER_SIZE;
        CRC32 oldCrc = new CRC32();
        oldCrc.update(window, at, ENTRY_CRC);
        if (!log.updateCrcFromFile(source, valueOffset, valueLen, oldCrc) || (int) oldCrc.getValue() != storedCrc) {
            return -1;
        }
        if (capacity != valueLen) {
            CRC32 newCrc = new CRC32();
            newCrc.update(newHeader, 0, ENTRY_CRC);
            if (!log.updateCrcFromFile(source, valueOffset, valueLen, newCrc)) {
                return -1;
            }
            ByteBuffer.wrap(newHeader).putInt(ENTRY_CRC, (int) newCrc.getValue());
        }
        writer.write(newHeader, 0, ENTRY_HEADER_SIZE);
        if (!log.readInChunks(source, valueOffset, valueLen, (chunk, n) -> writer.write(chunk, 0, n))) {
            throw new IOException("Unexpected end of file while copying the entry at offset " + offset);
        }
        return entryLength;
    }

    private int crcOf(byte[] header, int headerOffset, byte[] value, int valueOffset, int valueLen) {
        crc.reset();
        crc.update(header, headerOffset, ENTRY_CRC);
        crc.update(value, valueOffset, valueLen);
        return (int) crc.getValue();
    }

    private void closeQuietly(LogHashFileSystem.Channel ch) {
        try {
            ch.close();
        } catch (IOException e) {
            LOGGER.debug("Could not close {}.", LogHashPersistentIndexedCache.describe(cacheFile), e);
        }
    }

    private static final class LivePointers {
        long[] offsets;
        long[] hashes;
        int[] stamps;
        int count;

        LivePointers(int initialCapacity) {
            offsets = new long[initialCapacity];
            hashes = new long[initialCapacity];
            stamps = new int[initialCapacity];
        }

        void add(long offset, long hash, int stamp) {
            if (count == offsets.length) {
                offsets = Arrays.copyOf(offsets, count * 2);
                hashes = Arrays.copyOf(hashes, count * 2);
                stamps = Arrays.copyOf(stamps, count * 2);
            }
            offsets[count] = offset;
            hashes[count] = hash;
            stamps[count] = stamp;
            count++;
        }

        /** Heap sort of the arrays by offset, without boxing. */
        void sortByOffset() {
            for (int i = count / 2 - 1; i >= 0; i--) {
                siftDown(i, count);
            }
            for (int end = count - 1; end > 0; end--) {
                swap(0, end);
                siftDown(0, end);
            }
        }

        private void siftDown(int index, int size) {
            int i = index;
            while (true) {
                int child = 2 * i + 1;
                if (child >= size) {
                    return;
                }
                if (child + 1 < size && offsets[child + 1] > offsets[child]) {
                    child++;
                }
                if (offsets[i] >= offsets[child]) {
                    return;
                }
                swap(i, child);
                i = child;
            }
        }

        private void swap(int a, int b) {
            long offset = offsets[a];
            offsets[a] = offsets[b];
            offsets[b] = offset;
            long hash = hashes[a];
            hashes[a] = hashes[b];
            hashes[b] = hash;
            int stamp = stamps[a];
            stamps[a] = stamps[b];
            stamps[b] = stamp;
        }
    }

    private static final class SequentialReader {
        final LogHashFileSystem.Channel channel;
        final byte[] window = new byte[MAX_RETAINED_BUFFER];
        private final ByteBuffer windowBuffer = ByteBuffer.wrap(window);
        private final long fileSize;
        private long windowStart;
        private int windowLength;

        SequentialReader(LogHashFileSystem.Channel channel, long fileSize) {
            this.channel = channel;
            this.fileSize = fileSize;
        }

        /** Returns the index of the bytes in {@link #window}, or -1 at the end of the file. */
        int load(long offset, int length) throws IOException {
            if (offset >= windowStart && offset + length <= windowStart + windowLength) {
                return (int) (offset - windowStart);
            }
            windowBuffer.clear();
            windowBuffer.limit((int) Math.min(window.length, fileSize - offset));
            windowStart = offset;
            windowLength = channel.readUpTo(windowBuffer, offset);
            return length <= windowLength ? 0 : -1;
        }
    }

    private static final class SequentialWriter {
        private final LogHashFileSystem.Channel out;
        private final ByteBuffer buffer = ByteBuffer.allocate(WRITE_BUFFER_SIZE);
        private long position;

        SequentialWriter(LogHashFileSystem.Channel out, long position) {
            this.out = out;
            this.position = position;
        }

        void write(byte[] src, int offset, int length) throws IOException {
            if (length > buffer.remaining()) {
                flush();
                if (length >= buffer.capacity()) {
                    out.writeFully(ByteBuffer.wrap(src, offset, length), position);
                    position += length;
                    return;
                }
            }
            buffer.put(src, offset, length);
        }

        void flush() throws IOException {
            if (buffer.position() > 0) {
                buffer.flip();
                int length = buffer.remaining();
                out.writeFully(buffer, position);
                position += length;
                buffer.clear();
            }
        }
    }
}
