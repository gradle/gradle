/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.internal.cc.impl

import org.gradle.internal.cc.impl.fixtures.DefaultExcludesFixture
import org.gradle.test.fixtures.dsl.GradleDsl

class ConfigurationCacheFileSystemDefaultExcludesTest extends AbstractConfigurationCacheIntegrationTest {

    def "default excludes defined in #spec are restoring from configuration cache"() {
        given:
        spec.setup(this)
        def configurationCache = newConfigurationCacheFixture()

        when:
        configurationCacheRun spec.copyTask

        then:
        configurationCache.assertStateStored()
        !spec.excludedFilesCopies.any { it.exists() }
        spec.includedFilesCopies.every { it.exists() }

        when:
        configurationCacheRun spec.copyTask

        then:
        configurationCache.assertStateLoaded()
        result.assertTaskSkipped(":$spec.copyTask")

        when:
        spec.mutateExcludedFiles()

        and:
        configurationCacheRun spec.copyTask

        then:
        configurationCache.assertStateLoaded()
        result.assertTasksSkipped(":$spec.copyTask")

        where:
        spec << DefaultExcludesFixture.specs()
    }

    def "default excludes defined in build#dsl are ignoring for snapshotting"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        def spec = new DefaultExcludesFixture.Spec(
            Collections.singletonList(new DefaultExcludesFixture.RootBuildLocation()),
            dsl
        )
        spec.setup(this)

        def excludedByBuildScriptFileName = "excluded-by-build-script.txt"
        def excludedByBuildScriptFile = file("input/${excludedByBuildScriptFileName}")
        def excludedByBuildScriptFileCopy = file("build/output/${excludedByBuildScriptFileName}")
        excludedByBuildScriptFile.text = "input"

        getBuildFile(dsl) << DefaultExcludesFixture.DefaultExcludesLocation.addDefaultExcludeForBuildScript(excludedByBuildScriptFileName)

        when:
        configurationCacheRun spec.copyTask

        then:
        configurationCache.assertStateStored()
        !spec.excludedFilesCopies.any { it.exists() }
        spec.includedFilesCopies.every { it.exists() }
        excludedByBuildScriptFileCopy.exists()

        when:
        excludedByBuildScriptFile.text = "Changed!"
        configurationCacheRun spec.copyTask

        then:
        configurationCache.assertStateLoaded()
        result.assertTasksScheduled(":$spec.copyTask")
        excludedByBuildScriptFileCopy.exists()

        where:
        dsl << [GradleDsl.GROOVY, GradleDsl.KOTLIN]
    }

    def "reuses the entry in a #daemon daemon when the configuration reads a directory with #settings"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        executer.requireIsolatedDaemons()
        executer.requireDaemon()
        executer.beforeExecute { noDeprecationChecks() }
        ["a.txt", "secret.txt", ".gitignore"].each { file("input/$it").text = it }
        settingsFile settings
        buildFile SHOW_FILES

        when:
        configurationCacheRun "show"
        then:
        configurationCache.assertStateStored()
        outputContains("files: $names")

        when:
        if (daemon == "fresh") {
            executer.withArgument("--stop").run()
        }
        configurationCacheRun "show"
        then:
        configurationCache.assertStateLoaded()

        when: "the settings change, the patterns of the old entry no longer apply"
        settingsFile.text = ""
        configurationCacheRun "show"
        then:
        configurationCache.assertStateStored()
        outputContains("files: [a.txt, secret.txt]")

        where:
        [daemon, [settings, names]] << [
            ["fresh", "reused"],
            [
                ["fileSystem.excludedPatterns.add('**/secret.txt')", "[a.txt]"],
                ["fileSystem.includedPatterns.add('**/.gitignore')", "[.gitignore, a.txt, secret.txt]"],
                ["org.apache.tools.ant.DirectoryScanner.addDefaultExclude('**/secret.txt')", "[a.txt]"],
            ]
        ].combinations()
    }

    def "reuses the entry when two builds read directories and only #owner has patterns"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        ["input", "build-logic/input"].each { dir ->
            ["a.txt", "secret.txt"].each { file("$dir/$it").text = it }
        }
        settingsFile "includeBuild('build-logic')\n"
        settingsFile "build-logic/settings.gradle", "\n"
        file(owner == "." ? "settings.gradle" : "build-logic/settings.gradle") << "fileSystem.excludedPatterns.add('**/secret.txt')"
        buildFile "build-logic/build.gradle", SHOW_FILES
        buildFile """
            $SHOW_FILES
            tasks.named("show") { dependsOn(gradle.includedBuild("build-logic").task(":show")) }
        """

        when:
        configurationCacheRun "show"
        then:
        configurationCache.assertStateStored()
        outputContains("files: [a.txt]")
        outputContains("files: [a.txt, secret.txt]")

        when:
        configurationCacheRun "show"
        then:
        configurationCache.assertStateLoaded()

        where:
        owner << [".", "build-logic"]
    }

    def "checks the sources of buildSrc with the patterns of buildSrc when #owner has patterns"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        settingsFile owner == "the root build" ? EXCLUDE_GENERATED : ""
        settingsFile "buildSrc/settings.gradle", owner == "buildSrc" ? EXCLUDE_GENERATED : ""
        javaFile "buildSrc/src/main/java/A.java", "public class A {}"
        javaFile "buildSrc/src/main/java/generated/B.java", "package generated; public class B {}"

        when:
        configurationCacheRun "help"
        then:
        configurationCache.assertStateStored()

        when:
        configurationCacheRun "help"
        then:
        configurationCache.assertStateLoaded()

        when:
        javaFile "buildSrc/src/main/java/generated/C.java", "package generated; public class C {}"
        configurationCacheRun "help"
        then:
        if (seesNewSource) {
            configurationCache.assertStateStored()
        } else {
            configurationCache.assertStateLoaded()
        }

        where:
        owner            | seesNewSource
        "no build"       | true
        "the root build" | true
        "buildSrc"       | false
    }

    def "a loaded task of an included build reads a file tree with the patterns of that build when #owner has patterns"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        ["a.txt", "secret.txt"].each { file("other/input/$it").text = it }
        settingsFile """
            includeBuild("other")
            ${owner == "." ? EXCLUDE_SECRET : ""}
        """
        settingsFile "other/settings.gradle", owner == "other" ? EXCLUDE_SECRET : ""
        buildFile "other/build.gradle", """
            def plain = fileTree("input")
            def filtered = fileTree("input") { include("**/*.txt") }
            def directory = files("input").asFileTree
            tasks.register("show") {
                doLast {
                    println("plain: " + plain.files*.name.sort())
                    println("filtered: " + filtered.files*.name.sort())
                    println("directory: " + directory.files*.name.sort())
                }
            }
        """

        when:
        2.times { configurationCacheRun ":other:show" }

        then:
        configurationCache.assertStateLoaded()
        outputContains("plain: $names")
        outputContains("filtered: $names")
        outputContains("directory: $names")

        where:
        owner   | names
        "."     | "[a.txt, secret.txt]"
        "other" | "[a.txt]"
    }

    def "reuses the entry when the settings script reads files and has '#pattern'"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        buildFile "projects/a/build.gradle", ""
        buildFile "projects/node_modules/x/build.gradle", ""
        settingsFile """
            $pattern
            println("found " + fileTree('projects') { include '**/build.gradle' }.files.size())
        """

        when:
        configurationCacheRun "help"
        then:
        configurationCache.assertStateStored()
        // The patterns of a build apply when its settings script has run
        outputContains("found 2")

        when:
        configurationCacheRun "help"
        then:
        configurationCache.assertStateLoaded()

        when:
        buildFile "projects/node_modules/y/build.gradle", ""
        configurationCacheRun "help"
        then:
        configurationCache.assertStateStored()
        outputContains("found 3")

        where:
        pattern << ["", "fileSystem.excludedPatterns.add('**/node_modules/**')"]
    }

    def "reuses the entry with a plugin build and an init script with '#pattern'"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        initScriptFile "init.gradle", "gradle.beforeSettings { settings -> $pattern }"
        file("build-logic/input/a.txt").text = "a"
        file("build-logic/input/secret.txt").text = "secret"
        settingsFile "build-logic/settings.gradle", ""
        buildFile "build-logic/build.gradle", """
            plugins { id("java-gradle-plugin") }
            gradlePlugin { plugins { my { id = "my.settings"; implementationClass = "MyPlugin" } } }
            def generate = tasks.register("generate") {
                def out = layout.buildDirectory.file("out.txt")
                inputs.dir("input")
                outputs.file(out)
                doLast { out.get().asFile.text = "x" }
            }
            tasks.named("processResources") { dependsOn(generate) }
        """
        javaFile "build-logic/src/main/java/MyPlugin.java", """
            public class MyPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                public void apply(org.gradle.api.initialization.Settings s) {}
            }
        """
        settingsFile """
            pluginManagement { includeBuild("build-logic") }
            plugins { id("my.settings") }
        """

        when:
        executer.usingInitScript(file("init.gradle"))
        configurationCacheRun "help"
        then:
        configurationCache.assertStateStored()

        when:
        executer.usingInitScript(file("init.gradle"))
        configurationCacheRun "help"
        then:
        configurationCache.assertStateLoaded()

        where:
        pattern << ["", "settings.fileSystem.excludedPatterns.add('**/secret.txt')"]
    }

    def "reuses the entry when the DirectoryScanner gets an exclude after a task of a plugin build read #input"() {
        given:
        def configurationCache = newConfigurationCacheFixture()
        executer.beforeExecute { noDeprecationChecks() }
        file("build-logic/input/a.txt").text = "a"
        file("build-logic/input/secret.txt").text = "secret"
        settingsFile "build-logic/settings.gradle", ""
        buildFile "build-logic/build.gradle", """
            plugins { id("java-gradle-plugin") }
            gradlePlugin { plugins { my { id = "my.settings"; implementationClass = "MyPlugin" } } }
            def generate = tasks.register("generate") {
                def out = layout.buildDirectory.file("out.txt")
                $input
                outputs.file(out)
                doLast { out.get().asFile.text = "x" }
            }
            tasks.named("processResources") { dependsOn(generate) }
        """
        javaFile "build-logic/src/main/java/MyPlugin.java", """
            public class MyPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                public void apply(org.gradle.api.initialization.Settings s) {}
            }
        """
        settingsFile """
            pluginManagement { includeBuild("build-logic") }
            plugins { id("my.settings") }
            org.apache.tools.ant.DirectoryScanner.addDefaultExclude('**/secret.txt')
        """

        when:
        configurationCacheRun "help"
        then:
        configurationCache.assertStateStored()

        when:
        configurationCacheRun "help"
        then:
        configurationCache.assertStateLoaded()

        when: "the file that the later exclude names changes, the entry is still checked with it"
        file("build-logic/input/secret.txt").text = "changed"
        configurationCacheRun "help"
        then:
        configurationCache.assertStateStored()

        where:
        input << [
            'inputs.dir("input")',
            'inputs.files(fileTree("input") { include("**/*.txt") })',
            'inputs.files(fileTree("input") { include("**/*.txt") }.matching { exclude("**/*.md") })'
        ]
    }

    private static final String EXCLUDE_GENERATED = "fileSystem.excludedPatterns.add('**/generated/**')"
    private static final String EXCLUDE_SECRET = "fileSystem.excludedPatterns.add('**/secret.txt')"

    private static final String SHOW_FILES = """
        def names = fileTree("input").files*.name.sort()
        tasks.register("show") {
            doLast { println("files: " + names) }
        }
    """
}
