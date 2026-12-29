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
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter

/**
 * The patterns of {@code Settings.fileSystem} apply to the build that sets them, and to no other build of the composite.
 */
class PerBuildDefaultExcludesIntegrationTest extends AbstractIntegrationSpec {

    private static final String EXCLUDE_SECRET = "fileSystem.excludedPatterns.add('**/secret.txt')"
    private static final String INCLUDE_GITIGNORE = "fileSystem.includedPatterns.add('**/.gitignore')"

    private static final List<String> BUILDS = [".", "build-logic", "other"]

    def "excluded pattern of #owner applies to that build only"() {
        given:
        composite((owner): EXCLUDE_SECRET)

        when:
        run "copyAll"

        then:
        copiedIn(BUILDS - owner, "secret.txt")
        notCopiedIn([owner], "secret.txt")
        copiedIn(BUILDS, "a.txt")

        where:
        owner << BUILDS
    }

    def "included pattern of #owner applies to that build only"() {
        given:
        composite((owner): INCLUDE_GITIGNORE)

        when:
        run "copyAll"

        then:
        copiedIn([owner], ".gitignore")
        notCopiedIn(BUILDS - owner, ".gitignore")
        copiedIn(BUILDS, "a.txt")

        where:
        owner << BUILDS
    }

    def "a change to #changed in a shared directory reruns only the tasks of the build that sees it"() {
        given:
        composite((owner): pattern)

        when:
        run "readAll"
        then:
        executedAndNotSkipped(*(READ_TASKS + READ_TASKS.collect { ":other$it" }))

        when:
        run "readAll"
        then:
        skipped(*(READ_TASKS + READ_TASKS.collect { ":other$it" }))

        when:
        file("shared/$changed").text = "changed"
        run "readAll"
        then:
        executedAndNotSkipped(*READ_TASKS.collect { prefix(seenBy) + it })
        skipped(*READ_TASKS.collect { prefix(seenBy == "." ? "other" : ".") + it })

        where:
        owner   | pattern           | changed      | seenBy
        "."     | INCLUDE_GITIGNORE | ".gitignore" | "."
        "other" | INCLUDE_GITIGNORE | ".gitignore" | "other"
        "."     | EXCLUDE_SECRET    | "secret.txt" | "other"
        "other" | EXCLUDE_SECRET    | "secret.txt" | "."
    }

    def "an init script can set the patterns of all builds"() {
        given:
        composite([:])
        initScriptFile "init.gradle", """
            gradle.beforeSettings { settings ->
                settings.$EXCLUDE_SECRET
            }
        """

        when:
        executer.usingInitScript(file("init.gradle"))
        run "copyAll"

        then:
        notCopiedIn(BUILDS, "secret.txt")
        copiedIn(BUILDS, "a.txt")
    }

    def "patterns still apply per build when the outputs are created again"() {
        given:
        composite(other: EXCLUDE_SECRET)
        run "copyAll"

        when:
        [".", "other"].each { file("$it/build").deleteDir() }
        run "copyAll"

        then:
        notCopiedIn(["other"], "secret.txt")
        copiedIn(["."], "secret.txt")
    }

    def "patterns of #owner do not apply to builds around it"() {
        given:
        def builds = [".", "buildSrc", "other", "other/buildSrc", "other/inner"]
        builds.each {
            file("$it/input/a.txt").text = "a"
            file("$it/input/secret.txt").text = "secret"
            settingsFile "$it/settings.gradle", it == owner ? EXCLUDE_SECRET + "\n" : "\n"
        }
        builds.each {
            buildFile "$it/build.gradle", """
                tasks.register("copyDir", Copy) {
                    from("input")
                    into("output")
                }
            """
        }
        file("settings.gradle") << "includeBuild('other')"
        file("other/settings.gradle") << "includeBuild('inner')"
        ["buildSrc", "other/buildSrc"].each {
            file("$it/build.gradle") << "tasks.named('jar') { dependsOn('copyDir') }"
        }
        file("other/build.gradle") << "tasks.named('copyDir') { dependsOn(gradle.includedBuild('inner').task(':copyDir')) }"
        file("build.gradle") << "tasks.named('copyDir') { dependsOn(gradle.includedBuild('other').task(':copyDir')) }"

        when:
        run "copyDir"

        then:
        builds.each {
            file("$it/output").assertHasDescendants(*(it == owner ? ["a.txt"] : ["a.txt", "secret.txt"]))
        }

        where:
        owner << [".", "buildSrc", "other", "other/buildSrc", "other/inner"]
    }

    def "a changed output reruns the task although the build excludes the file"() {
        given:
        settingsFile """
            includeBuild("other")
            $EXCLUDE_SECRET
        """
        settingsFile "other/settings.gradle", ""
        def writeFiles = """
            def writeFiles = tasks.register("writeFiles") {
                def dir = layout.projectDirectory.dir("out")
                outputs.dir(dir)
                doLast {
                    dir.file("a.txt").asFile.text = "a"
                    dir.file("secret.txt").asFile.text = "secret"
                }
            }
        """
        buildFile "other/build.gradle", writeFiles
        buildFile """
            $writeFiles
            writeFiles.configure { dependsOn(gradle.includedBuild("other").task(":writeFiles")) }
        """
        run "writeFiles"

        when:
        file("out/secret.txt").text = "changed"
        file("other/out/secret.txt").text = "changed"
        run "writeFiles"

        then:
        executedAndNotSkipped(":writeFiles", ":other:writeFiles")
        file("out/secret.txt").text == "secret"
    }

    def "patterns apply to the file tree of #collection"() {
        given:
        settingsFile """
            $EXCLUDE_SECRET
            $INCLUDE_GITIGNORE
        """
        ["a.txt", "secret.txt", ".gitignore"].each { file("input/$it").text = it }
        file("more/b.txt").text = "b"
        buildFile """
            plugins { id("java-library") }
            sourceSets.main.output.dir("input")
            configurations { dirs }
            dependencies { dirs(files("input")) }
            def produce = tasks.register("produce") {
                inputs.files("input")
                outputs.dir("input")
            }
            def tree = ($collection).asFileTree
            tasks.register("show") {
                doLast {
                    println("all: " + tree.files*.name.sort())
                    println("matching: " + tree.matching { include("**/*") }.files*.name.sort())
                }
            }
        """

        when:
        run "show"

        then:
        outputContains("all: $names")
        outputContains("matching: $names")

        where:
        collection                                     | names
        "files('input')"                               | "[.gitignore, a.txt]"
        "files('input') + files('more')"               | "[.gitignore, a.txt, b.txt]"
        "files('input', 'more') - files('more')"       | "[.gitignore, a.txt]"
        "files('input', 'more').filter { true }"       | "[.gitignore, a.txt, b.txt]"
        "objects.fileCollection().from('input')"       | "[.gitignore, a.txt]"
        "fileTree('input') + fileTree('more')"         | "[.gitignore, a.txt, b.txt]"
        "configurations.dirs"                          | "[.gitignore, a.txt]"
        "configurations.dirs.incoming.files"           | "[.gitignore, a.txt]"
        "produce.get().inputs.files"                   | "[.gitignore, a.txt]"
        "produce.get().outputs.files"                  | "[.gitignore, a.txt]"
        "objects.sourceDirectorySet('x', 'x').srcDir('input').sourceDirectories" | "[.gitignore, a.txt]"
        "objects.sourceDirectorySet('x', 'x').srcDir('input')" | "[.gitignore, a.txt]"
        "layout.files('input')"                        | "[.gitignore, a.txt]"
        "sourceSets.main.output"                       | "[.gitignore, a.txt]"
    }

    def "Sync preserves a file that an included pattern makes visible"() {
        given:
        settingsFile INCLUDE_GITIGNORE
        file("input/a.txt").text = "a"
        file("output/.gitignore").text = "keep"
        file("output/stale.txt").text = "stale"
        buildFile """
            tasks.register("syncDir", Sync) {
                from("input")
                into("output")
                preserve { include(".gitignore") }
            }
        """

        when:
        run "syncDir"

        then:
        file("output").assertHasDescendants("a.txt", ".gitignore")
    }

    def "an included pattern applies to a single file copied with #from"() {
        given:
        settingsFile INCLUDE_GITIGNORE
        file("input/.gitignore").text = "ignored"
        buildFile """
            tasks.register("copyFile", Copy) {
                from($from)
                into("output")
            }
        """

        when:
        run "copyFile"

        then:
        file("output/.gitignore").assertExists()

        where:
        from << [
            "'input/.gitignore'",
            "files('input/.gitignore')",
            "files('input/.gitignore').asFileTree",
            "files('input/.gitignore').asFileTree.matching { include('**/*') }",
        ]
    }

    def "a GradleBuild task keeps the patterns of the build that runs it"() {
        given:
        settingsFile EXCLUDE_SECRET
        ["input", "nested/input"].each {
            file("$it/a.txt").text = "a"
            file("$it/secret.txt").text = "secret"
            file("$it/.gitignore").text = "ignored"
        }
        def copyDir = """
            tasks.register("copyDir", Copy) {
                from("input")
                into("output")
            }
        """
        settingsFile "nested/settings.gradle", INCLUDE_GITIGNORE
        buildFile "nested/build.gradle", copyDir
        buildFile """
            $copyDir
            def nested = tasks.register("nested", GradleBuild) {
                dir = file("nested")
                tasks = ["copyDir"]
            }
            tasks.named("copyDir") { dependsOn(nested) }
        """

        when:
        run "copyDir"

        then:
        file("output").assertHasDescendants("a.txt")
        file("nested/output").assertHasDescendants("a.txt", "secret.txt", ".gitignore")
    }

    def "a build that a GradleBuild task runs and the build that runs it read a shared directory with their own patterns (#readsFirst reads first)"() {
        given:
        file("shared/a.txt").text = "a"
        file("shared/.gitignore").text = "ignored"
        def read = { String dir ->
            """
                tasks.register("read") {
                    def out = layout.buildDirectory.file("read.txt")
                    inputs.dir("$dir")
                    outputs.file(out)
                    doLast { out.get().asFile.text = "read" }
                }
            """
        }
        settingsFile INCLUDE_GITIGNORE
        settingsFile "nested/settings.gradle", "rootProject.name = 'nested'"
        buildFile "nested/build.gradle", """
            ${read("../shared")}
            tasks.named("read") {
                doLast { println("nested build read the directory") }
            }
        """
        buildFile """
            ${read("shared")}
            def nested = tasks.register("nested", GradleBuild) {
                dir = file("nested")
                tasks = ["read"]
            }
            ${readsFirst == "the nested build" ? 'tasks.named("read") { mustRunAfter(nested) }' : 'nested.configure { mustRunAfter("read") }'}
        """

        when:
        run "read", "nested"
        then:
        executedAndNotSkipped(":read")
        outputContains("nested build read the directory")

        when: "the file that only the outer build sees changes"
        file("shared/.gitignore").text = "changed"
        run "read", "nested"
        then:
        executedAndNotSkipped(":read")
        outputDoesNotContain("nested build read the directory")

        where:
        readsFirst << ["the nested build", "the outer build"]
    }

    def "a DirectoryScanner change in the settings of #owner applies to the builds that run afterwards and is deprecated"() {
        given:
        composite((owner): "org.apache.tools.ant.DirectoryScanner.addDefaultExclude('**/secret.txt')")
        file("buildSrc/input/a.txt").text = "a"
        file("buildSrc/input/secret.txt").text = "secret"
        settingsFile "buildSrc/settings.gradle", owner == "buildSrc" ? "org.apache.tools.ant.DirectoryScanner.addDefaultExclude('**/secret.txt')" : ""
        buildFile "buildSrc/build.gradle", """
            tasks.register("copyDir", Copy) {
                from("input")
                into("output")
            }
            tasks.named("jar") { dependsOn("copyDir") }
        """

        when:
        executer.expectDocumentedDeprecationWarning(DefaultExcludesIntegrationTest.DIRECTORY_SCANNER_DEPRECATION)
        run "copyAll"

        then:
        notCopiedIn([".", "other"], "secret.txt")
        file("buildSrc/output").assertHasDescendants("a.txt")

        and: "the plugin build runs during the root settings script, before the settings of buildSrc and other"
        if (owner == "build-logic") {
            notCopiedIn(["build-logic"], "secret.txt")
        } else {
            copiedIn(["build-logic"], "secret.txt")
        }

        where:
        owner << ["buildSrc", "build-logic", "other"]
    }

    def "a DirectoryScanner change of the outer build applies to a build that a GradleBuild task runs, and after it"() {
        given:
        settingsFile "org.apache.tools.ant.DirectoryScanner.addDefaultExclude('**/secret.txt')"
        ["input", "nested/input"].each {
            file("$it/a.txt").text = "a"
            file("$it/secret.txt").text = "secret"
        }
        def copyDir = """
            tasks.register("copyDir", Copy) {
                from("input")
                into("output")
            }
        """
        settingsFile "nested/settings.gradle", "rootProject.name = 'nested'"
        buildFile "nested/build.gradle", copyDir
        buildFile """
            $copyDir
            def nested = tasks.register("nested", GradleBuild) {
                dir = file("nested")
                tasks = ["copyDir"]
            }
            tasks.named("copyDir") { dependsOn(nested) }
        """

        when:
        executer.expectDocumentedDeprecationWarning(DefaultExcludesIntegrationTest.DIRECTORY_SCANNER_DEPRECATION)
        run "copyDir"

        then:
        file("nested/output").assertHasDescendants("a.txt")
        file("output").assertHasDescendants("a.txt")

        when:
        file("input/secret.txt").text = "changed"
        if (!GradleContextualExecuter.configCache) {
            // A build from the configuration cache skips the settings script
            executer.expectDocumentedDeprecationWarning(DefaultExcludesIntegrationTest.DIRECTORY_SCANNER_DEPRECATION)
        }
        run "copyDir"

        then:
        skipped(":copyDir")
    }

    def "a DirectoryScanner change of an earlier build in the same daemon has no effect"() {
        given:
        executer.requireIsolatedDaemons()
        executer.requireDaemon()
        composite(other: EXCLUDE_SECRET)
        file("earlier/settings.gradle").text = """
            import org.apache.tools.ant.DirectoryScanner
            DirectoryScanner.defaultExcludes.each { DirectoryScanner.removeDefaultExclude(it) }
        """
        run "copyAll"

        when:
        executer.inDirectory(file("earlier"))
        executer.expectDocumentedDeprecationWarning(DefaultExcludesIntegrationTest.DIRECTORY_SCANNER_DEPRECATION)
        run "help"
        run "copyAll", "--rerun-tasks"

        then:
        notCopiedIn(BUILDS, ".gitignore")
        notCopiedIn(["other"], "secret.txt")
        copiedIn(BUILDS - "other", "secret.txt")
    }

    private static final List<String> COPY_TASKS = ["copyDir", "copyTree", "copyMatching", "syncDir"]
    private static final List<String> READ_TASKS = [":readDir", ":readTree", ":readMatching"]

    private static String prefix(String build) {
        build == "." ? "" : ":$build"
    }

    private void composite(Map<String, String> settings) {
        (BUILDS.collect { "$it/input" } + "shared").each {
            file("$it/a.txt").text = "a"
            file("$it/nested/a.txt").text = "a"
            file("$it/secret.txt").text = "secret"
            file("$it/nested/secret.txt").text = "secret"
            file("$it/.gitignore").text = "ignored"
            file("$it/nested/.gitignore").text = "ignored"
        }
        settingsFile """
            pluginManagement {
                includeBuild("build-logic")
            }
            plugins {
                id("my-settings")
            }
            includeBuild("other")
            ${settings["."] ?: ""}
        """
        settingsFile "build-logic/settings.gradle", settings["build-logic"] ?: ""
        settingsFile "other/settings.gradle", settings["other"] ?: ""

        groovyFile "build-logic/src/main/groovy/my-settings.settings.gradle", ""
        buildFile "build-logic/build.gradle", """
            plugins {
                id("groovy-gradle-plugin")
            }
            ${tasksReading("../shared")}
            tasks.named("jar") {
                dependsOn("copyAll")
            }
        """
        buildFile "other/build.gradle", tasksReading("../shared")
        buildFile """
            ${tasksReading("shared")}
            tasks.named("copyAll") {
                dependsOn(gradle.includedBuild("other").task(":copyAll"))
            }
            tasks.named("readAll") {
                dependsOn(gradle.includedBuild("other").task(":readAll"))
            }
        """
    }

    private static String tasksReading(String shared) {
        """
            def copies = [
                tasks.register("copyDir", Copy) { from("input") },
                tasks.register("copyTree", Copy) { from(fileTree("input")) },
                tasks.register("copyMatching", Copy) { from("input") { include("**/*.txt", "**/.git*") } },
                tasks.register("syncDir", Sync) { from(layout.projectDirectory.dir("input")) },
            ]
            copies.each { copy ->
                copy.configure { into("build/\$name") }
            }
            tasks.register("copyAll") {
                dependsOn(copies)
            }

            def reads = [
                tasks.register("readDir") { inputs.dir("$shared") },
                tasks.register("readTree") { inputs.files(fileTree("$shared")) },
                tasks.register("readMatching") { inputs.files(fileTree("$shared") { include("**/*.txt", "**/.git*") }) },
            ]
            reads.each { read ->
                read.configure {
                    def out = layout.buildDirectory.file("\${name}.txt")
                    outputs.file(out)
                    doLast { out.get().asFile.text = "done" }
                }
            }
            tasks.register("readAll") {
                dependsOn(reads)
            }
        """
    }

    private void copiedIn(List<String> builds, String name) {
        forEachCopy(builds, name) { assert it.exists() }
    }

    private void notCopiedIn(List<String> builds, String name) {
        forEachCopy(builds, name) { assert !it.exists() }
    }

    private void forEachCopy(List<String> builds, String name, Closure<?> assertion) {
        for (build in builds) {
            for (task in COPY_TASKS) {
                assertion(file("$build/build/$task/$name"))
                assertion(file("$build/build/$task/nested/$name"))
            }
        }
    }
}
