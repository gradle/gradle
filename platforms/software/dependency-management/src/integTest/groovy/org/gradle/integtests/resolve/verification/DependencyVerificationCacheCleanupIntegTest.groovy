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
import org.gradle.integtests.fixtures.cache.CachingIntegrationFixture
import org.gradle.test.fixtures.file.TestFile
import spock.lang.Issue

/**
 * Checks that the unused entry cleanup of the Gradle User Home keeps the metadata files
 * ({@code .pom}, {@code .module}) of the file store that dependency verification uses,
 * when the build gets the metadata itself from the binary metadata cache.
 */
@Issue("https://github.com/gradle/gradle/issues/40278")
class DependencyVerificationCacheCleanupIntegTest extends AbstractDependencyVerificationIntegTest implements CachingIntegrationFixture {

    def setup() {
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
        resolveOfflineAndCleanupEntriesUsedOnlyBefore()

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
        resolveOfflineAndCleanupEntriesUsedOnlyBefore()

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
        resolveOfflineAndCleanupEntriesUsedOnlyBefore()

        and:
        resolveOffline()

        then:
        outputContains("resolved: foo-1.0.jar")

        where:
        withVerificationFile << [false, true]
    }

    /**
     * Runs an offline build that gets the metadata from the binary metadata cache, and that, at its end,
     * cleans up the entries of the artifact cache that no build used since just before it started.
     *
     * The cleanup at the end of a build only visits the caches that the build used,
     * so the build that cleans up has to be one that resolves dependencies.
     */
    private void resolveOfflineAndCleanupEntriesUsedOnlyBefore() {
        Thread.sleep(10) // so that the entries used by earlier builds are strictly older than the cutoff
        long cutoff = System.currentTimeMillis()
        Thread.sleep(10) // so that the entries used by the next build are strictly newer than the cutoff
        def initDir = executer.gradleUserHomeDir.file("init.d")
        initDir.file("cache-cleanup.gradle").text = """
            beforeSettings { settings ->
                settings.caches {
                    cleanup = Cleanup.ALWAYS
                    downloadedResources.setRemoveUnusedEntriesOlderThan(${cutoff}L)
                }
            }
        """
        resolveOffline()
        outputContains("resolved: foo-1.0.jar")
    }

    private void resolveOffline() {
        // Make sure the build resolves the dependencies and does not reuse a configuration cache entry
        buildFile << "\n// ${UUID.randomUUID()}\n"
        executer.withArgument("--offline")
        succeeds "resolve"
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
}
