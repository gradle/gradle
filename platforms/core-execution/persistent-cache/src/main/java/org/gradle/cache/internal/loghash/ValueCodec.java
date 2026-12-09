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

import org.gradle.cache.internal.loghash.io.ResettableByteArrayInputStream;
import org.gradle.internal.serialize.Serializer;
import org.gradle.internal.serialize.kryo.KryoBackedDecoder;
import org.gradle.internal.serialize.kryo.KryoBackedEncoder;
import org.jspecify.annotations.Nullable;

import java.io.OutputStream;
import java.util.Arrays;

/**
 * Serializes and deserializes values, reusing the encoder, the decoder and their buffers between operations.
 * A buffer that may have grown past {@link #MAX_RETAINED_BUFFER} is dropped after the operation.
 */
final class ValueCodec<V> {
    static final int MAX_RETAINED_BUFFER = 1024 * 1024;

    private static final int CODEC_BUFFER_SIZE = 512;

    private final Serializer<V> serializer;
    private @Nullable EntryBuffer entryBuffer;
    private @Nullable KryoBackedEncoder encoder;
    private @Nullable ResettableByteArrayInputStream decoderInput;
    private @Nullable KryoBackedDecoder decoder;

    ValueCodec(Serializer<V> serializer) {
        this.serializer = serializer;
    }

    /** Returns the value's length, without the entry header in front of it. */
    int encode(V value) throws Exception {
        EntryBuffer buffer = entryBuffer;
        KryoBackedEncoder valueEncoder = encoder;
        if (buffer == null || valueEncoder == null) {
            buffer = new EntryBuffer();
            valueEncoder = new KryoBackedEncoder(buffer, CODEC_BUFFER_SIZE);
            entryBuffer = buffer;
            encoder = valueEncoder;
        }
        buffer.reset(EntryLog.ENTRY_HEADER_SIZE);
        boolean serialized = false;
        try {
            serializer.write(valueEncoder, value);
            valueEncoder.flush();
            serialized = true;
        } finally {
            if (!serialized) {
                // The encoder may hold bytes of the failed value.
                encoder = null;
            }
        }
        return buffer.size() - EntryLog.ENTRY_HEADER_SIZE;
    }

    /** The buffer the last {@link #encode} wrote to. */
    EntryBuffer encoded() {
        EntryBuffer buffer = entryBuffer;
        if (buffer == null) {
            throw new IllegalStateException();
        }
        return buffer;
    }

    @Nullable
    V decode(byte[] bytes, int offset, int length) throws Exception {
        ResettableByteArrayInputStream input = decoderInput;
        KryoBackedDecoder valueDecoder = decoder;
        if (input == null || valueDecoder == null) {
            input = new ResettableByteArrayInputStream();
            valueDecoder = new KryoBackedDecoder(input, CODEC_BUFFER_SIZE);
            decoderInput = input;
            decoder = valueDecoder;
        }
        input.setData(bytes, offset, length);
        valueDecoder.restart(input);
        try {
            return serializer.read(valueDecoder);
        } finally {
            input.clear();
            if (length > MAX_RETAINED_BUFFER / 2) {
                // Kryo's Input keeps a char array as long as the longest string it read: up to two bytes per value byte.
                decoderInput = null;
                decoder = null;
            }
        }
    }

    void releaseLargeBuffers() {
        EntryBuffer buffer = entryBuffer;
        if (buffer != null && buffer.array().length > MAX_RETAINED_BUFFER) {
            releaseEncoder();
        }
    }

    void releaseEncoder() {
        entryBuffer = null;
        encoder = null;
    }

    int entryBufferSize() {
        EntryBuffer buffer = entryBuffer;
        return buffer == null ? 0 : buffer.array().length;
    }

    int decoderInputSize() {
        ResettableByteArrayInputStream input = decoderInput;
        return input == null ? 0 : input.arrayLength();
    }

    /** Exposes its array, so an entry is written without a copy. */
    static final class EntryBuffer extends OutputStream {
        private static final int INITIAL_SIZE = 256;

        private byte[] bytes = new byte[INITIAL_SIZE];
        private int count;

        byte[] array() {
            return bytes;
        }

        int size() {
            return count;
        }

        void reset(int reserved) {
            count = reserved;
        }

        void zeroFill(int from, int to) {
            ensureCapacity(to);
            Arrays.fill(bytes, from, to, (byte) 0);
        }

        @Override
        public void write(int b) {
            ensureCapacity(count + 1);
            bytes[count++] = (byte) b;
        }

        @Override
        public void write(byte[] src, int offset, int length) {
            ensureCapacity(count + length);
            System.arraycopy(src, offset, bytes, count, length);
            count += length;
        }

        private void ensureCapacity(int required) {
            if (required < 0) {
                throw new IllegalArgumentException("Value too large");
            }
            if (required > bytes.length) {
                long grown = Math.max(required, 2L * bytes.length);
                bytes = Arrays.copyOf(bytes, (int) Math.min(Integer.MAX_VALUE - 8, grown));
            }
        }
    }
}
