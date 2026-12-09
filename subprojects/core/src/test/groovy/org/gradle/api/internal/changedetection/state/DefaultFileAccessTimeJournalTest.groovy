/*
 * Copyright 2018 the original author or authors.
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

package org.gradle.api.internal.changedetection.state

import org.gradle.cache.internal.DefaultCacheFactory
import org.gradle.cache.internal.DefaultInMemoryCacheDecoratorFactory
import org.gradle.cache.internal.DefaultUnscopedCacheBuilderFactory
import org.gradle.cache.internal.indexed.PersistentIndexedCache
import org.gradle.cache.internal.TestCrossBuildInMemoryCacheFactory
import org.gradle.cache.internal.btree.BTreePersistentIndexedCache
import org.gradle.cache.internal.loghash.LogHashPersistentIndexedCache
import org.gradle.cache.internal.scopes.DefaultGlobalScopedCacheBuilderFactory
import org.gradle.internal.concurrent.DefaultExecutorFactory
import org.gradle.internal.versionedcache.UsedGradleVersions
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.util.GradleVersion
import org.gradle.util.UsesNativeServices
import org.junit.Rule
import spock.lang.Specification
import spock.util.environment.RestoreSystemProperties

import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.CACHE_KEY
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FILE_ACCESS_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FILE_ACCESS_PROPERTIES_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.INCEPTION_TIMESTAMP_KEY
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.LEGACY_FILE_ACCESS_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME
import static org.gradle.cache.internal.DefaultFileLockManagerTestHelper.createDefaultFileLockManager
import static org.gradle.internal.serialize.BaseSerializerFactory.FILE_SERIALIZER
import static org.gradle.internal.serialize.BaseSerializerFactory.LONG_SERIALIZER
import static org.gradle.util.internal.GUtil.loadProperties

@UsesNativeServices
class DefaultFileAccessTimeJournalTest extends Specification {
    private static final SortedSet<GradleVersion> ONLY_CURRENT = new TreeSet<>([GradleVersion.current()])
    private static final SortedSet<GradleVersion> WITH_OLDER = new TreeSet<>([GradleVersion.version("9.9.3"), GradleVersion.current()])

    @Rule TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def cachesDir = tmpDir.createDir("caches")
    def journalDir = cachesDir.file(CACHE_KEY)
    def executorFactory = new DefaultExecutorFactory()
    def cacheFactory = new DefaultCacheFactory(createDefaultFileLockManager(), executorFactory)
    def globalScopedCache = new DefaultGlobalScopedCacheBuilderFactory(cachesDir, new DefaultUnscopedCacheBuilderFactory(cacheFactory))
    DefaultFileAccessTimeJournal journal

    def file = tmpDir.createFile("a/1.txt").makeOlder()
    def other = tmpDir.createFile("a/2.txt").makeOlder()

    def cleanup() {
        journal?.stop()
        cacheFactory.close()
        executorFactory.stop()
    }

    def "reads previously written value"() {
        given:
        journal = newJournal(usedVersions)

        when:
        journal.setLastAccessTime(file, 23)

        then:
        journal.getLastAccessTime(file) == 23

        where:
        usedVersions << [ONLY_CURRENT, WITH_OLDER]
    }

    def "overwrites existing value"() {
        given:
        journal = newJournal(usedVersions)

        when:
        journal.setLastAccessTime(file, 23)
        journal.setLastAccessTime(file, 42)

        then:
        journal.getLastAccessTime(file) == 42

        where:
        usedVersions << [ONLY_CURRENT, WITH_OLDER]
    }

    def "deletes last access time when asked to do so"() {
        given:
        journal = newJournal(usedVersions)
        def inceptionTimestamp = loadInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME)

        when:
        journal.setLastAccessTime(file, 42)
        journal.deleteLastAccessTime(file)

        then:
        journal.getLastAccessTime(file) == inceptionTimestamp

        where:
        usedVersions << [ONLY_CURRENT, WITH_OLDER]
    }

    def "loads and uses previously stored inception time unless file has a later modification time"() {
        given:
        def inceptionTimestamp = System.currentTimeMillis() - 30_000
        file.lastModified = inceptionTimestamp - 30_000
        writeInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME, inceptionTimestamp)

        when:
        journal = newJournal(ONLY_CURRENT)

        then:
        journal.getLastAccessTime(file) == inceptionTimestamp

        when:
        file.lastModified = System.currentTimeMillis()

        then:
        journal.getLastAccessTime(file) == file.lastModified()
    }

    def "does not create the legacy journal in a fresh Gradle user home"() {
        given:
        journal = newJournal(ONLY_CURRENT)

        when:
        journal.setLastAccessTime(file, 23)
        stopJournal()

        then:
        journalFile(FILE_ACCESS_FILE_NAME).assertIsFile()
        journalFile(FILE_ACCESS_PROPERTIES_FILE_NAME).assertIsFile()
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        journalFile(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME).assertDoesNotExist()
        readV2(file) == 23
    }

    def "keeps the legacy journal in step while an older Gradle version is in use"() {
        given:
        def legacyInception = System.currentTimeMillis() - 100_000
        writeInceptionTimestamp(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME, legacyInception)
        writeLegacy(file, 1000)
        writeLegacy(other, 9000)

        when:
        journal = newJournal(WITH_OLDER)

        then:
        loadInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME) == legacyInception
        journal.getLastAccessTime(file) == 1000
        journal.getLastAccessTime(other) == 9000

        when:
        journal.setLastAccessTime(other, 5000)

        then:
        journal.getLastAccessTime(other) == 5000

        when:
        def third = tmpDir.createFile("a/3.txt")
        journal.setLastAccessTime(third, 7000)
        journal.deleteLastAccessTime(file)
        stopJournal()

        then:
        readLegacy(third) == 7000
        readV2(third) == 7000
        readLegacy(other) == 5000
        readV2(other) == 5000
        readLegacy(file) == null
        readV2(file) == null
        loadInceptionTimestamp(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME) == legacyInception
    }

    def "reads the later access time of both journals"() {
        given:
        writeInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME, 1)
        writeV2(file, 2000)
        writeLegacy(file, 9000)
        writeV2(other, 9000)
        writeLegacy(other, 2000)

        when:
        journal = newJournal(WITH_OLDER)

        then:
        journal.getLastAccessTime(file) == 9000
        journal.getLastAccessTime(other) == 9000
    }

    def "deletes the legacy journal and restarts the inception timestamp when no older Gradle version is in use"() {
        given:
        writeInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME, 1)
        writeInceptionTimestamp(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME, 1)
        writeLegacy(file, 9000)
        def beforeOpen = System.currentTimeMillis()

        when:
        journal = newJournal(ONLY_CURRENT)

        then:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        journalFile(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME).assertDoesNotExist()
        loadInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME) >= beforeOpen
        journal.getLastAccessTime(file) >= beforeOpen

        when:
        journal.setLastAccessTime(other, 23)
        stopJournal()

        then:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        readV2(other) == 23
    }

    def "keeps the inception timestamp when no older Gradle version is in use and there is no legacy journal"() {
        given:
        writeInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME, 1)

        when:
        journal = newJournal(ONLY_CURRENT)

        then:
        loadInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME) == 1
    }

    def "starts writing the legacy journal again when an older Gradle version is used later"() {
        given:
        journal = newJournal(ONLY_CURRENT)
        journal.setLastAccessTime(file, 23)
        stopJournal()

        when:
        journal = newJournal(WITH_OLDER)
        journal.setLastAccessTime(other, 42)
        stopJournal()

        then:
        readLegacy(other) == 42
        readLegacy(file) == null
        readV2(file) == 23
        readV2(other) == 42
    }

    def "failures of the legacy journal do not surface"() {
        given:
        // A directory where the legacy journal file should be makes every access to it fail.
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).file("blocker").createFile()

        when:
        journal = newJournal(WITH_OLDER)
        journal.setLastAccessTime(file, 23)
        def read = journal.getLastAccessTime(file)
        journal.deleteLastAccessTime(other)
        journal.setLastAccessTime(other, 42)
        stopJournal()

        then:
        noExceptionThrown()
        read == 23
        readV2(file) == 23
        readV2(other) == 42
    }

    @RestoreSystemProperties
    def "uses a single legacy-format journal when the rollback switch selects the BTree format"() {
        given:
        System.setProperty("org.gradle.internal.indexed-cache.engine", "btree")
        writeInceptionTimestamp(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME, 1)
        writeLegacy(file, 9000)

        when:
        journal = newJournal(usedVersions)

        then:
        journal.getLastAccessTime(file) == 9000
        journal.getLastAccessTime(other) == Math.max(1, other.lastModified())

        when:
        journal.setLastAccessTime(other, 42)
        stopJournal()

        then:
        readLegacy(other) == 42
        loadInceptionTimestamp(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME) == 1
        journalFile(FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        journalFile(FILE_ACCESS_PROPERTIES_FILE_NAME).assertDoesNotExist()

        where:
        usedVersions << [ONLY_CURRENT, WITH_OLDER]
    }

    @RestoreSystemProperties
    def "does not trust v2 entries from before a rollback after the rollback switch is turned off again"() {
        given:
        journal = newJournal(ONLY_CURRENT)
        journal.setLastAccessTime(file, 1000)
        stopJournal()
        journalFile(FILE_ACCESS_FILE_NAME).assertIsFile()

        when:
        System.setProperty("org.gradle.internal.indexed-cache.engine", "btree")
        journal = newJournal(ONLY_CURRENT)
        journal.setLastAccessTime(file, System.currentTimeMillis())
        stopJournal()

        then:
        journalFile(FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        journalFile(FILE_ACCESS_PROPERTIES_FILE_NAME).assertDoesNotExist()

        when:
        System.clearProperty("org.gradle.internal.indexed-cache.engine")
        def beforeOpen = System.currentTimeMillis()
        journal = newJournal(ONLY_CURRENT)

        then:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        loadInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME) >= beforeOpen
        journal.getLastAccessTime(file) >= beforeOpen
    }

    def "keeps the inception timestamp while the legacy journal cannot be deleted"() {
        given:
        writeInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME, 1)
        writeInceptionTimestamp(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME, 1)
        // A non-empty directory cannot be deleted with File.delete() on any platform.
        def blocker = journalFile(LEGACY_FILE_ACCESS_FILE_NAME).file("blocker").createFile()

        when:
        journal = newJournal(ONLY_CURRENT)
        stopJournal()
        journal = newJournal(ONLY_CURRENT)
        stopJournal()

        then:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertIsDir()
        loadInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME) == 1

        when:
        blocker.delete()
        def beforeOpen = System.currentTimeMillis()
        journal = newJournal(ONLY_CURRENT)

        then:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        journalFile(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME).assertDoesNotExist()
        loadInceptionTimestamp(FILE_ACCESS_PROPERTIES_FILE_NAME) >= beforeOpen
    }

    private DefaultFileAccessTimeJournal newJournal(SortedSet<GradleVersion> usedVersions) {
        // A fresh in-memory decorator per journal, so nothing is remembered between journal instances.
        def decoratorFactory = new DefaultInMemoryCacheDecoratorFactory(false, new TestCrossBuildInMemoryCacheFactory())
        new DefaultFileAccessTimeJournal(globalScopedCache, decoratorFactory, Stub(UsedGradleVersions) {
            getUsedGradleVersions() >> usedVersions
        })
    }

    private void stopJournal() {
        journal.stop()
        journal = null
    }

    private TestFile journalFile(String name) {
        journalDir.file(name)
    }

    private long loadInceptionTimestamp(String propertiesFileName) {
        Long.parseLong(loadProperties(journalFile(propertiesFileName)).getProperty(INCEPTION_TIMESTAMP_KEY))
    }

    private void writeInceptionTimestamp(String propertiesFileName, long millis) {
        journalDir.createDir()
        journalFile(propertiesFileName).text = "${INCEPTION_TIMESTAMP_KEY} = $millis"
    }

    private void writeV2(File key, long millis) {
        journalDir.createDir()
        withEngine(new LogHashPersistentIndexedCache<File, Long>(journalFile(FILE_ACCESS_FILE_NAME), FILE_SERIALIZER, LONG_SERIALIZER)) { it.put(key, millis) }
    }

    private Long readV2(File key) {
        withEngine(new LogHashPersistentIndexedCache<File, Long>(journalFile(FILE_ACCESS_FILE_NAME), FILE_SERIALIZER, LONG_SERIALIZER)) { it.get(key) }
    }

    private void writeLegacy(File key, long millis) {
        journalDir.createDir()
        withEngine(new BTreePersistentIndexedCache<File, Long>(journalFile(LEGACY_FILE_ACCESS_FILE_NAME), FILE_SERIALIZER, LONG_SERIALIZER)) { it.put(key, millis) }
    }

    private Long readLegacy(File key) {
        withEngine(new BTreePersistentIndexedCache<File, Long>(journalFile(LEGACY_FILE_ACCESS_FILE_NAME), FILE_SERIALIZER, LONG_SERIALIZER)) { it.get(key) }
    }

    private static <T> T withEngine(PersistentIndexedCache<File, Long> cache, Closure<T> action) {
        try {
            return action.call(cache)
        } finally {
            cache.close()
        }
    }
}
