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

package org.gradle.cache.internal;

import org.gradle.cache.internal.btree.BTreePersistentIndexedCache;
import org.gradle.cache.internal.indexed.PersistentIndexedCache;
import org.gradle.cache.internal.loghash.LogHashPersistentIndexedCache;
import org.gradle.internal.serialize.Serializer;
import org.jspecify.annotations.Nullable;

import java.io.File;

/**
 * The on-disk format of an indexed cache, with the file extension it owns.
 *
 * Each format has its own file, so formats never read or write each other's files.
 * Older Gradle versions keep using {@code <name>.bin} as a BTree in directories shared across versions.
 */
enum IndexedCacheFormat {
    LOG_HASH(".v2.bin") {
        @Override
        <K, V> PersistentIndexedCache<K, V> open(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer, int unusedEntryExpiryDays) {
            return new LogHashPersistentIndexedCache<>(cacheFile, keySerializer, valueSerializer, unusedEntryExpiryDays);
        }
    },
    BTREE(".bin") {
        @Override
        <K, V> PersistentIndexedCache<K, V> open(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer, int unusedEntryExpiryDays) {
            return new BTreePersistentIndexedCache<>(cacheFile, keySerializer, valueSerializer);
        }
    };

    /**
     * Internal rollback switch: {@code btree} selects the BTree format; any other value selects the default.
     */
    static final String ENGINE_PROPERTY = "org.gradle.internal.indexed-cache.engine";

    static final IndexedCacheFormat DEFAULT = LOG_HASH;

    /**
     * The format of Gradle versions before 10.0, for files shared with those versions.
     */
    static final IndexedCacheFormat LEGACY = BTREE;

    private final String fileExtension;

    IndexedCacheFormat(String fileExtension) {
        this.fileExtension = fileExtension;
    }

    String getFileExtension() {
        return fileExtension;
    }

    File cacheFile(File baseDir, String cacheName) {
        return new File(baseDir, cacheName + fileExtension);
    }

    /**
     * {@code unusedEntryExpiryDays} 0 keeps entries; the BTree format always keeps them.
     */
    abstract <K, V> PersistentIndexedCache<K, V> open(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer, int unusedEntryExpiryDays);

    static IndexedCacheFormat fromSystemProperty() {
        return fromEngineName(System.getProperty(ENGINE_PROPERTY));
    }

    static IndexedCacheFormat fromEngineName(@Nullable String engine) {
        return "btree".equals(engine) ? BTREE : DEFAULT;
    }
}
