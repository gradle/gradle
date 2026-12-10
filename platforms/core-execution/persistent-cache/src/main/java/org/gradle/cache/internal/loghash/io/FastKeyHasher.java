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

import com.google.common.hash.Hashing;
import org.gradle.internal.serialize.Serializer;
import org.gradle.internal.serialize.kryo.KryoBackedEncoder;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;

/**
 * Uses SipHash-2-4, which is faster than MD5 on short inputs and yields 64 bits directly. Not thread-safe.
 */
public class FastKeyHasher<K> {
    private static final int BUFFER_SIZE = 256;

    private final Serializer<K> serializer;
    private final ExposedByteArrayOutputStream buffer = new ExposedByteArrayOutputStream(BUFFER_SIZE);
    private @Nullable KryoBackedEncoder encoder;

    public FastKeyHasher(Serializer<K> serializer) {
        this.serializer = serializer;
    }

    public long getHashCode(K key) throws Exception {
        buffer.reset();
        KryoBackedEncoder keyEncoder = encoder;
        if (keyEncoder == null) {
            keyEncoder = new KryoBackedEncoder(buffer, BUFFER_SIZE);
            encoder = keyEncoder;
        }
        boolean serialized = false;
        try {
            serializer.write(keyEncoder, key);
            keyEncoder.flush();
            serialized = true;
        } finally {
            if (!serialized) {
                // The encoder may hold bytes of the failed key.
                encoder = null;
            }
        }
        return Hashing.sipHash24().hashBytes(buffer.getBuffer(), 0, buffer.size()).asLong();
    }

    private static class ExposedByteArrayOutputStream extends ByteArrayOutputStream {
        ExposedByteArrayOutputStream(int size) {
            super(size);
        }

        byte[] getBuffer() {
            return buf;
        }
    }
}
