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

import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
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

    def "cleanup compacts the indexed cache file with lock mode #lockMode"() {
        given:
        def store = openStore(lockMode)
        def cache = createCache(store)
        writeAndRemoveKeys(store, cache)
        def sizeBeforeCleanup = cacheFile.length()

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

    def "close does not compact the indexed cache file, a cleanup in a later session does, with lock mode #lockMode"() {
        given:
        def store = openStore(lockMode)
        def cache = createCache(store)
        writeAndRemoveKeys(store, cache)
        def sizeBeforeClose = cacheFile.length()
        def fileKeyBeforeClose = fileKey()

        when:
        store.close()

        then:
        // Close only trims the growth padding
        sizeBeforeClose - cacheFile.length() < 64 * 1024
        fileKey() == fileKeyBeforeClose
        hasLiveKeysOnly(readAll(lockMode))
        sizeBeforeClose - cacheFile.length() < 64 * 1024

        when:
        store = openStore(lockMode)
        cache = createCache(store)
        store.useCache({ cache.getIfPresent("key-0") } as Supplier<String>)
        store.cleanup()
        store.close()

        then:
        cacheFile.length() < sizeBeforeClose / 2
        hasLiveKeysOnly(readAll(lockMode))

        where:
        lockMode << [Exclusive, OnDemand]
    }

    def "cleanup does not create a missing indexed cache file"() {
        given:
        def store = openStore(Exclusive)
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

    private Object fileKey() {
        Files.readAttributes(cacheFile.toPath(), BasicFileAttributes).fileKey()
    }

    private static void writeAndRemoveKeys(DefaultPersistentDirectoryStore store, IndexedCache<String, String> cache) {
        store.useCache({
            KEYS.times { cache.put("key-$it".toString(), valueFor(it)) }
            (LIVE_KEYS..<KEYS).each { cache.remove("key-$it".toString()) }
        } as Runnable)
    }

    private List<String> readAll(FileLockManager.LockMode lockMode) {
        def store = openStore(lockMode)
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

    private DefaultPersistentDirectoryStore openStore(FileLockManager.LockMode lockMode) {
        new DefaultPersistentDirectoryStore(cacheDir, "<display>", mode(lockMode), CacheCleanupStrategy.NO_CLEANUP, lockManager, executorFactory).open()
    }

    private static IndexedCache<String, String> createCache(DefaultPersistentDirectoryStore store) {
        store.createIndexedCache("cache", String, BaseSerializerFactory.STRING_SERIALIZER)
    }

    private static String valueFor(int key) {
        "value-$key-" + ("x" * 2048)
    }
}
