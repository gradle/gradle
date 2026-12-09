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

package org.gradle.integtests.resolve.artifactreuse

import org.gradle.api.internal.artifacts.ivyservice.CacheLayout
import org.gradle.cache.internal.indexed.PersistentIndexedCache
import org.gradle.cache.internal.btree.BTreePersistentIndexedCache
import org.gradle.cache.internal.loghash.LogHashPersistentIndexedCache
import org.gradle.integtests.fixtures.IgnoreVersions
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.fixtures.server.http.MavenHttpModule

import static java.util.concurrent.TimeUnit.DAYS
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.CACHE_KEY
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FILE_ACCESS_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FIRST_VERSION_WITH_V2_JOURNAL
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.LEGACY_FILE_ACCESS_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME
import static org.gradle.internal.serialize.BaseSerializerFactory.FILE_SERIALIZER
import static org.gradle.internal.serialize.BaseSerializerFactory.LONG_SERIALIZER

/**
 * Gradle 10.0 and later keep their file access journal in a new file. While an older version uses the same Gradle user home,
 * they keep the older version's journal up to date too, so that neither version's cleanup deletes what the other one uses.
 */
@IgnoreVersions({ it.version.baseVersion >= FIRST_VERSION_WITH_V2_JOURNAL })
class FileAccessJournalCleanupCrossVersionIntegrationTest extends AbstractCacheReuseCrossVersionIntegrationTest {
    private static final int RETENTION_IN_DAYS = 30

    def userHome = file('user-home')

    def "cleanup of the previous version keeps an artifact that only the current version used recently"() {
        given:
        def module = publishAndResolveInBuild('a')
        def unused = addDependency('unused')

        when:
        resolveWith(previous)
        def artifactDir = artifactDirOf(module)
        def unusedDir = artifactDirOf(unused)

        and:
        removeDependency('unused')
        writeLegacy(artifactDir, daysAgo(RETENTION_IN_DAYS + 1))
        resolveWith(current)

        then:
        readLegacy(artifactDir) > daysAgo(1)

        when:
        writeLegacy(unusedDir, daysAgo(RETENTION_IN_DAYS + 1))
        age(artifactDir)
        age(unusedDir)
        forceCleanup()
        runWith(previous, 'help')

        then:
        artifactDir.assertIsDir()
        // Shows that the cleanup ran
        unusedDir.assertDoesNotExist()
    }

    def "cleanup of the current version keeps an artifact that only the previous version used recently"() {
        given:
        def module = publishAndResolveInBuild('a')
        def unused = addDependency('unused')

        when:
        resolveWith(current)
        def unusedDir = artifactDirOf(unused)
        removeDependency('unused')
        resolveWith(previous)
        def artifactDir = artifactDirOf(module)

        and:
        writeV2(artifactDir, daysAgo(RETENTION_IN_DAYS + 1))
        writeV2(unusedDir, daysAgo(RETENTION_IN_DAYS + 1))
        age(artifactDir)
        age(unusedDir)
        forceCleanup()
        runWith(current, 'help')

        then:
        artifactDir.assertIsDir()
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertIsFile()
        // Shows that the cleanup ran
        unusedDir.assertDoesNotExist()
    }

    def "current version deletes the legacy journal once the previous version is no longer in use and keeps recently used artifacts"() {
        given:
        def moduleA = publishAndResolveInBuild('a')
        def moduleB = mavenHttpRepo.module('org.name', 'b', '1.0').publish()
        moduleB.allowAll()

        when:
        resolveWith(previous)
        def artifactDirA = artifactDirOf(moduleA)
        replaceDependency('a', 'b')
        resolveWith(current)
        def artifactDirB = artifactDirOf(moduleB)

        then:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertIsFile()
        readLegacy(artifactDirB) > daysAgo(1)

        when:
        userHome.file("caches/${previous.version.version}").deleteDir()
        age(artifactDirA)
        age(artifactDirB)
        forceCleanup()
        runWith(current, 'help')

        then:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertDoesNotExist()
        journalFile(LEGACY_FILE_ACCESS_PROPERTIES_FILE_NAME).assertDoesNotExist()
        journalFile(FILE_ACCESS_FILE_NAME).assertIsFile()
        artifactDirA.assertIsDir()
        artifactDirB.assertIsDir()
    }

    private MavenHttpModule publishAndResolveInBuild(String name) {
        def module = mavenHttpRepo.module('org.name', name, '1.0').publish()
        module.allowAll()
        buildFile << """
            repositories {
                maven { url = '${mavenHttpRepo.uri}' }
            }
            configurations { compile }
            dependencies {
                compile 'org.name:${name}:1.0'
            }
            task retrieve(type: Sync) {
                into 'libs'
                from configurations.compile
            }
        """
        module
    }

    private MavenHttpModule addDependency(String name) {
        def module = mavenHttpRepo.module('org.name', name, '1.0').publish()
        module.allowAll()
        buildFile << """
            dependencies {
                compile 'org.name:${name}:1.0'
            }
        """
        module
    }

    private void removeDependency(String name) {
        buildFile.text = buildFile.text.replace("compile 'org.name:${name}:1.0'", "")
    }

    private void replaceDependency(String from, String to) {
        buildFile.text = buildFile.text.replace("org.name:${from}:1.0", "org.name:${to}:1.0")
    }

    private void resolveWith(def distribution) {
        runWith(distribution, 'retrieve')
    }

    private void runWith(def distribution, String task) {
        version(distribution).withGradleUserHomeDir(userHome).withTasks(task).run()
    }

    private TestFile getCachesDir() {
        userHome.file('caches')
    }

    private TestFile journalFile(String name) {
        cachesDir.file(CACHE_KEY, name)
    }

    /**
     * The directory of the artifact in the shared file store; the journal records accesses to it.
     */
    private TestFile artifactDirOf(MavenHttpModule module) {
        def files = cachesDir.file(CacheLayout.MODULES.key, CacheLayout.FILE_STORE.key, module.groupId, module.artifactId, module.version)
            .listFiles().collect { it.listFiles() as List }.flatten().findAll { it.name.endsWith('.jar') }
        assert files.size() == 1
        new TestFile(files[0].parentFile)
    }

    private void age(TestFile artifactDir) {
        long old = daysAgo(RETENTION_IN_DAYS + 1)
        artifactDir.listFiles().each { it.lastModified = old }
        artifactDir.lastModified = old
    }

    private void forceCleanup() {
        cachesDir.file(CacheLayout.MODULES.key, 'gc.properties').with {
            createFile()
            lastModified = daysAgo(RETENTION_IN_DAYS + 1)
        }
    }

    private static long daysAgo(long days) {
        System.currentTimeMillis() - DAYS.toMillis(days)
    }

    private void writeLegacy(File key, long millis) {
        withEngine(new BTreePersistentIndexedCache<File, Long>(journalFile(LEGACY_FILE_ACCESS_FILE_NAME), FILE_SERIALIZER, LONG_SERIALIZER)) { it.put(key, millis) }
    }

    private Long readLegacy(File key) {
        withEngine(new BTreePersistentIndexedCache<File, Long>(journalFile(LEGACY_FILE_ACCESS_FILE_NAME), FILE_SERIALIZER, LONG_SERIALIZER)) { it.get(key) }
    }

    private void writeV2(File key, long millis) {
        withEngine(new LogHashPersistentIndexedCache<File, Long>(journalFile(FILE_ACCESS_FILE_NAME), FILE_SERIALIZER, LONG_SERIALIZER)) { it.put(key, millis) }
    }

    private static <T> T withEngine(PersistentIndexedCache<File, Long> cache, Closure<T> action) {
        try {
            return action.call(cache)
        } finally {
            cache.close()
        }
    }
}
