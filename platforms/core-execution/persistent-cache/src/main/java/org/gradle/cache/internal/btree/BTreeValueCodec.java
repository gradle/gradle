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

import org.gradle.internal.serialize.Serializer;
import org.gradle.internal.serialize.kryo.KryoBackedDecoder;
import org.gradle.internal.serialize.kryo.KryoBackedEncoder;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Serializes values into a reusable buffer that leaves room for the block header in front and the trailer behind,
 * so a data block goes out in one write. Buffers that grew large are dropped after use.
 */
final class BTreeValueCodec<V> {
    static final int MAX_RETAINED_BUFFER = 1024 * 1024;

    private final Serializer<V> serializer;
    private final int reserved;
    private @Nullable BlockBuffer buffer;
    private @Nullable KryoBackedEncoder encoder;
    private @Nullable ResettableInput decoderInput;
    private @Nullable KryoBackedDecoder decoder;

    BTreeValueCodec(Serializer<V> serializer, int reserved) {
        this.serializer = serializer;
        this.reserved = reserved;
    }

    /**
     * Returns the length of the serialized value, which starts at {@code reserved} in {@link #encoded(int)}.
     */
    int encode(V value) throws Exception {
        BlockBuffer buffer = this.buffer;
        KryoBackedEncoder encoder = this.encoder;
        if (buffer == null || encoder == null) {
            buffer = new BlockBuffer();
            encoder = new KryoBackedEncoder(buffer);
            this.buffer = buffer;
            this.encoder = encoder;
        }
        buffer.count = reserved;
        boolean serialized = false;
        try {
            serializer.write(encoder, value);
            encoder.flush();
            serialized = true;
        } finally {
            if (!serialized) {
                // The encoder may still buffer bytes of the failed value
                this.encoder = null;
            }
        }
        return buffer.count - reserved;
    }

    /**
     * The buffer of the last {@link #encode}, with room for {@code extra} more bytes after the value.
     */
    byte[] encoded(int extra) {
        BlockBuffer buffer = this.buffer;
        if (buffer == null) {
            throw new IllegalStateException();
        }
        buffer.ensureCapacity(buffer.count + extra);
        return buffer.bytes;
    }

    @Nullable
    V decode(byte[] bytes, int offset, int length) throws Exception {
        ResettableInput input = decoderInput;
        KryoBackedDecoder decoder = this.decoder;
        if (input == null || decoder == null) {
            input = new ResettableInput();
            decoder = new KryoBackedDecoder(input);
            decoderInput = input;
            this.decoder = decoder;
        }
        input.setData(bytes, offset, length);
        decoder.restart(input);
        try {
            return serializer.read(decoder);
        } finally {
            input.setData(ResettableInput.NO_BYTES, 0, 0);
            if (length > MAX_RETAINED_BUFFER / 2) {
                // Kryo's Input keeps a char array as long as the longest string it read: up to two bytes per value byte
                decoderInput = null;
                this.decoder = null;
            }
        }
    }

    void releaseLargeBuffers() {
        BlockBuffer buffer = this.buffer;
        if (buffer != null && buffer.bytes.length > MAX_RETAINED_BUFFER) {
            this.buffer = null;
            encoder = null;
        }
    }

    void releaseBuffers() {
        buffer = null;
        encoder = null;
        decoderInput = null;
        decoder = null;
    }

    private static final class BlockBuffer extends OutputStream {
        byte[] bytes = new byte[256];
        int count;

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

        void ensureCapacity(int required) {
            if (required < 0) {
                throw new IllegalArgumentException("Value too large");
            }
            if (required > bytes.length) {
                long grown = Math.max(required, 2L * bytes.length);
                bytes = Arrays.copyOf(bytes, (int) Math.min(Integer.MAX_VALUE - 8, grown));
            }
        }
    }

    private static final class ResettableInput extends ByteArrayInputStream {
        static final byte[] NO_BYTES = new byte[0];

        ResettableInput() {
            super(NO_BYTES);
        }

        void setData(byte[] data, int offset, int length) {
            buf = data;
            pos = offset;
            count = offset + length;
            mark = offset;
        }
    }
}
