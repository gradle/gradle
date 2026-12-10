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

package org.gradle.integtests

import org.gradle.api.internal.artifacts.ivyservice.CacheLayout
import org.gradle.integtests.fixtures.CrossVersionIntegrationSpec
import org.gradle.integtests.fixtures.IgnoreVersions
import org.gradle.integtests.fixtures.executer.ExecutionResult
import org.gradle.integtests.fixtures.executer.GradleDistribution
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.fixtures.maven.MavenFileRepository
import org.gradle.test.fixtures.server.http.HttpServer
import org.gradle.test.fixtures.server.http.MavenHttpRepository
import org.junit.Rule

import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.CACHE_KEY
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FILE_ACCESS_FILE_NAME
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.FIRST_VERSION_WITH_V2_JOURNAL
import static org.gradle.api.internal.changedetection.state.DefaultFileAccessTimeJournal.LEGACY_FILE_ACCESS_FILE_NAME

/**
 * Gradle 10.0 changed the on-disk format of indexed caches. Older and newer versions must be able to take turns on one Gradle user home.
 */
@IgnoreVersions({ it.version.baseVersion >= FIRST_VERSION_WITH_V2_JOURNAL })
class SharedGradleUserHomeCrossVersionIntegrationTest extends CrossVersionIntegrationSpec {
    private static final List<String> PROBLEM_MARKERS = ["damaged", "corrupt", "Invalidating", "Discarding"]

    @Rule
    public final HttpServer server = new HttpServer()
    final MavenHttpRepository mavenHttpRepo = new MavenHttpRepository(server, new MavenFileRepository(file("maven-repo")))

    def setup() {
        requireOwnGradleUserHomeDir()
        server.start()
    }

    def "previous and current version can take turns on the same Gradle user home and project"() {
        given:
        def module = mavenHttpRepo.module('org.name', 'lib', '1.0').publish()
        buildFile << """
            apply plugin: 'java'
            repositories {
                maven { url = '${mavenHttpRepo.uri}' }
            }
            configurations { external }
            dependencies {
                external 'org.name:lib:1.0'
            }
            task retrieve(type: Sync) {
                into 'libs'
                from configurations.external
            }
        """
        file('src/main/java/org/gradle/Person.java') << """
            package org.gradle;
            class Person { }
        """

        when:
        module.allowAll()
        run(previous)
        run(current)

        and:
        server.resetExpectations()
        run(previous, '--offline')
        run(current, '--offline')

        then:
        file('libs').assertHasDescendants('lib-1.0.jar')

        and:
        journalFile(LEGACY_FILE_ACCESS_FILE_NAME).assertIsFile()
        journalFile(FILE_ACCESS_FILE_NAME).assertIsFile()

        and:
        def previousMetadata = metadataDir(previous)
        def currentMetadata = metadataDir(current)
        previousMetadata != currentMetadata
        !indexedCacheFiles(previousMetadata).isEmpty()
        indexedCacheFiles(previousMetadata).every { !it.name.endsWith('.v2.bin') }
        !indexedCacheFiles(currentMetadata).isEmpty()
        indexedCacheFiles(currentMetadata).every { it.name.endsWith('.v2.bin') }
    }

    private void run(GradleDistribution distribution, String... arguments) {
        ExecutionResult result = version(distribution).withTasks('compileJava', 'retrieve').withArguments(arguments).run()
        def output = result.output + result.error
        PROBLEM_MARKERS.each { marker ->
            assert !output.contains(marker): "Output of ${distribution.version} contains '${marker}':\n${output}"
        }
    }

    private TestFile journalFile(String name) {
        file('user-home', 'caches', CACHE_KEY, name)
    }

    private TestFile metadataDir(GradleDistribution distribution) {
        def version = CacheLayout.META_DATA.versionMapping.getVersionUsedBy(distribution.version).get()
        file('user-home', 'caches', CacheLayout.MODULES.key, "${CacheLayout.META_DATA.name}-${version}")
    }

    private static List<File> indexedCacheFiles(TestFile dir) {
        dir.assertIsDir()
        dir.listFiles().findAll { it.isFile() && it.name.endsWith('.bin') }
    }
}
