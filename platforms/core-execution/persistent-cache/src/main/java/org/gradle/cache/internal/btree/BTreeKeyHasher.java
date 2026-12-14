/*
 * Copyright 2014 the original author or authors.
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

import org.gradle.internal.UncheckedException;
import org.gradle.internal.serialize.Serializer;
import org.gradle.internal.serialize.kryo.KryoBackedEncoder;
import org.jspecify.annotations.Nullable;

import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Hashes a key to the 64 bit hash the index is sorted by: the low 8 bytes of the MD5 digest of the serialized key.
 */
final class BTreeKeyHasher<K> {
    private final Serializer<K> serializer;
    private final MessageDigest messageDigest;
    private final byte[] digest = new byte[16];
    private @Nullable KryoBackedEncoder encoder;

    BTreeKeyHasher(Serializer<K> serializer) {
        this.serializer = serializer;
        try {
            messageDigest = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }

    private KryoBackedEncoder newEncoder() {
        return new KryoBackedEncoder(new OutputStream() {
            @Override
            public void write(int b) {
                messageDigest.update((byte) b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                messageDigest.update(b, off, len);
            }
        });
    }

    long getHashCode(K key) throws Exception {
        KryoBackedEncoder encoder = this.encoder;
        if (encoder == null) {
            encoder = newEncoder();
            this.encoder = encoder;
        }
        boolean hashed = false;
        try {
            serializer.write(encoder, key);
            encoder.flush();
            messageDigest.digest(digest, 0, digest.length);
            hashed = true;
        } finally {
            if (!hashed) {
                // Do not let the bytes of a failed key leak into the next hash
                this.encoder = null;
                messageDigest.reset();
            }
        }
        // The same as new BigInteger(digest).longValue()
        return BTreeBlockImage.getLong(digest, 8);
    }

    void releaseBuffers() {
        encoder = null;
    }
}
