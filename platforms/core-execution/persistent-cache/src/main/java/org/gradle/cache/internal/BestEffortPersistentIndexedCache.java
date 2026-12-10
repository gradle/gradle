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

import org.gradle.cache.internal.indexed.PersistentIndexedCache;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.function.Supplier;

/**
 * Wraps a cache whose failures must not fail the build: after the first failure it ignores writes and answers misses.
 *
 * <p>Used for files kept only for older Gradle versions. Writes reach the engine through the asynchronous cache worker,
 * which rethrows failures later, so failures are caught here rather than at the call site.</p>
 */
class BestEffortPersistentIndexedCache<K, V> implements PersistentIndexedCache<K, V> {
    private static final Logger LOGGER = LoggerFactory.getLogger(BestEffortPersistentIndexedCache.class);

    private final File cacheFile;
    private final Supplier<PersistentIndexedCache<K, V>> factory;
    private @Nullable PersistentIndexedCache<K, V> delegate;
    private boolean failed;

    BestEffortPersistentIndexedCache(File cacheFile, Supplier<PersistentIndexedCache<K, V>> factory) {
        this.cacheFile = cacheFile;
        this.factory = factory;
    }

    @Nullable
    @Override
    public synchronized V get(K key) {
        PersistentIndexedCache<K, V> cache = delegate();
        if (cache == null) {
            return null;
        }
        try {
            return cache.get(key);
        } catch (RuntimeException e) {
            fail(e);
            return null;
        }
    }

    @Override
    public synchronized void put(K key, V value) {
        PersistentIndexedCache<K, V> cache = delegate();
        if (cache == null) {
            return;
        }
        try {
            cache.put(key, value);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public synchronized void remove(K key) {
        PersistentIndexedCache<K, V> cache = delegate();
        if (cache == null) {
            return;
        }
        try {
            cache.remove(key);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public synchronized void close() {
        PersistentIndexedCache<K, V> cache = delegate;
        delegate = null;
        if (cache == null) {
            return;
        }
        try {
            cache.close();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public synchronized void compact() {
        PersistentIndexedCache<K, V> cache = delegate();
        if (cache == null) {
            return;
        }
        try {
            cache.compact();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Nullable
    private PersistentIndexedCache<K, V> delegate() {
        if (failed) {
            return null;
        }
        if (delegate == null) {
            try {
                delegate = factory.get();
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return delegate;
    }

    private void fail(RuntimeException e) {
        if (!failed) {
            failed = true;
            LOGGER.debug("Ignoring {} from now on: it could not be used.", cacheFile, e);
        }
    }
}
