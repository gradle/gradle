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

package org.gradle.integtests.resolve.verification

import org.gradle.api.internal.artifacts.ivyservice.CacheLayout
import org.gradle.cache.internal.GradleUserHomeCleanupFixture
import org.gradle.integtests.fixtures.cache.FileAccessTimeJournalFixture
import org.gradle.test.fixtures.file.TestFile
import spock.lang.Issue

/**
 * Checks that the unused entry cleanup of the Gradle User Home keeps the metadata files
 * ({@code .pom}, {@code .module}) of the file store that dependency verification uses,
 * when the build gets the metadata itself from the binary metadata cache.
 */
@Issue("https://github.com/gradle/gradle/issues/40278")
class DependencyVerificationCacheCleanupIntegTest extends AbstractDependencyVerificationIntegTest implements FileAccessTimeJournalFixture, GradleUserHomeCleanupFixture {

    def setup() {
        requireOwnGradleUserHomeDir("test cleans up the caches and changes the journal")
        executer.requireIsolatedDaemons() // needs to stop the daemon
        buildFile << """
            repositories {
                maven { url = "${mavenHttpRepo.uri}" }
            }
            configurations {
                conf
            }
            dependencies {
                conf "org:foo:1.0"
            }
            tasks.register("resolve") {
                def files = configurations.conf
                inputs.files(files)
                doLast {
                    files.each { println("resolved: " + it.name) }
                }
            }
        """
    }

    def "keeps #metadataFile used by dependency verification during cache cleanup"() {
        given:
        def foo = uncheckedModule("org", "foo", "1.0") {
            if (gradleMetadata) {
                withModuleMetadata()
            }
        }
        createMetadataFile {
            addChecksum(foo, "sha1")
            addChecksum(foo, "sha1", "pom", "pom")
            if (gradleMetadata) {
                addChecksum(foo, "sha1", "module", "module")
            }
        }

        when:
        succeeds "resolve"

        then:
        def jar = fileInFileStore("foo-1.0.jar")
        def metadata = fileInFileStore(metadataFile)

        when:
        resolveOfflineAndCleanupEntriesUnusedForTwoDays()

        then:
        jar.assertExists()
        metadata.assertExists()

        when:
        resolveOffline()

        then:
        outputContains("resolved: foo-1.0.jar")

        where:
        gradleMetadata | metadataFile
        false          | "foo-1.0.pom"
        true           | "foo-1.0.module"
    }

    def "keeps parent POM used by dependency verification during cache cleanup"() {
        given:
        def parentModule = uncheckedModule("org", "parent")
        def foo = uncheckedModule("org", "foo", "1.0") {
            parent("org", "parent", "1.0")
        }
        createMetadataFile {
            addChecksum(foo, "sha1")
            addChecksum(foo, "sha1", "pom", "pom")
            addChecksum(parentModule, "sha1", "pom", "pom")
        }

        when:
        succeeds "resolve"

        then:
        def pom = fileInFileStore("foo-1.0.pom")
        def parentPom = fileInFileStore("parent-1.0.pom")

        when:
        resolveOfflineAndCleanupEntriesUnusedForTwoDays()

        then:
        pom.assertExists()
        parentPom.assertExists()

        when:
        resolveOffline()

        then:
        outputContains("resolved: foo-1.0.jar")
    }

    // Without metadata verification, the build does not need the metadata file once the binary
    // metadata cache has the metadata, so whether the cleanup keeps it is not asserted here.
    def "builds offline after cache cleanup when metadata is not verified (verification file: #withVerificationFile)"() {
        given:
        def foo = uncheckedModule("org", "foo")
        if (withVerificationFile) {
            createMetadataFile {
                noMetadataVerification()
                addChecksum(foo, "sha1")
            }
        }

        when:
        succeeds "resolve"

        then:
        fileInFileStore("foo-1.0.pom")

        when:
        resolveOfflineAndCleanupEntriesUnusedForTwoDays()

        and:
        resolveOffline()

        then:
        outputContains("resolved: foo-1.0.jar")

        where:
        withVerificationFile << [false, true]
    }

    /**
     * Records in the journal that all entries of the file store were last used two days ago, then runs an offline build
     * that gets the metadata from the binary metadata cache and, at its end, cleans up the entries not used for a day.
     *
     * The cleanup at the end of a build only visits the caches that the build used,
     * so the build that cleans up has to be one that resolves dependencies.
     */
    private void resolveOfflineAndCleanupEntriesUnusedForTwoDays() {
        alwaysCleanupCaches()
        withDownloadedResourcesRetentionInDays(1)

        run "--stop" // so that no daemon keeps the journal in memory
        fileStoreDir.eachFileRecurse { File file ->
            if (file.isFile()) {
                writeLastFileAccessTimeToJournal(file.parentFile, daysAgo(2))
            }
        }

        // Start a new process, so that the journal is not read from the in-memory cache of the test process
        result = withNewBuildFileContent()
            .withArgument("--offline")
            .withTasks("resolve")
            .start()
            .waitForFinish()
        outputContains("resolved: foo-1.0.jar")
    }

    private void resolveOffline() {
        withNewBuildFileContent().withArgument("--offline")
        succeeds "resolve"
    }

    /**
     * Makes sure that the next build resolves the dependencies and does not reuse a configuration cache entry.
     */
    private def withNewBuildFileContent() {
        buildFile << "\n// ${UUID.randomUUID()}\n"
        return executer
    }

    private TestFile fileInFileStore(String name) {
        List<TestFile> files = []
        fileStoreDir.eachFileRecurse { File f ->
            if (f.name == name) {
                files << new TestFile(f)
            }
        }
        assert files.size() == 1
        return files[0]
    }

    private TestFile getFileStoreDir() {
        return new TestFile(CacheLayout.FILE_STORE.getPath(metadataCacheDir))
    }

    @Override
    TestFile getGradleUserHomeDir() {
        return executer.gradleUserHomeDir
    }
}
