/*
 * Copyright 2010 the original author or authors.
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

import com.google.common.annotations.VisibleForTesting;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * The cache file. Reads and writes byte ranges at absolute positions with one seek and one read or write call each.
 * New blocks are placed at the end. The file grows in chunks and is trimmed to the last block on close.
 */
final class BTreeFile {
    static final long FILE_GROWTH_CHUNK_SIZE = 64 * 1024;
    // RandomAccessFile copies through a native buffer as large as the request; larger buffers cost more than extra calls
    private static final int IO_CHUNK_SIZE = 1024 * 1024;

    private final File cacheFile;
    private @Nullable RandomAccessFile file;
    private long nextBlock;
    private long currentFileSize;
    @VisibleForTesting
    int setLengthCalls;
    @VisibleForTesting
    int writesPastEnd;
    @VisibleForTesting
    long growthChunkSize = FILE_GROWTH_CHUNK_SIZE;
    @VisibleForTesting
    @Nullable WriteObserver beforeWrite;
    @VisibleForTesting
    @Nullable GrowthObserver beforeGrowth;

    @VisibleForTesting
    interface WriteObserver {
        /**
         * @param blockType the type byte of the block; can be 0 for a value that is overwritten in place
         * @param isWholeBlock whether the block is written from its start, as new blocks and the header are, or only its changed part
         */
        void beforeWrite(long pos, int length, byte blockType, boolean isWholeBlock) throws IOException;
    }

    @VisibleForTesting
    interface GrowthObserver {
        void beforeGrowth(long newFileSize) throws IOException;
    }

    BTreeFile(File cacheFile) {
        this.cacheFile = cacheFile;
    }

    /**
     * Returns true if the file is empty.
     */
    boolean open() throws IOException {
        cacheFile.getParentFile().mkdirs();
        RandomAccessFile file = openRandomAccessFile();
        this.file = file;
        currentFileSize = file.length();
        nextBlock = currentFileSize;
        return currentFileSize == 0;
    }

    private RandomAccessFile openRandomAccessFile() throws FileNotFoundException {
        try {
            return new RandomAccessFile(cacheFile, "rw");
        } catch (FileNotFoundException e) {
            return new RandomAccessFile(cacheFile, "r");
        }
    }

    boolean isOpen() {
        return file != null;
    }

    void close() throws IOException {
        RandomAccessFile file = this.file;
        if (file == null) {
            return;
        }
        this.file = null;
        IOException failure = null;
        try {
            // A daemon killed before close leaves at most one chunk of padding
            if (nextBlock < currentFileSize) {
                setLengthCalls++;
                file.setLength(nextBlock);
            }
        } catch (IOException e) {
            failure = e;
        } finally {
            try {
                // Close even if setLength fails: on Windows a leaked handle can keep a new daemon from opening the cache
                file.close();
            } catch (IOException e) {
                if (failure != null) {
                    failure.addSuppressed(e);
                } else {
                    failure = e;
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Closes the file as a killed process would leave it: without trimming the growth padding.
     */
    @VisibleForTesting
    void abandon() throws IOException {
        RandomAccessFile file = this.file;
        this.file = null;
        if (file != null) {
            file.close();
        }
    }

    void clear() throws IOException {
        setLengthCalls++;
        file().setLength(0);
        currentFileSize = 0;
        nextBlock = 0;
    }

    /**
     * The file size including the growth padding. Every block that was read or written lies below it.
     */
    long length() {
        return currentFileSize;
    }

    /**
     * Places a block at the end of the file and grows the file to cover it before it is written.
     */
    long allocate(int size) throws IOException {
        long pos = nextBlock;
        nextBlock += size;
        // Growing first means no write ever extends the file, which on a journaling file system is another metadata commit
        growTo(nextBlock);
        return pos;
    }

    /**
     * Reads up to {@code length} bytes and returns how many were read; fewer only at the end of the file.
     */
    int read(long pos, byte[] buffer, int offset, int length) throws IOException {
        RandomAccessFile file = file();
        file.seek(pos);
        int total = 0;
        while (total < length) {
            int read = file.read(buffer, offset + total, Math.min(length - total, IO_CHUNK_SIZE));
            if (read < 0) {
                break;
            }
            total += read;
        }
        return total;
    }

    /**
     * Reads the start of a block and checks its envelope: the block starts inside the file, has the given type,
     * and has a payload size of at least {@code minPayloadSize} that fits the file. Returns the number of bytes read.
     */
    int readBlockStart(String blockName, byte type, long pos, byte[] buffer, int maxRead, int minRead, int minPayloadSize) throws IOException {
        long fileLength = currentFileSize;
        if (pos < 0 || pos >= fileLength - BTreeBlockImage.HEADER_SIZE) {
            throw corrupted(blockName, pos);
        }
        int read = read(pos, buffer, 0, (int) Math.min(maxRead, fileLength - pos));
        if (read < minRead || buffer[0] != type) {
            throw corrupted(blockName, pos);
        }
        int payloadSize = BTreeBlockImage.payloadSize(buffer);
        if (payloadSize < minPayloadSize || pos + BTreeBlockImage.BLOCK_OVERHEAD + payloadSize > fileLength) {
            throw corrupted(blockName, pos);
        }
        return read;
    }

    void write(long pos, byte[] buffer, int offset, int length) throws IOException {
        write(pos, buffer, offset, length, false);
    }

    private void write(long pos, byte[] buffer, int offset, int length, boolean isWholeBlock) throws IOException {
        RandomAccessFile file = file();
        if (pos + length > currentFileSize) {
            writesPastEnd++;
        }
        file.seek(pos);
        WriteObserver beforeWrite = this.beforeWrite;
        for (int done = 0; done < length; done += IO_CHUNK_SIZE) {
            int slice = Math.min(length - done, IO_CHUNK_SIZE);
            if (beforeWrite != null) {
                beforeWrite.beforeWrite(pos + done, slice, buffer[0], isWholeBlock);
            }
            file.write(buffer, offset + done, slice);
        }
    }

    /**
     * Writes the bytes of a block and grows the file to cover the whole block, including its unwritten reserve.
     * The file covers the reserve of every block placed by {@link #allocate} already; only a damaged file can be shorter.
     */
    void writeBlock(long pos, byte[] buffer, int offset, int length, int blockSize) throws IOException {
        write(pos, buffer, offset, length, true);
        growTo(pos + blockSize);
    }

    private void growTo(long end) throws IOException {
        if (end > currentFileSize) {
            // Growing in chunks saves ftruncate calls, which are expensive metadata commits on cloud block storage such as EBS
            long nextFileSize = (end + growthChunkSize - 1) / growthChunkSize * growthChunkSize;
            GrowthObserver beforeGrowth = this.beforeGrowth;
            if (beforeGrowth != null) {
                beforeGrowth.beforeGrowth(nextFileSize);
            }
            setLengthCalls++;
            file().setLength(nextFileSize);
            currentFileSize = nextFileSize;
        }
    }

    File cacheFile() {
        return cacheFile;
    }

    CorruptedCacheException corrupted(String block, long pos) {
        return new CorruptedCacheException(String.format("Corrupted %s %d found in %s.", block, pos, this));
    }

    private RandomAccessFile file() {
        RandomAccessFile file = this.file;
        if (file == null) {
            throw new IllegalStateException("Cache file has not been opened");
        }
        return file;
    }

    @Override
    public String toString() {
        return "cache '" + cacheFile + "'";
    }
}
