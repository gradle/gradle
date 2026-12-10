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

import org.gradle.cache.internal.loghash.io.FastKeyHasher;
import org.gradle.internal.serialize.BaseSerializerFactory;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.zip.CRC32;

import static org.gradle.cache.internal.loghash.FileHeader.HDR_FLAGS;
import static org.gradle.cache.internal.loghash.FileHeader.HDR_STATE_CRC;
import static org.gradle.cache.internal.loghash.FileHeader.HDR_BUCKET_COUNT;
import static org.gradle.cache.internal.loghash.FileHeader.HEADER_SIZE;
import static org.gradle.cache.internal.loghash.HashIndex.BUCKET_SIZE;

final class LogHashTestSupport {
    static final File CACHE_FILE = new File("/caches/cache.bin");
    static final File TEMP_FILE = new File("/caches/cache.bin.new");

    private LogHashTestSupport() {
    }

    static LogHashPersistentIndexedCache<String, String> open(TestLogHashFileSystem fileSystem) {
        return open(fileSystem, 0, () -> {
            throw new AssertionError("A cache without expiry reads the calendar");
        });
    }

    static LogHashPersistentIndexedCache<String, String> open(TestLogHashFileSystem fileSystem, int expiryDays, IntSupplier currentEpochDay) {
        return new LogHashPersistentIndexedCache<>(CACHE_FILE, BaseSerializerFactory.STRING_SERIALIZER, BaseSerializerFactory.STRING_SERIALIZER, fileSystem, expiryDays, currentEpochDay);
    }

    static long keyHash(String key) throws Exception {
        long hash = new FastKeyHasher<>(BaseSerializerFactory.STRING_SERIALIZER).getHashCode(key);
        return hash == 0 ? 1 : hash;
    }

    /** The stamp of every bucket that is not empty and not a tombstone, by key hash. */
    static Map<Long, Integer> stamps(TestLogHashFileSystem fileSystem) {
        ByteBuffer file = ByteBuffer.wrap(fileSystem.content(CACHE_FILE));
        int bucketCount = file.getInt(HDR_BUCKET_COUNT);
        Map<Long, Integer> stamps = new HashMap<>();
        for (int bucket = 0; bucket < bucketCount; bucket++) {
            int position = HEADER_SIZE + bucket * BUCKET_SIZE;
            long hash = file.getLong(position);
            if (hash != 0 && file.getLong(position + 8) != HashIndex.TOMBSTONE) {
                stamps.put(hash, file.getShort(position + 8) & 0xFFFF);
            }
        }
        return stamps;
    }

    /** A value that names its key and version, so a value read for the wrong key or version is unmistakable. */
    static String value(String key, int version, int padding) {
        char[] chars = new char[padding];
        Arrays.fill(chars, (char) ('a' + version % 26));
        return key + "@" + version + ":" + new String(chars);
    }

    static ByteBuffer header(TestLogHashFileSystem fileSystem) {
        return ByteBuffer.wrap(Arrays.copyOf(fileSystem.content(CACHE_FILE), HEADER_SIZE));
    }

    static boolean isClean(TestLogHashFileSystem fileSystem) {
        ByteBuffer header = header(fileSystem);
        CRC32 crc = new CRC32();
        crc.update(header.array(), HDR_FLAGS, HDR_STATE_CRC - HDR_FLAGS);
        return header.getInt(HDR_FLAGS) == 0 && (int) crc.getValue() == header.getInt(HDR_STATE_CRC);
    }
}
