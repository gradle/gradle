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

package org.gradle.internal.vfs

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.DirectoryBuildCacheFixture

/**
 * Builds with different patterns in {@code Settings.fileSystem} share outputs through the build cache and through
 * the workspaces of immutable transforms only when the outputs contain the same files.
 */
class PerBuildDefaultExcludesSharedOutputsIntegrationTest extends AbstractIntegrationSpec implements DirectoryBuildCacheFixture {

    private static final String EXCLUDE_SECRET = "fileSystem.excludedPatterns.add('**/secret.txt')"
    private static final String INCLUDE_GITIGNORE = "fileSystem.includedPatterns.add('**/.gitignore')"
    private static final String EXCLUDE_HIDDEN = "fileSystem.excludedPatterns.add('**/Hidden.class')\n"
    private static final String INCLUDE_CVS = "fileSystem.includedPatterns.addAll('**/CVS', '**/CVS/**')\n"

    def "a build loads all its outputs from the build cache after a build with other patterns stored them in #setup"() {
        given:
        def inComposite = setup == "a composite"
        ["first", "second"].each {
            buildFile "$it/build.gradle", "plugins { id('java') }"
            javaFile "$it/src/main/java/A.java", "public class A {}"
            javaFile "$it/src/main/java/Hidden.java", "package CVS; public class Hidden {}"
        }
        settingsFile "first/settings.gradle", localCacheConfiguration() + firstSettings
        settingsFile "second/settings.gradle", localCacheConfiguration() + secondSettings
        settingsFile "includeBuild('first'); includeBuild('second')"
        def compile = { String build ->
            if (inComposite) {
                withBuildCache().run ":$build:compileJava"
            } else {
                executer.inDirectory(file(build))
                withBuildCache().run "compileJava"
            }
        }

        when:
        compile("first")
        compile("second")

        then:
        (result.output =~ /compileJava FROM-CACHE/).find() == fromCache
        file("second/build/classes/java/main").assertHasDescendants("A.class", "CVS/Hidden.class")

        where:
        [setup, [firstSettings, secondSettings, fromCache]] << [
            ["a composite", "separate builds"],
            [
                // The file is in the outputs of both builds
                [INCLUDE_CVS, INCLUDE_CVS, true],
                [INCLUDE_CVS + EXCLUDE_HIDDEN, INCLUDE_CVS, true],
                // The outputs of the first build leave the file out
                ["", INCLUDE_CVS, false],
            ]
        ].combinations()
    }

    def "a transform workspace stays valid when the patterns change to #settings"() {
        given:
        executer.requireOwnGradleUserHomeDir("the workspaces of immutable transforms are in the user home")
        file("lib.txt").text = "lib"
        settingsFile ""
        buildFile """
            import org.gradle.api.artifacts.transform.TransformParameters

            abstract class Unpack implements TransformAction<TransformParameters.None> {
                @InputArtifact abstract Provider<FileSystemLocation> getInput()
                void transform(TransformOutputs outputs) {
                    println("transforming")
                    def dir = outputs.dir("unpacked")
                    new File(dir, "a.txt").text = "a"
                    new File(dir, "secret.txt").text = "secret"
                    new File(dir, ".gitignore").text = "ignored"
                }
            }
            def type = Attribute.of("artifactType", String)
            configurations { create("tool") }
            dependencies {
                registerTransform(Unpack) { from.attribute(type, "txt"); to.attribute(type, "unpacked") }
                tool files("lib.txt")
            }
            def unpacked = configurations.tool.incoming.artifactView { attributes { attribute(type, "unpacked") } }.files
            tasks.register("resolve") {
                inputs.files(unpacked)
                doLast { println(unpacked.files.size()) }
            }
        """

        when:
        run "resolve"
        then:
        outputContains("transforming")

        when:
        settingsFile.text = settings
        run "resolve"
        then:
        outputDoesNotContain("have been modified")
        if (ownWorkspace) {
            outputContains("transforming")
        } else {
            outputDoesNotContain("transforming")
        }

        when:
        settingsFile.text = ""
        run "resolve"
        then:
        outputDoesNotContain("have been modified")
        outputDoesNotContain("transforming")

        where:
        settings          | ownWorkspace
        EXCLUDE_SECRET    | false
        // The outputs contain other files, so the transform runs again in a workspace of its own
        INCLUDE_GITIGNORE | true
    }

    def "a transform result from the build cache has all files with '#settings'"() {
        given:
        executer.requireOwnGradleUserHomeDir("the workspaces of immutable transforms are in the user home")
        file("lib.txt").text = "lib"
        settingsFile settings
        buildFile """
            import org.gradle.api.artifacts.transform.TransformParameters

            @CacheableTransform
            abstract class Unpack implements TransformAction<TransformParameters.None> {
                @PathSensitive(PathSensitivity.NAME_ONLY)
                @InputArtifact abstract Provider<FileSystemLocation> getInput()
                void transform(TransformOutputs outputs) {
                    println("transforming")
                    def dir = outputs.dir("unpacked")
                    new File(dir, "a.txt").text = "a"
                    new File(dir, "$name").text = "x"
                }
            }
            def type = Attribute.of("artifactType", String)
            configurations { create("tool") }
            dependencies {
                registerTransform(Unpack) { from.attribute(type, "txt"); to.attribute(type, "unpacked") }
                tool files("lib.txt")
            }
            def unpacked = configurations.tool.incoming.artifactView { attributes { attribute(type, "unpacked") } }.files
            tasks.register("resolve") {
                inputs.files(unpacked)
                doLast { println("files: " + unpacked.singleFile.list().sort()) }
            }
        """

        when:
        withBuildCache().run "resolve"
        then:
        outputContains("transforming")
        outputContains("files: $files")

        when:
        executer.requireOwnGradleUserHomeDir("a user home without the workspace")
        executer.withGradleUserHomeDir(file("other-user-home"))
        withBuildCache().run "resolve"
        then:
        outputDoesNotContain("transforming")
        outputContains("files: $files")

        where:
        settings          | name         | files
        ""                | "b.txt"      | "[a.txt, b.txt]"
        EXCLUDE_SECRET    | "secret.txt" | "[a.txt, secret.txt]"
        INCLUDE_GITIGNORE | ".gitignore" | "[.gitignore, a.txt]"
    }
}
