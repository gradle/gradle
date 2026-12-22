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
import spock.lang.Issue

class DefaultExcludesIntegrationTest extends AbstractIntegrationSpec{

    private static final EXCLUDED_FILE_NAME = "my-excluded-file.txt"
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

    def "default excludes are reset if nothing is defined in settings"() {
        settingsFile """
            fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')
        """

        when:
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        !copyOfExcludedFile.exists()

        when:
        settingsFile.text = ""
        excludedFile.text = "changed"
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        copyOfExcludedFile.exists()
    }

    def "a DirectoryScanner change in a settings script has no effect"() {
        file("input/.gitignore").text = "ignored"
        settingsFile """
            ${DirectoryScanner.name}.addDefaultExclude('**/${EXCLUDED_FILE_NAME}')
            ${DirectoryScanner.name}.removeDefaultExclude('**/.gitignore')
        """
        buildFile """
            // DirectoryScanner is static, so undo the change for later builds in this process
            copyTask.doLast {
                ${DirectoryScanner.name}.resetDefaultExcludes()
            }
        """

        when:
        run "copyTask"
        then:
        executedAndNotSkipped(":copyTask")
        copyOfExcludedFile.exists()
        !outputDir.file(".gitignore").exists()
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

    @Issue("https://github.com/gradle/gradle/issues/27225")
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

    def "a build run by a GradleBuild task takes over the patterns (#outerSettings)"() {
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

    def "the patterns of a build that a GradleBuild task runs early apply to the outer build"() {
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
        settingsFile """
            fileSystem.excludedPatterns.add('**/${EXCLUDED_FILE_NAME}')
        """
        run "usePatternSet"
        then:
        outputContains("matches: false")
    }
}
