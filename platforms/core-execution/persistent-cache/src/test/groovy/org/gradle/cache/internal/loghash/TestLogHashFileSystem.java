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

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An in-memory file system for {@link LogHashPersistentIndexedCache} that can record every mutating
 * operation, replay a prefix of them (optionally tearing the next write), and inject failures.
 * Files may be sparse: bytes past the stored array read as zeros.
 */
class TestLogHashFileSystem implements LogHashFileSystem {

    enum Kind { OPEN, CREATE, WRITE, TRUNCATE, FORCE, MOVE, DELETE }

    static final class Event {
        final Kind kind;
        final String path;
        final long position;
        final byte[] data;
        final @Nullable String target;

        Event(Kind kind, String path, long position, byte[] data, @Nullable String target) {
            this.kind = kind;
            this.path = path;
            this.position = position;
            this.data = data;
            this.target = target;
        }

        @Override
        public String toString() {
            return kind + " " + new File(path).getName() + " @" + position + " len " + data.length + (target != null ? " -> " + new File(target).getName() : "");
        }
    }

    /** Decides whether an operation fails. A write failure may first apply some of its bytes. */
    interface Fault {
        /**
         * @return -1 to let the operation proceed, otherwise the number of bytes of a write to apply before it fails
         */
        int check(Kind kind, String path, long position, int length);
    }

    static final class FileData {
        byte[] bytes;
        long length;

        FileData(byte[] bytes, long length) {
            this.bytes = bytes;
            this.length = length;
        }

        FileData copy() {
            return new FileData(Arrays.copyOf(bytes, (int) Math.min(bytes.length, length)), length);
        }

        void write(long position, byte[] src, int offset, int count) {
            long end = position + count;
            if (end > bytes.length) {
                bytes = Arrays.copyOf(bytes, (int) Math.max(end, Math.min(Integer.MAX_VALUE - 8, 2L * bytes.length)));
            }
            System.arraycopy(src, offset, bytes, (int) position, count);
            length = Math.max(length, end);
        }

        void truncate(long size) {
            if (size < length) {
                length = size;
                if (size < bytes.length) {
                    Arrays.fill(bytes, (int) size, bytes.length, (byte) 0);
                }
            }
        }

        byte[] content() {
            byte[] result = new byte[(int) length];
            System.arraycopy(bytes, 0, result, 0, (int) Math.min(bytes.length, length));
            return result;
        }
    }

    final Map<String, FileData> files = new HashMap<>();
    final Set<String> readOnlyPaths = new HashSet<>();
    final List<Event> events = new ArrayList<>();
    boolean recording;
    /** Counted while recording. */
    int readCalls;
    long readBytes;
    @Nullable Fault fault;

    TestLogHashFileSystem copy() {
        TestLogHashFileSystem copy = new TestLogHashFileSystem();
        for (Map.Entry<String, FileData> entry : files.entrySet()) {
            copy.files.put(entry.getKey(), entry.getValue().copy());
        }
        copy.readOnlyPaths.addAll(readOnlyPaths);
        return copy;
    }

    /**
     * Applies the first {@code count} recorded events of {@code recorded} to a copy of this file system, then
     * the first {@code tornBytes} bytes of the next event, which must be a write.
     */
    TestLogHashFileSystem replay(List<Event> recorded, int count, int tornBytes) {
        TestLogHashFileSystem result = copy();
        for (int i = 0; i < count; i++) {
            result.apply(recorded.get(i), recorded.get(i).data.length);
        }
        if (tornBytes > 0) {
            Event next = recorded.get(count);
            if (next.kind != Kind.WRITE) {
                throw new IllegalArgumentException("Only writes can be torn: " + next);
            }
            result.apply(next, tornBytes);
        }
        return result;
    }

    void apply(Event event, int bytes) {
        switch (event.kind) {
            case CREATE:
                files.put(event.path, new FileData(new byte[0], 0));
                break;
            case WRITE:
                file(event.path).write(event.position, event.data, 0, bytes);
                break;
            case TRUNCATE:
                file(event.path).truncate(event.position);
                break;
            case MOVE:
                files.put(event.target, file(event.path));
                files.remove(event.path);
                break;
            case DELETE:
                files.remove(event.path);
                break;
            default:
                break;
        }
    }

    boolean isMutating(Event event) {
        return event.kind != Kind.OPEN && event.kind != Kind.FORCE;
    }

    FileData file(String path) {
        FileData data = files.get(path);
        if (data == null) {
            throw new IllegalStateException("No file " + path);
        }
        return data;
    }

    FileData file(File file) {
        return file(file.getPath());
    }

    byte[] content(File file) {
        return file(file).content();
    }

    void setContent(File file, byte[] content) {
        files.put(file.getPath(), new FileData(content.clone(), content.length));
    }

    private void check(Kind kind, String path, long position, int length) throws IOException {
        Fault current = fault;
        if (current != null && current.check(kind, path, position, length) >= 0) {
            throw new IOException("Injected failure: " + kind + " " + path + " @" + position);
        }
    }

    private void record(Kind kind, String path, long position, byte[] data, @Nullable String target) {
        if (recording) {
            events.add(new Event(kind, path, position, data, target));
        }
    }

    @Override
    public Channel open(File file, boolean writable) throws IOException {
        String path = file.getPath();
        check(Kind.OPEN, path, 0, 0);
        if (writable && readOnlyPaths.contains(path)) {
            throw new AccessDeniedException(path);
        }
        FileData data = files.get(path);
        if (data == null) {
            if (!writable) {
                throw new NoSuchFileException(path);
            }
            data = new FileData(new byte[0], 0);
            files.put(path, data);
            record(Kind.CREATE, path, 0, new byte[0], null);
        }
        return new MemoryChannel(path, data, writable);
    }

    @Override
    public boolean exists(File file) {
        return files.containsKey(file.getPath());
    }

    @Override
    public void move(File source, File target) throws IOException {
        check(Kind.MOVE, source.getPath(), 0, 0);
        FileData data = files.get(source.getPath());
        if (data == null) {
            throw new NoSuchFileException(source.getPath());
        }
        if (readOnlyPaths.contains(target.getPath())) {
            throw new AccessDeniedException(target.getPath());
        }
        record(Kind.MOVE, source.getPath(), 0, new byte[0], target.getPath());
        files.remove(source.getPath());
        files.put(target.getPath(), data);
    }

    @Override
    public void deleteIfExists(File file) throws IOException {
        check(Kind.DELETE, file.getPath(), 0, 0);
        if (files.containsKey(file.getPath())) {
            if (readOnlyPaths.contains(file.getPath())) {
                throw new AccessDeniedException(file.getPath());
            }
            record(Kind.DELETE, file.getPath(), 0, new byte[0], null);
            files.remove(file.getPath());
        }
    }

    private final class MemoryChannel implements Channel {
        private final String path;
        private final FileData data;
        private final boolean writable;
        private boolean closed;

        MemoryChannel(String path, FileData data, boolean writable) {
            this.path = path;
            this.data = data;
            this.writable = writable;
        }

        private void ensureOpen() throws IOException {
            if (closed) {
                throw new IOException("Channel is closed");
            }
        }

        private void ensureWritable() {
            if (!writable) {
                throw new AssertionError("Write to read-only channel of " + path);
            }
        }

        @Override
        public int read(ByteBuffer dst, long position) throws IOException {
            ensureOpen();
            if (position >= data.length) {
                return -1;
            }
            int n = (int) Math.min(dst.remaining(), data.length - position);
            if (recording) {
                readCalls++;
                readBytes += n;
            }
            int stored = (int) Math.max(0, Math.min(n, data.bytes.length - position));
            if (stored > 0) {
                dst.put(data.bytes, (int) position, stored);
            }
            for (int i = stored; i < n; i++) {
                dst.put((byte) 0);
            }
            return n;
        }

        @Override
        public int write(ByteBuffer src, long position) throws IOException {
            ensureOpen();
            ensureWritable();
            int length = src.remaining();
            byte[] bytes = new byte[length];
            src.get(bytes);
            Fault current = fault;
            int partial = current == null ? -1 : current.check(Kind.WRITE, path, position, length);
            if (partial >= 0) {
                int applied = Math.min(partial, length);
                record(Kind.WRITE, path, position, Arrays.copyOf(bytes, applied), null);
                data.write(position, bytes, 0, applied);
                throw new IOException("Injected failure: WRITE " + path + " @" + position + " after " + applied + " bytes");
            }
            record(Kind.WRITE, path, position, bytes, null);
            data.write(position, bytes, 0, length);
            return length;
        }

        @Override
        public long size() throws IOException {
            ensureOpen();
            return data.length;
        }

        @Override
        public void truncate(long size) throws IOException {
            ensureOpen();
            ensureWritable();
            check(Kind.TRUNCATE, path, size, 0);
            if (size < data.length) {
                record(Kind.TRUNCATE, path, size, new byte[0], null);
                data.truncate(size);
            }
        }

        @Override
        public void force() throws IOException {
            ensureOpen();
            check(Kind.FORCE, path, 0, 0);
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
