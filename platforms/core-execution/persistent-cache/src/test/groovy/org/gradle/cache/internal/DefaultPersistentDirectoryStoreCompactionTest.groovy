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

package org.gradle.cache.internal

import org.gradle.cache.CacheCleanupStrategy
import org.gradle.cache.CleanableStore
import org.gradle.cache.CleanupFrequency
import org.gradle.cache.FileLockManager
import org.gradle.cache.IndexedCache
import org.gradle.cache.internal.locklistener.NoOpFileLockContentionHandler
import org.gradle.internal.concurrent.DefaultExecutorFactory
import org.gradle.internal.nativeintegration.ProcessEnvironment
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.testfixtures.internal.NativeServicesTestFixture
import org.junit.Rule
import spock.lang.Specification

import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.function.Supplier

import static org.gradle.cache.FileLockManager.LockMode.Exclusive
import static org.gradle.cache.FileLockManager.LockMode.OnDemand
import static org.gradle.cache.internal.filelock.DefaultLockOptions.mode

class DefaultPersistentDirectoryStoreCompactionTest extends Specification {
    private static final int KEYS = 1000
    private static final int LIVE_KEYS = 300

    @Rule
    final TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())
    final cacheDir = tmpDir.file("dir")
    final lockManager = new DefaultFileLockManager(new DefaultProcessMetaDataProvider(NativeServicesTestFixture.getInstance().get(ProcessEnvironment)), new NoOpFileLockContentionHandler())
    final executorFactory = new DefaultExecutorFactory()

    def cleanup() {
        executorFactory.stop()
    }

    def "cleanup compacts the indexed cache file when cleanup is always due, with lock mode #lockMode"() {
        given:
        def store = openStore(lockMode, CleanupFrequency.ALWAYS)
        def cache = createCache(store)
        writeAndRemoveKeys(store, cache)
        def sizeBeforeCleanup = cacheFile.length()
        // A cache without gc.properties is new and has nothing to clean up
        ageGcFile(0)

        when:
        store.cleanup()
        store.close()

        then:
        sizeBeforeCleanup > 2 * 1024 * 1024
        cacheFile.length() < sizeBeforeCleanup / 2
        hasLiveKeysOnly(readAll(lockMode))

        where:
        lockMode << [Exclusive, OnDemand]
    }

    def "close compacts the indexed cache file when the daily cleanup is due, with lock mode #lockMode"() {
        given:
        def store = openStore(lockMode, CleanupFrequency.DAILY)
        def cache = createCache(store)
        writeAndRemoveKeys(store, cache)
        def sizeBeforeClose = cacheFile.length()
        ageGcFile(25)

        when:
        store.close()

        then:
        cacheFile.length() < sizeBeforeClose / 2
        isGcFileFresh()
        hasLiveKeysOnly(readAll(lockMode))

        where:
        lockMode << [Exclusive, OnDemand]
    }

    def "close does not touch the indexed cache file when the daily cleanup is not due, with lock mode #lockMode"() {
        given:
        writeAndRemoveKeysAndClose(lockMode)
        ageGcFile(23)
        def store = openStore(lockMode, CleanupFrequency.DAILY)
        def cache = createCache(store)
        store.useCache({ cache.getIfPresent("key-0") } as Supplier<String>)
        byte[] bytesBefore = cacheFile.bytes
        cacheFile.setLastModified(cacheFile.lastModified() - 10_000)
        long modifiedBefore = cacheFile.lastModified()
        long gcModifiedBefore = gcFile.lastModified()

        when:
        store.close()

        then:
        Arrays.equals(cacheFile.bytes, bytesBefore)
        cacheFile.lastModified() == modifiedBefore
        gcFile.lastModified() == gcModifiedBefore

        where:
        lockMode << [Exclusive, OnDemand]
    }

    def "close and cleanup never compact when cleanup is disabled"() {
        given:
        def store = openStore(OnDemand, CleanupFrequency.NEVER)
        def cache = createCache(store)
        writeAndRemoveKeys(store, cache)
        ageGcFile(25 * 24)

        when:
        store.cleanup()
        store.close()
        store = openStore(OnDemand, CleanupFrequency.NEVER)
        createCache(store)
        def sizeBefore = cacheFile.length()
        store.close()

        then:
        cacheFile.length() == sizeBefore
        sizeBefore > 2 * 1024 * 1024
    }

    def "cache without a cleanup strategy is never compacted"() {
        given:
        def store = new DefaultPersistentDirectoryStore(cacheDir, "<display>", mode(OnDemand), CacheCleanupStrategy.NO_CLEANUP, lockManager, executorFactory).open()
        def cache = createCache(store)
        writeAndRemoveKeys(store, cache)
        def sizeBefore = cacheFile.length()

        when:
        store.cleanup()
        store.close()

        then:
        // Close only trims the growth padding
        sizeBefore - cacheFile.length() < 64 * 1024
        !gcFile.exists()
    }

    def "first close of a new cache starts the cleanup interval without compacting"() {
        given:
        def store = openStore(OnDemand, CleanupFrequency.DAILY)
        def cache = createCache(store)
        writeAndRemoveKeys(store, cache)
        def sizeBefore = cacheFile.length()

        expect:
        !gcFile.exists()

        when:
        store.close()

        then:
        gcFile.exists()
        sizeBefore - cacheFile.length() < 64 * 1024
    }

    def "cleanup does not create a missing indexed cache file"() {
        given:
        def store = openStore(Exclusive, CleanupFrequency.ALWAYS)
        createCache(store)

        when:
        store.cleanup()
        store.close()

        then:
        !cacheFile.exists()
    }

    private File getCacheFile() {
        new File(cacheDir, "cache.bin")
    }

    private File getGcFile() {
        new File(cacheDir, "gc.properties")
    }

    private void ageGcFile(int hours) {
        if (!gcFile.exists()) {
            gcFile.createNewFile()
        }
        gcFile.setLastModified(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(hours))
    }

    private boolean isGcFileFresh() {
        System.currentTimeMillis() - gcFile.lastModified() < TimeUnit.HOURS.toMillis(1)
    }

    private void writeAndRemoveKeysAndClose(FileLockManager.LockMode lockMode) {
        def store = openStore(lockMode, CleanupFrequency.NEVER)
        writeAndRemoveKeys(store, createCache(store))
        store.close()
    }

    private static void writeAndRemoveKeys(DefaultPersistentDirectoryStore store, IndexedCache<String, String> cache) {
        store.useCache({
            KEYS.times { cache.put("key-$it".toString(), valueFor(it)) }
            (LIVE_KEYS..<KEYS).each { cache.remove("key-$it".toString()) }
        } as Runnable)
    }

    private List<String> readAll(FileLockManager.LockMode lockMode) {
        def store = openStore(lockMode, CleanupFrequency.NEVER)
        def cache = createCache(store)
        try {
            return store.useCache({ (0..<KEYS).collect { cache.getIfPresent("key-$it".toString()) } } as Supplier<List<String>>)
        } finally {
            store.close()
        }
    }

    private static boolean hasLiveKeysOnly(List<String> values) {
        (0..<LIVE_KEYS).every { values[it] == valueFor(it) } && (LIVE_KEYS..<KEYS).every { values[it] == null }
    }

    private DefaultPersistentDirectoryStore openStore(FileLockManager.LockMode lockMode, CleanupFrequency frequency) {
        new DefaultPersistentDirectoryStore(cacheDir, "<display>", mode(lockMode), cleanupStrategy(frequency), lockManager, executorFactory).open()
    }

    private static CacheCleanupStrategy cleanupStrategy(CleanupFrequency frequency) {
        new CacheCleanupStrategy() {
            @Override
            void clean(CleanableStore store, Instant lastCleanupTime) {
            }

            @Override
            CleanupFrequency getCleanupFrequency() {
                frequency
            }
        }
    }

    private static IndexedCache<String, String> createCache(DefaultPersistentDirectoryStore store) {
        store.createIndexedCache("cache", String, BaseSerializerFactory.STRING_SERIALIZER)
    }

    private static String valueFor(int key) {
        "value-$key-" + ("x" * 2048)
    }
}
