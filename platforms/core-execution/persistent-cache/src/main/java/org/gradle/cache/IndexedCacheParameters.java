/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.cache;

import org.gradle.internal.serialize.BaseSerializerFactory;
import org.gradle.internal.serialize.Serializer;
import org.jspecify.annotations.Nullable;

public class IndexedCacheParameters<K, V> {
    private static final BaseSerializerFactory SERIALIZER_FACTORY = new BaseSerializerFactory();

    private final String cacheName;
    private final Serializer<K> keySerializer;
    private final Serializer<V> valueSerializer;
    private final @Nullable CacheDecorator cacheDecorator;
    private final boolean legacyFormat;
    private final int unusedEntryExpiryDays;

    public static <K, V> IndexedCacheParameters<K, V> of(String cacheName, Serializer<K> keySerializer, Serializer<V> valueSerializer) {
        return new IndexedCacheParameters<K, V>(cacheName, keySerializer, valueSerializer, null, false, 0);
    }

    public static <K, V> IndexedCacheParameters<K, V> of(String cacheName, Class<K> keyType, Serializer<V> valueSerializer) {
        return new IndexedCacheParameters<K, V>(cacheName, SERIALIZER_FACTORY.getSerializerFor(keyType), valueSerializer, null, false, 0);
    }

    public static <K, V> IndexedCacheParameters<K, V> of(String cacheName, Class<K> keyType, Class<V> valueType) {
        return new IndexedCacheParameters<K, V>(cacheName, SERIALIZER_FACTORY.getSerializerFor(keyType), SERIALIZER_FACTORY.getSerializerFor(valueType), null, false, 0);
    }

    private IndexedCacheParameters(String cacheName, Serializer<K> keySerializer, Serializer<V> valueSerializer, @Nullable CacheDecorator cacheDecorator, boolean legacyFormat, int unusedEntryExpiryDays) {
        this.cacheName = cacheName;
        this.keySerializer = keySerializer;
        this.valueSerializer = valueSerializer;
        this.cacheDecorator = cacheDecorator;
        this.legacyFormat = legacyFormat;
        this.unusedEntryExpiryDays = unusedEntryExpiryDays;
    }

    public String getCacheName() {
        return cacheName;
    }

    public Serializer<K> getKeySerializer() {
        return keySerializer;
    }

    public Serializer<V> getValueSerializer() {
        return valueSerializer;
    }

    @Nullable
    public CacheDecorator getCacheDecorator() {
        return cacheDecorator;
    }

    public IndexedCacheParameters<K, V> withCacheDecorator(CacheDecorator cacheDecorator) {
        return new IndexedCacheParameters<K, V>(cacheName, keySerializer, valueSerializer, cacheDecorator, legacyFormat, unusedEntryExpiryDays);
    }

    /**
     * Whether the cache uses the on-disk format of Gradle versions before 10.0.
     */
    public boolean isLegacyFormat() {
        return legacyFormat;
    }

    /**
     * Requests the on-disk format of Gradle versions before 10.0, for a file shared with those versions.
     *
     * <p>Access to a cache in this format is best effort: once it fails, the cache ignores writes and answers misses.</p>
     */
    public IndexedCacheParameters<K, V> withLegacyFormat() {
        return new IndexedCacheParameters<K, V>(cacheName, keySerializer, valueSerializer, cacheDecorator, true, unusedEntryExpiryDays);
    }

    /**
     * The number of days of use after which an entry that was not read or written is removed, or 0 if entries are kept.
     */
    public int getUnusedEntryExpiryDays() {
        return unusedEntryExpiryDays;
    }

    /**
     * Removes entries that were not read or written for about {@code days} days on which the cache was used.
     *
     * <p>The legacy format ignores this and keeps all entries.</p>
     */
    public IndexedCacheParameters<K, V> withUnusedEntryExpiry(int days) {
        if (days < 1) {
            throw new IllegalArgumentException("Expiry must be at least one day: " + days);
        }
        return new IndexedCacheParameters<K, V>(cacheName, keySerializer, valueSerializer, cacheDecorator, legacyFormat, days);
    }
}
