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
package org.gradle.cache.internal.indexed;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * A storage engine for a single indexed cache file, used by {@link org.gradle.cache.internal.DefaultMultiProcessSafeIndexedCache}.
 *
 * <p>An instance is used while the cache's file lock is held and is closed when the lock is released.</p>
 */
@NullMarked
public interface PersistentIndexedCache<K, V> {

    @Nullable
    V get(K key);

    void put(K key, V value);

    void remove(K key);

    void close();

    /**
     * Removes the entries that expired if that is due, then drops unused space from the file if that is worth its cost.
     * Called with the cache's regular cleanup. Failures are not propagated: the cache stays usable as it was.
     */
    default void expireAndCompact() {
    }
}
