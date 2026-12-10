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
package org.gradle.cache.internal.loghash.io;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Every file operation of the LogHash cache goes through this interface, so tests can
 * record, replay and fail them deterministically.
 */
public interface LogHashFileSystem {

    LogHashFileSystem DEFAULT = new DefaultLogHashFileSystem();

    /** A writable open creates the file when missing. */
    Channel open(File file, boolean writable) throws IOException;

    boolean exists(File file);

    /** Atomic where the file system supports it. */
    void move(File source, File target) throws IOException;

    void deleteIfExists(File file) throws IOException;

    interface Channel extends Closeable {
        // A larger call makes the JDK cache an equally large native buffer per thread. On the benchmark
        // machine, one multi-MB write also made every later small write to the same file 30x slower.
        int MAX_IO_SIZE = 256 * 1024;

        /** Returns -1 at the end of the file. */
        int read(ByteBuffer dst, long position) throws IOException;

        int write(ByteBuffer src, long position) throws IOException;

        long size() throws IOException;

        void truncate(long size) throws IOException;

        /** Forces content and metadata. */
        void force() throws IOException;

        /** Reads until the buffer is full or the file ends. */
        default int readUpTo(ByteBuffer buffer, long position) throws IOException {
            int start = buffer.position();
            int end = buffer.limit();
            long pos = position;
            try {
                while (buffer.position() < end) {
                    buffer.limit(Math.min(end, buffer.position() + MAX_IO_SIZE));
                    int n = read(buffer, pos);
                    if (n <= 0) {
                        break;
                    }
                    pos += n;
                }
            } finally {
                buffer.limit(end);
            }
            return buffer.position() - start;
        }

        default void readFully(ByteBuffer buffer, long position) throws IOException {
            if (buffer.remaining() > readUpTo(buffer, position)) {
                throw new IOException("Unexpected end of file at position " + position);
            }
        }

        /** Writes in order, so a crash leaves a prefix written, like a single torn write. */
        default void writeFully(ByteBuffer buffer, long position) throws IOException {
            int end = buffer.limit();
            long pos = position;
            try {
                while (buffer.position() < end) {
                    buffer.limit(Math.min(end, buffer.position() + MAX_IO_SIZE));
                    int n = write(buffer, pos);
                    if (n <= 0) {
                        throw new IOException("Could not write at position " + pos);
                    }
                    pos += n;
                }
            } finally {
                buffer.limit(end);
            }
        }
    }

    final class DefaultLogHashFileSystem implements LogHashFileSystem {
        @Override
        public Channel open(File file, boolean writable) throws IOException {
            if (writable) {
                File parent = file.getParentFile();
                if (parent != null) {
                    // A failure surfaces when the file is opened.
                    parent.mkdirs();
                }
                return new DefaultChannel(FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE));
            }
            return new DefaultChannel(FileChannel.open(file.toPath(), StandardOpenOption.READ));
        }

        @Override
        public boolean exists(File file) {
            return file.exists();
        }

        @Override
        public void move(File source, File target) throws IOException {
            try {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicMoveFailure) {
                try {
                    Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    e.addSuppressed(atomicMoveFailure);
                    throw e;
                }
            }
        }

        @Override
        public void deleteIfExists(File file) throws IOException {
            Files.deleteIfExists(file.toPath());
        }
    }

    final class DefaultChannel implements Channel {
        private final FileChannel channel;

        DefaultChannel(FileChannel channel) {
            this.channel = channel;
        }

        @Override
        public int read(ByteBuffer dst, long position) throws IOException {
            return channel.read(dst, position);
        }

        @Override
        public int write(ByteBuffer src, long position) throws IOException {
            return channel.write(src, position);
        }

        @Override
        public long size() throws IOException {
            return channel.size();
        }

        @Override
        public void truncate(long size) throws IOException {
            channel.truncate(size);
        }

        @Override
        public void force() throws IOException {
            channel.force(true);
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }
}
