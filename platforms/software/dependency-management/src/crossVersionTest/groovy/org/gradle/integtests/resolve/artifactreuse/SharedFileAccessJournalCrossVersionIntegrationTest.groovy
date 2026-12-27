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
import org.gradle.cache.internal.btree.BTreePersistentIndexedCache
import org.gradle.integtests.fixtures.TargetVersions
import org.gradle.integtests.fixtures.executer.ExecutionResult
import org.gradle.integtests.fixtures.executer.GradleDistribution
import org.gradle.test.fixtures.file.LeaksFileHandles
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.fixtures.server.http.MavenHttpModule

import static java.util.concurrent.TimeUnit.DAYS
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.CACHE_KEY
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FILE_ACCESS_CACHE_NAME
import static org.gradle.internal.serialize.BaseSerializerFactory.FILE_SERIALIZER
import static org.gradle.internal.serialize.BaseSerializerFactory.LONG_SERIALIZER

/**
 * All versions since 4.10 share the file access journal, which decides what the cleanup of the dependency cache deletes.
 */
@TargetVersions("4.10+")
@LeaksFileHandles
class SharedFileAccessJournalCrossVersionIntegrationTest extends AbstractCacheReuseCrossVersionIntegrationTest {
    private static final int RETENTION_IN_DAYS = 30
    private static final List<String> PROBLEM_MARKERS = ["corrupt", "Discarding", "couldn't be rebuilt", "Invalidating"]

    def setup() {
        buildFile << """
            repositories {
                maven { url = '${mavenHttpRepo.uri}' }
            }
            configurations { compile }
            task retrieve(type: Sync) {
                into 'libs'
                from configurations.compile
            }

            def journalType = ['org.gradle.internal.file.FileAccessTimeJournal', 'org.gradle.internal.resource.local.FileAccessTimeJournal'].findResult {
                try {
                    Class.forName(it)
                } catch (ClassNotFoundException e) {
                    null
                }
            }
            def accessJournal = services.get(journalType)
            def probesOf = { String name ->
                def probes = []
                if (project.hasProperty(name)) {
                    project.property(name).split(',').each { String ranges ->
                        def range = ranges.split(':')
                        (range[1].toInteger()..<range[2].toInteger()).each { probes << new File(rootDir, 'journal-probe/' + range[0] + '-' + it) }
                    }
                }
                probes
            }
            def toRemove = probesOf('remove')
            def toPut = probesOf('put')
            def toRead = probesOf('read')
            def readFile = hasProperty('readFile') ? new File(property('readFile')) : null
            task journal {
                doLast {
                    toRemove.each { accessJournal.deleteLastAccessTime(it) }
                    toPut.each { accessJournal.setLastAccessTime(it, it.name.hashCode() & 0xffffffffL) }
                    toRead.each { println 'probe ' + it.name + ' ' + accessJournal.getLastAccessTime(it) }
                    if (readFile != null) {
                        println 'file ' + accessJournal.getLastAccessTime(readFile)
                    }
                }
            }
        """
    }

    def "cleanup of #cleanerName version keeps an artifact that only #userName version used recently"() {
        given:
        def user = distribution(userName)
        def cleaner = distribution(cleanerName)
        def kept = addDependency('kept')
        def unused = addDependency('unused')
        resolve(cleaner)
        def keptDir = artifactDirOf(kept)
        def unusedDir = artifactDirOf(unused)

        when:
        removeDependency('unused')
        writeJournal(keptDir, daysAgo(RETENTION_IN_DAYS + 1))
        resolve(user)

        then:
        lastAccessTime(cleaner, keptDir) > daysAgo(1)

        when:
        writeJournal(unusedDir, daysAgo(RETENTION_IN_DAYS + 1))
        age(keptDir)
        age(unusedDir)
        forceCleanup()
        run(cleaner, 'help')

        then:
        keptDir.assertIsDir()
        unusedDir.assertDoesNotExist()

        when:
        def added = addDependency('added')
        resolve(user)

        then:
        lastAccessTime(cleaner, artifactDirOf(added)) > daysAgo(1)
        lastAccessTime(cleaner, keptDir) > daysAgo(1)
        file('libs').assertHasDescendants('kept-1.0.jar', 'added-1.0.jar')

        where:
        userName   | cleanerName
        'current'  | 'previous'
        'previous' | 'current'
    }

    def "previous and current version read and change the journal the other one wrote"() {
        // 600 entries split the root index node, the removes fill the free list and the inserts that follow reuse it
        when:
        run(previous, 'journal', '-Pput=p:0:600')
        run(current, 'journal', '-Premove=p:0:300', '-Pput=c:0:300')
        run(previous, 'journal', '-Premove=c:0:150', '-Pput=q:0:150')
        run(current, 'journal', '-Premove=p:300:450', '-Pput=d:0:150')

        then:
        [previous, current].each { GradleDistribution distribution ->
            def probes = readProbes(distribution, 'p:0:600,c:0:300,q:0:150,d:0:150')
            assert probes.size() == 1200
            def present = names('p', 450..<600) + names('c', 150..<300) + names('q', 0..<150) + names('d', 0..<150)
            probes.each { name, value ->
                if (present.contains(name)) {
                    assert value == (name.hashCode() & 0xffffffffL): "${distribution.version}: $name"
                } else {
                    assert value > daysAgo(1): "${distribution.version}: $name is not removed"
                }
            }
        }
    }

    private Map<String, Long> readProbes(GradleDistribution distribution, String ranges) {
        run(distribution, 'journal', "-Pread=$ranges").output.readLines().findAll { it.startsWith('probe ') }.collectEntries {
            def parts = it.split(' ')
            [(parts[1]): parts[2].toLong()]
        }
    }

    private static Set<String> names(String prefix, IntRange indexes) {
        indexes.collect { prefix + '-' + it } as Set<String>
    }

    private GradleDistribution distribution(String name) {
        name == 'current' ? current : previous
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

    private void resolve(GradleDistribution distribution) {
        run(distribution, 'retrieve')
    }

    private ExecutionResult run(GradleDistribution distribution, String task, String... arguments) {
        ExecutionResult result = version(distribution).withTasks(task).withArguments(arguments).run()
        def output = result.output + result.error
        PROBLEM_MARKERS.each { marker ->
            assert !output.contains(marker): "Output of ${distribution.version} contains '${marker}':\n${output}"
        }
        result
    }

    private long lastAccessTime(GradleDistribution distribution, File file) {
        def line = run(distribution, 'journal', "-PreadFile=${file.absolutePath}").output.readLines().find { it.startsWith('file ') }
        line.substring('file '.length()).toLong()
    }

    private TestFile getCachesDir() {
        file('user-home', 'caches')
    }

    private TestFile artifactDirOf(MavenHttpModule module) {
        def jars = cachesDir.file(CacheLayout.MODULES.key, CacheLayout.FILE_STORE.key, module.groupId, module.artifactId, module.version)
            .listFiles().collect { it.listFiles() as List }.flatten().findAll { File f -> f.name.endsWith('.jar') }
        assert jars.size() == 1
        new TestFile(jars[0].parentFile)
    }

    private static void age(TestFile artifactDir) {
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

    private void writeJournal(File key, long millis) {
        def journal = new BTreePersistentIndexedCache<File, Long>(cachesDir.file(CACHE_KEY, FILE_ACCESS_CACHE_NAME + '.bin'), FILE_SERIALIZER, LONG_SERIALIZER)
        try {
            journal.put(key, millis)
        } finally {
            journal.close()
        }
    }

    private static long daysAgo(long days) {
        System.currentTimeMillis() - DAYS.toMillis(days)
    }
}
