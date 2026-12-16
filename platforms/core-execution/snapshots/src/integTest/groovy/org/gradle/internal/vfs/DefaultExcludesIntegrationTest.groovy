/*
 * Copyright 2020 the original author or authors.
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

import org.apache.tools.ant.DirectoryScanner
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import spock.lang.Issue

class DefaultExcludesIntegrationTest extends AbstractIntegrationSpec{

    private static final EXCLUDED_FILE_NAME = "my-excluded-file.txt"
    private static final DIRECTORY_SCANNER_DEPRECATION =
        "Mutating org.apache.tools.ant.DirectoryScanner default excludes has been deprecated. " +
        "This is scheduled to be removed in Gradle 10. " +
        "Use settings.fileSystem in settings.gradle(.kts) instead. " +
        "For example: fileSystem.excludedPatterns.add(\"**/node_modules/**\") to exclude files, " +
        "or fileSystem.includedPatterns.add(\"**/.gitignore\") to switch off a default exclude. " +
        "Consult the upgrading guide for further information: " +
        "https://docs.gradle.org/current/userguide/upgrading_version_9.html#directoryscanner_default_excludes_deprecation"
    private static final DEFAULT_EXCLUDES = [
        "**/%*%",
        "**/.#*",
        "**/._*",
        "**/#*#",
        "**/*~",
        "**/.DS_Store",

        "**/CVS",
        "**/CVS/**",
        "**/.cvsignore",

        "**/SCCS",
        "**/SCCS/**",

        "**/.bzr",
        "**/.bzr/**",
        "**/.bzrignore",

        "**/vssver.scc",

        "**/.hg",
        "**/.hg/**",
        "**/.hgtags",
        "**/.hgignore",
        "**/.hgsubstate",
        "**/.hgsub",

        "**/.svn",
        "**/.svn/**",

        "**/.git",
        "**/.git/**",
        "**/.gitignore",
        "**/.gitmodules",
        "**/.gitattributes"
    ]

    def outputDir = file("build/output")
    def excludedFile = file("input/${EXCLUDED_FILE_NAME}")
    def copyOfExcludedFile = outputDir.file(EXCLUDED_FILE_NAME)

    def setup() {
        file("input/inputFile.txt").text = "input"
        excludedFile.text = "excluded"
        buildFile << """
            task copyTask(type: Copy) {
                from("input")
                into("build/output")
            }
        """
    }

    def "default excludes defined in settings.gradle are used"() {
        settingsFile << addDefaultExclude(EXCLUDED_FILE_NAME)

        def outputDir = file("build/output")
        file("input/inputFile.txt").text = "input"
        def excludedFile = file("input/${EXCLUDED_FILE_NAME}")
        excludedFile.text = "initial"
        def copyOfExcludedFile = outputDir.file(EXCLUDED_FILE_NAME)

        when:
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()

        when:
        excludedFile.text = "changed"
        if (!GradleContextualExecuter.configCache) {
            // settingsEvaluated re-runs on every non-CC build, so the deprecation re-fires.
            // On a CC hit, settings come from cache and the user's DirectoryScanner mutation is not re-executed.
            executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        }
        run "copyTask"
        then:
        skipped(":copyTask")
    }

    def "default excludes are reset if nothing is defined in settings"() {
        settingsFile << addDefaultExclude(EXCLUDED_FILE_NAME)

        when:
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()

        when:
        excludedFile.text = "changed"
        if (!GradleContextualExecuter.configCache) {
            executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        }
        run "copyTask"
        then:
        skipped(":copyTask")

        when:
        settingsFile.text = ""
        excludedFile.text = "changedAgain"
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        copyOfExcludedFile.exists()
    }

    def "fails when default excludes are changed during the build"() {
        settingsFile << addDefaultExclude(EXCLUDED_FILE_NAME)

        buildFile << """
            copyTask.doFirst {
                ${removeDefaultExclude(EXCLUDED_FILE_NAME)}
            }
            copyTask.doLast {
                ${DirectoryScanner.name}.resetDefaultExcludes()
            }
        """
        List<String> defaultExcludesFromSettings = (DEFAULT_EXCLUDES  + ['**/' + EXCLUDED_FILE_NAME]).toSorted()
        List<String> defaultExcludesInTask = DEFAULT_EXCLUDES.toSorted()

        when:
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        fails "copyTask"

        then:
        failure.assertHasCause "Cannot change default excludes during the build. They were changed from ${defaultExcludesFromSettings} to ${defaultExcludesInTask}. Configure default excludes in the settings script instead."
    }

    @Issue("https://github.com/gradle/gradle/issues/27225")
    def "default excludes are removed properly"() {
        def defaultExclude = '.gitignore'
        def defaultExcludeFile = file("input/$defaultExclude")
        defaultExcludeFile << "some content"

        settingsFile << removeDefaultExclude(defaultExclude)

        when:
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        file("build/output/$defaultExclude").exists()

        when:
        defaultExcludeFile.text = "changed"
        if (!GradleContextualExecuter.configCache) {
            executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        }
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
    }

    def "patterns excluded via settings.fileSystem are used"() {
        file("input/.gitignore") << "some content"

        settingsFile """
            fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')
        """

        when:
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()
        !file("build/output/.gitignore").exists()

        when:
        excludedFile.text = "changed"
        run "copyTask"
        then:
        skipped(":copyTask")
    }

    def "excluding a pattern keeps the built-in default excludes (#description)"() {
        file("input/.gitignore") << "some content"

        settingsFile configuration

        when:
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()
        !file("build/output/.gitignore").exists()

        where:
        description  | configuration
        "block"      | "fileSystem { excludedPatterns.add('**/${EXCLUDED_FILE_NAME}') }"
        "block, set" | "fileSystem { excludedPatterns = ['**/${EXCLUDED_FILE_NAME}'] }"
    }

    def "included patterns of the root settings and of the buildSrc settings switch off built-in default excludes"() {
        file("input/.gitignore").text = "some content"
        file("input/.gitattributes").text = "some content"

        settingsFile """
            fileSystem.includedPatterns.add('**/.gitignore')
        """
        settingsFile "buildSrc/settings.gradle", """
            fileSystem.includedPatterns.add('**/.gitattributes')
        """
        buildFile "buildSrc/build.gradle", ""

        when:
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        file("build/output/.gitignore").exists()
        file("build/output/.gitattributes").exists()

        when:
        file("input/.gitignore").text = "changed"
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        file("build/output/.gitignore").text == "changed"
    }

    def "the patterns are already locked when settingsEvaluated actions run"() {
        initScriptFile "init.gradle", """
            settingsEvaluated { settings ->
                settings.fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')
            }
        """

        when:
        executer.usingInitScript(file("init.gradle"))
        fails "copyTask"
        then:
        failure.assertHasDescription("The value for property 'fileSystem.excludedPatterns' is final and cannot be changed any further.")
    }

    def "an init script can set the patterns in beforeSettings"() {
        file('input/from-settings.txt').text = "from settings"
        initScriptFile "init.gradle", """
            beforeSettings { settings ->
                settings.fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')
            }
        """
        settingsFile """
            fileSystem.excludedPatterns.add('**/from-settings.txt')
        """

        when:
        executer.usingInitScript(file("init.gradle"))
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()
        !outputDir.file('from-settings.txt').exists()
    }

    def "a settings script can replace the patterns that an init script set"() {
        file('input/from-settings.txt').text = "from settings"
        initScriptFile "init.gradle", """
            beforeSettings { settings ->
                settings.fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')
            }
        """
        settingsFile """
            fileSystem.excludedPatterns = ['**/from-settings.txt']
        """

        when:
        executer.usingInitScript(file("init.gradle"))
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        copyOfExcludedFile.exists()
        !outputDir.file('from-settings.txt').exists()
    }

    def "a settings plugin can add patterns that the settings script configures later"() {
        settingsFile """
            pluginManagement {
                includeBuild("build-logic")
            }
            plugins {
                id("my-settings")
            }
            myExcludes.patterns.add('**/${EXCLUDED_FILE_NAME}')
        """
        buildFile "build-logic/build.gradle", """
            plugins {
                id("groovy-gradle-plugin")
            }
        """
        groovyFile "build-logic/src/main/groovy/my-settings.settings.gradle", """
            interface MyExcludes {
                SetProperty<String> getPatterns()
            }
            def extension = extensions.create("myExcludes", MyExcludes)
            fileSystem.excludedPatterns.addAll(extension.patterns)
        """

        when:
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()
    }

    def "a build run by a GradleBuild task takes over the patterns without a deprecation (#outerSettings)"() {
        settingsFile """
            $outerSettings
        """
        buildFile """
            tasks.register("nested", GradleBuild) {
                dir = file("nested")
                tasks = ["copyNested"]
            }
        """
        settingsFile "nested/settings.gradle", "rootProject.name = 'nested'"
        buildFile "nested/build.gradle", """
            tasks.register("copyNested", Copy) {
                from("input")
                into("output")
            }
        """
        file("nested/input/${EXCLUDED_FILE_NAME}").text = "excluded"
        file("nested/input/.gitignore").text = "ignored"

        when:
        run "nested"
        then:
        file("nested/output/${EXCLUDED_FILE_NAME}").exists() == excludedFileCopied
        file("nested/output/.gitignore").exists() == gitignoreCopied

        where:
        outerSettings                                                   | excludedFileCopied | gitignoreCopied
        "fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')"   | false              | false
        "fileSystem.includedPatterns.add('**/.gitignore')"              | true               | true
    }

    def "the patterns of a build that a GradleBuild task runs early apply to the outer build without a deprecation"() {
        settingsFile """
            pluginManagement {
                includeBuild("build-logic")
            }
            plugins {
                id("my-settings")
            }
        """
        buildFile "build-logic/build.gradle", """
            plugins {
                id("groovy-gradle-plugin")
            }
            def nested = tasks.register("nested", GradleBuild) {
                dir = file("nested")
                tasks = ["help"]
            }
            tasks.named("jar") {
                dependsOn(nested)
            }
        """
        groovyFile "build-logic/src/main/groovy/my-settings.settings.gradle", ""
        settingsFile "build-logic/nested/settings.gradle", "fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')"

        when:
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()
    }

    def "legacy DirectoryScanner mutation can clear all default excludes (deprecated)"() {
        // The original andstatus idiom: wipe every default exclude via the deprecated Ant API.
        // Verifies the legacy clear-all path still results in 'include everything', end-to-end.
        given:
        file("input/.gitignore") << "ignored"
        file("input/.git/config") << "gitdir"

        settingsFile """
            ${DirectoryScanner.name}.defaultExcludes.each { ${DirectoryScanner.name}.removeDefaultExclude(it) }
        """

        when:
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        file("build/output/.gitignore").exists()
        file("build/output/.git/config").exists()

        when: "a now-included file changes, the task re-runs"
        file("input/.gitignore").text = "changed"
        if (!GradleContextualExecuter.configCache) {
            // settingsEvaluated re-runs on every non-CC build, so the deprecation re-fires.
            // On a CC hit, settings come from cache and the user's DirectoryScanner mutation is not re-executed.
            executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        }
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        file("build/output/.gitignore").text == "changed"
    }

    def "a DirectoryScanner change in an init script applies when an included build uses settings.fileSystem"() {
        initScriptFile "init.gradle", addDefaultExclude("legacy-excluded.txt")
        file('input/legacy-excluded.txt') << "from legacy API"
        settingsFile """
            pluginManagement {
                includeBuild("build-logic")
            }
            plugins {
                id("my-settings")
            }
        """
        settingsFile "build-logic/settings.gradle", """
            fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')
        """
        buildFile "build-logic/build.gradle", """
            plugins {
                id("groovy-gradle-plugin")
            }
        """
        groovyFile "build-logic/src/main/groovy/my-settings.settings.gradle", ""

        when:
        executer.usingInitScript(file("init.gradle"))
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()
        !outputDir.file('legacy-excluded.txt').exists()
    }

    def "a DirectoryScanner change in the settings of #build applies to the root build"() {
        file("input/.gitignore") << "ignored"
        if (build == "other") {
            settingsFile """
                includeBuild("other")
            """
        }
        settingsFile "$build/settings.gradle", addDefaultExclude() + removeDefaultExclude(".gitignore")
        buildFile "$build/build.gradle", ""

        when:
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()
        outputDir.file(".gitignore").text == "ignored"

        when: "only a file that the change makes visible reruns the task"
        excludedFile.text = "changed"
        expectDirectoryScannerDeprecationWhenSettingsRun()
        run "copyTask"
        then:
        skipped(":copyTask")

        when:
        file("input/.gitignore").text = "changed"
        expectDirectoryScannerDeprecationWhenSettingsRun()
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        outputDir.file(".gitignore").text == "changed"

        where:
        build << ["buildSrc", "other"]
    }

    private void expectDirectoryScannerDeprecationWhenSettingsRun() {
        // With a configuration cache hit, the settings scripts do not run
        if (!GradleContextualExecuter.configCache) {
            executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        }
    }

    @Issue(["https://github.com/gradle/gradle/issues/26600", "https://github.com/gradle/gradle/issues/28802"])
    def "a pattern set created without a service follows a change of the default excludes between builds"() {
        given:
        executer.requireIsolatedDaemons()
        executer.requireDaemon()
        buildFile """
            tasks.register("usePatternSet") {
                def patterns = new PatternSet()
                doLast {
                    def file = [getRelativePath: { new RelativePath(true, "${EXCLUDED_FILE_NAME}") }] as FileTreeElement
                    println("matches: " + patterns.asSpec.isSatisfiedBy(file))
                }
            }
        """

        when:
        run "usePatternSet"
        then:
        outputContains("matches: true")

        when:
        settingsFile addDefaultExclude()
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "usePatternSet"
        then:
        outputContains("matches: false")
    }

    def "a settings script can use a pattern set created without a service after it changed the DirectoryScanner"() {
        given:
        settingsFile addDefaultExclude()
        settingsFile """
            def file = [getRelativePath: { new RelativePath(true, "${EXCLUDED_FILE_NAME}") }] as FileTreeElement
            println("matches: " + new PatternSet().asSpec.isSatisfiedBy(file))
        """

        when:
        executer.expectDocumentedDeprecationWarning(DIRECTORY_SCANNER_DEPRECATION)
        run "help"
        then:
        outputContains("matches: false")
    }

    private static String addDefaultExclude(String excludedFileName = EXCLUDED_FILE_NAME) {
        """
            ${DirectoryScanner.name}.addDefaultExclude('**/${ excludedFileName}')
        """
    }

    private static String removeDefaultExclude(String defaultExcludedFileName) {
        """
            ${DirectoryScanner.name}.removeDefaultExclude('**/${defaultExcludedFileName}')
        """
    }
}
