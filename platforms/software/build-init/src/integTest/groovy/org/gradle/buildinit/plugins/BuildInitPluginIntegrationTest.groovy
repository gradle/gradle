/*
 * Copyright 2013 the original author or authors.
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
package org.gradle.buildinit.plugins

import org.gradle.api.JavaVersion
import org.gradle.buildinit.plugins.fixtures.ScriptDslFixture
import org.gradle.buildinit.plugins.internal.BuildScriptBuilder
import org.gradle.buildinit.plugins.internal.modifiers.BuildInitDsl
import org.gradle.util.GradleVersion
import org.gradle.util.internal.TextUtil
import org.hamcrest.Matcher
import spock.lang.Issue

import static org.gradle.buildinit.plugins.internal.modifiers.BuildInitDsl.GROOVY
import static org.gradle.buildinit.plugins.internal.modifiers.BuildInitDsl.KOTLIN
import static org.gradle.internal.deprecation.Documentation.userManual
import static org.hamcrest.CoreMatchers.allOf
import static org.hamcrest.CoreMatchers.containsString
import static org.hamcrest.CoreMatchers.not

class BuildInitPluginIntegrationTest extends AbstractInitIntegrationSpec {

    @Override
    String subprojectName() { 'app' }

    @SuppressWarnings('GroovyAssignabilityCheck')
    def "init must be only task requested #args"() {
        given:
        enableProblemsApiCheck()

        when:
        fails(args)

        then:
        failureDescriptionContains("Executing other tasks along with the 'init' task is not allowed. The 'init' task must be run by itself.")
        failure.assertHasResolution("Remove all other tasks from the command line when running init.")
        receivedProblem.fqid == 'Gradle:Invocation:Exclusive task run with other tasks'

        where:
        args << [
            ["init", "tasks"],
            ["help", "init"]
        ]
    }

    @SuppressWarnings('GroovyAssignabilityCheck')
    def "init can be run with arguments #args"() {
        expect:
        succeeds(args)

        where:
        args << [
            ["init", "--type", "java-application"],
            ["help", "--task", "init"]
        ]
    }

    @SuppressWarnings('GroovyAssignabilityCheck')
    def "init can be run with arguments #args and built afterwards"() {
        when:
        succeeds("init", "--type", "java-library", "--project-name", "example", "--split-project", "--package", "org.example.gradleinit", "--dsl", "kotlin", "--java-version", JavaVersion.current().majorVersion)

        then:
        succeeds 'build'
    }

    def "init shows up on tasks overview "() {
        given:
        targetDir.file("settings.gradle").touch()

        when:
        run 'tasks'

        then:
        outputContains "init - Initializes a new Gradle build."
    }

    def "creates a simple project with #scriptDsl build scripts when no pom file present and no type specified"() {
        given:
        useTestDirectoryThatIsNotEmbeddedInAnotherBuild()
        def dslFixture = ScriptDslFixture.of(scriptDsl, targetDir, null)

        when:
        runInitWith scriptDsl

        then:
        commonFilesGenerated(scriptDsl, dslFixture)

        and:
        dslFixture.buildFile.assertContents(
            allOf(
                containsString("This is a general purpose Gradle build"),
                containsString(documentationRegistry.getSampleForMessage())
            )
        )

        expect:
        succeeds 'properties'

        where:
        scriptDsl << ScriptDslFixture.SCRIPT_DSLS
    }

    def "creates a simple project with #scriptDsl build scripts when no pom file present and no type specified which uses @Incubating APIs"() {
        given:
        useTestDirectoryThatIsNotEmbeddedInAnotherBuild()
        def dslFixture = ScriptDslFixture.of(scriptDsl, targetDir, null)

        when:
        runInitWith scriptDsl, '--incubating'

        then:
        commonFilesGenerated(scriptDsl, dslFixture)

        and:
        dslFixture.buildFile.assertContents(
            allOf(
                containsString("This is a general purpose Gradle build"),
                containsString(documentationRegistry.getSampleForMessage()),
                containsString(BuildScriptBuilder.getIncubatingApisWarning())))

        expect:
        succeeds 'properties'

        where:
        scriptDsl << ScriptDslFixture.SCRIPT_DSLS
    }

    def "#targetScriptDsl build file generation is skipped when #existingScriptDsl build file already exists"() {
        given:
        def existingDslFixture = rootProjectDslFixtureFor(existingScriptDsl as BuildInitDsl)
        def targetDslFixture = dslFixtureFor(targetScriptDsl as BuildInitDsl)

        and:
        existingDslFixture.buildFile.createFile()

        when:
        initFailsWith targetScriptDsl as BuildInitDsl

        then:
        result.assertTasksScheduled(":init")
        result.assertHasErrorOutput("Aborting build initialization due to existing files in the project directory: '${existingDslFixture.rootDir.toPath()}'.")

        and:
        !targetDslFixture.settingsFile.exists()
        targetDslFixture.assertWrapperFilesNotGenerated()

        where:
        [existingScriptDsl, targetScriptDsl] << ScriptDslFixture.scriptDslCombinationsFor(2)
    }

    def "#targetScriptDsl build file generation is skipped when #existingScriptDsl settings file already exists"() {
        given:
        def existingDslFixture = dslFixtureFor(existingScriptDsl as BuildInitDsl)
        def targetDslFixture = dslFixtureFor(targetScriptDsl as BuildInitDsl)

        and:
        existingDslFixture.settingsFile.createFile()

        when:
        initFailsWith targetScriptDsl as BuildInitDsl

        then:
        result.assertTasksScheduled(":init")
        result.assertHasErrorOutput("Aborting build initialization due to existing files in the project directory: '${existingDslFixture.rootDir.toPath()}'.")

        and:
        !targetDslFixture.buildFile.exists()
        targetDslFixture.assertWrapperFilesNotGenerated()

        where:
        [existingScriptDsl, targetScriptDsl] << ScriptDslFixture.scriptDslCombinationsFor(2)
    }

    def "#targetScriptDsl build file generation is skipped when custom #existingScriptDsl build file exists"() {
        given:
        def existingDslFixture = dslFixtureFor(existingScriptDsl as BuildInitDsl)
        def targetDslFixture = dslFixtureFor(targetScriptDsl as BuildInitDsl)

        and:
        existingDslFixture.scriptFile("build").createFile()

        when:
        initFailsWith targetScriptDsl as BuildInitDsl

        then:
        result.assertTasksScheduled(":init")
        result.assertHasErrorOutput("Aborting build initialization due to existing files in the project directory: '${existingDslFixture.rootDir.toPath()}'.")

        and:
        !targetDslFixture.buildFile.exists()
        !targetDslFixture.settingsFile.exists()
        targetDslFixture.assertWrapperFilesNotGenerated()

        where:
        [existingScriptDsl, targetScriptDsl] << ScriptDslFixture.scriptDslCombinationsFor(2)
    }

    def "pom conversion to kotlin build scripts is triggered when pom and no gradle file found"() {
        given:
        pom()

        when:
        run('init')

        then:
        pomValuesUsed(rootProjectDslFixtureFor(KOTLIN))
    }

    def "pom conversion to #scriptDsl build scripts not triggered when build type is specified"() {
        given:
        pom()

        when:
        succeeds('init', '--type', 'java-application', '--dsl', scriptDsl.id, '--overwrite')

        then:
        pomValuesNotUsed(dslFixtureFor(scriptDsl))

        where:
        scriptDsl << ScriptDslFixture.SCRIPT_DSLS
    }

    @Issue("https://github.com/gradle/gradle/issues/31966")
    @Issue("https://github.com/gradle/gradle/issues/18875")
    def "pom conversion to #scriptDsl including dependency with exclusions propagates exclusions"() {
        given:
        targetDir.file("pom.xml").write("""
            <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
            xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
                <modelVersion>4.0.0</modelVersion>
                <groupId>util</groupId>
                <artifactId>util</artifactId>
                <version>2.5</version>
                <packaging>jar</packaging>
                <dependencies>
                    <dependency>
                        <groupId>org.example</groupId>
                        <artifactId>example-lib</artifactId>
                        <version>1.0</version>
                        <exclusions>
                            <exclusion>
                                <groupId>org.unwanted</groupId>
                                <artifactId>unwanted-lib</artifactId>
                            </exclusion>
                            <exclusion>
                                <groupId>org.other.bad.lib</groupId>
                                <artifactId>dangerous-lib</artifactId>
                            </exclusion>
                        </exclusions>
                    </dependency>
                </dependencies>
            </project>
        """.trim())

        when:
        succeeds('init', '--dsl', scriptDsl.id, '--overwrite')

        then:
        def buildFile = rootProjectDslFixtureFor(scriptDsl).buildFile
        buildFile.assertContents(containsString(TextUtil.toPlatformLineSeparators("""
dependencies {
    api(libs.org.example.example.lib) {
        // TODO: This exclude was sourced from a POM exclusion and is NOT exactly equivalent, see: https://docs.gradle.org/${GradleVersion.current().version}/userguide/build_init_plugin.html#sec:pom_maven_conversion
        $unWantedLibExclude

        // TODO: This exclude was sourced from a POM exclusion and is NOT exactly equivalent, see: https://docs.gradle.org/${GradleVersion.current().version}/userguide/build_init_plugin.html#sec:pom_maven_conversion
        $dangerousLibExclude
    }
}""")))

        where:
        scriptDsl | unWantedLibExclude                                                      | dangerousLibExclude
        GROOVY    | "exclude(group: 'org.unwanted', module: 'unwanted-lib')"                | "exclude(group: 'org.other.bad.lib', module: 'dangerous-lib')"
        KOTLIN    | 'exclude(mapOf("group" to "org.unwanted", "module" to "unwanted-lib"))' | 'exclude(mapOf("group" to "org.other.bad.lib", "module" to "dangerous-lib"))'
    }

    def "proper links"() {

        when:
        succeeds('init', '--type', 'java-application', '--dsl', GROOVY.toString().toLowerCase())

        then:

        targetDir.file("settings.gradle").assertContents(containsString(userManual("multi_project_builds").getUrl()))
    }

    def "gives decent error message when triggered with unknown init-type"() {
        when:
        fails('init', '--type', 'some-unknown-library')

        then:
        failure.assertHasCause("""The requested build type 'some-unknown-library' is not supported. Supported types:
  - 'basic'
  - 'cpp-application'
  - 'cpp-library'
  - 'groovy-application'
  - 'groovy-gradle-plugin'
  - 'groovy-library'
  - 'java-application'
  - 'java-gradle-plugin'
  - 'java-library'
  - 'kotlin-application'
  - 'kotlin-gradle-plugin'
  - 'kotlin-library'
  - 'pom'
  - 'scala-application'
  - 'scala-library'""")
    }

    def "gives decent error message when triggered with unknown dsl"() {
        when:
        fails('init', '--dsl', 'some-unknown-dsl')

        then:
        failure.assertHasCause("""The requested build script DSL 'some-unknown-dsl' is not supported. Supported DSLs:
  - 'kotlin'
  - 'groovy'
  - 'xdl'""")
    }

    def "gives decent error message when XDL is not supported by specific type"() {
        when:
        fails('init', '--type', type, '--dsl', 'xdl')

        then:
        failure.assertHasCause("The requested DSL 'xdl' is not supported for '$type' build type")

        where:
        type << ['java-application', 'kotlin-library', 'groovy-gradle-plugin', 'cpp-application', 'swift-library', 'pom']
    }

    def "gives decent error message when using unknown test framework"() {
        when:
        fails('init', '--type', 'basic', '--test-framework', 'fake')

        then:
        failure.assertHasCause("""The requested test framework 'fake' is not supported for 'basic' build type. Supported frameworks:
  - 'none'""")
    }

    def "gives decent error message when test framework is not supported by specific type"() {
        when:
        fails('init', '--type', 'basic', '--test-framework', 'spock')

        then:
        failure.assertHasCause("""The requested test framework 'spock' is not supported for 'basic' build type. Supported frameworks:
  - 'none'""")
    }

    def "gives decent error message when project name option is not supported by specific type"() {
        when:
        fails('init', '--type', 'pom', '--project-name', 'thing')

        then:
        failure.assertHasCause("Project name is not supported for 'pom' build type.")
    }

    def "gives decent error message when package name option is not supported by specific type"() {
        when:
        fails('init', '--type', 'basic', '--package', 'thing')

        then:
        failure.assertHasCause("Package name is not supported for 'basic' build type.")
    }

    @Issue("https://github.com/gradle/gradle/issues/40298")
    def "gives decent error message when Java version option is not supported by #type"() {
        when:
        fails('init', '--type', type, '--java-version', '17')

        then:
        failure.assertHasCause("Java version is not supported for '$type' build type.")

        where:
        type << ['basic', 'cpp-application', 'swift-library']
    }

    @Issue("https://github.com/gradle/gradle/issues/40298")
    def "generates a Java toolchain for #type with #scriptDsl build scripts"() {
        when:
        run('init', '--type', type, '--dsl', scriptDsl.id, '--java-version', '21')

        then:
        targetDir.file("plugin/${scriptDsl.fileNameFor('build')}").text.contains("languageVersion = JavaLanguageVersion.of(21)")
        targetDir.file(scriptDsl.fileNameFor('settings')).text.contains("org.gradle.toolchains.foojay-resolver-convention")

        where:
        [type, scriptDsl] << [['java-gradle-plugin', 'kotlin-gradle-plugin', 'groovy-gradle-plugin'], ScriptDslFixture.SCRIPT_DSLS].combinations()
    }

    @Issue("https://github.com/gradle/gradle/issues/40298")
    def "gives decent error message when Java version is too low for #type"() {
        when:
        fails('init', '--type', type, '--java-version', '16')

        then:
        failure.assertHasCause("Target Java version: '16' is not a supported target version. It must be equal to or greater than 17")

        where:
        type << ['java-gradle-plugin', 'kotlin-gradle-plugin', 'groovy-gradle-plugin']
    }

    @Issue("https://github.com/gradle/gradle/issues/40298")
    def "targets Java 17 by default for #type"() {
        when:
        run('init', '--type', type, '--dsl', 'kotlin')

        then:
        targetDir.file("plugin/build.gradle.kts").text.contains("languageVersion = JavaLanguageVersion.of(17)")

        where:
        type << ['java-gradle-plugin', 'kotlin-gradle-plugin', 'groovy-gradle-plugin']
    }

    def "displays all build types and modifiers in help command output"() {
        when:
        targetDir.file("settings.gradle").touch()
        run('help', '--task', 'init')

        then:
        outputContains("""Options
     --comments     Include clarifying comments in files.

     --no-comments     Disables option --comments.

     --dsl     Set the build script DSL to be used in generated scripts.
               Available values are:
                    groovy
                    kotlin
                    xdl

     --incubating     Allow the generated build to use new features and APIs.

     --no-incubating     Disables option --incubating.

     --insecure-protocol     How to handle insecure URLs used for Maven Repositories.
                             Available values are:
                                  ALLOW
                                  FAIL
                                  UPGRADE
                                  WARN

     --into     Set the directory where the project is generated.

     --java-version     Provides java version to use in the project.

     --overwrite     Allow existing files in the build directory to be overwritten?

     --no-overwrite     Disables option --overwrite.

     --package     Set the package for source files.

     --project-name     Set the project name.

     --split-project     Split functionality across multiple subprojects?

     --no-split-project     Disables option --split-project.

     --test-framework     Set the test framework to be used.
                          Available values are:
                               cpptest
                               junit
                               junit-jupiter
                               kotlintest
                               scalatest
                               spock
                               testng
                               xctest

     --type     Set the type of project to generate.
                Available values are:
                     basic
                     cpp-application
                     cpp-library
                     groovy-application
                     groovy-gradle-plugin
                     groovy-library
                     java-application
                     java-gradle-plugin
                     java-library
                     kotlin-application
                     kotlin-gradle-plugin
                     kotlin-library
                     pom
                     scala-application
                     scala-library
                     swift-application
                     swift-library

     --use-defaults     Use default values for options not configured explicitly

     --no-use-defaults     Disables option --use-defaults.

     --rerun     Causes the task to be re-run even if up-to-date.

Description""") // include the next header to make sure all options are listed
    }

    def "can initialize in a directory that is under another build's root directory"() {
        when:
        containerDir.file("settings.gradle") << "rootProject.name = 'root'"

        then:
        succeeds "init"
        targetDir.file("settings.gradle.kts").assertIsFile()
        targetDir.file("build.gradle.kts").assertIsFile()
    }

    def "fails when initializing in a project directory of another build that contains a build script"() {
        when:
        containerDir.file("settings.gradle") << """
            rootProject.name = 'root'
            include('${targetDir.name}')
        """
        targetDir.file("build.gradle") << """
            // empty
        """

        then:
        fails "init"
        failure.assertHasCause("Aborting build initialization due to existing files in the project directory: '${targetDir.path}'")
        targetDir.assertContainsDescendants("build.gradle")
    }

    def "fails when initializing in a directory that contains a working settings file"() {
        when:
        targetDir.file("settings.gradle") << """
            // empty
        """

        then:
        fails "init"
        failure.assertHasCause("Aborting build initialization due to existing files in the project directory: '${targetDir.path}'")
        targetDir.assertContainsDescendants("settings.gradle")
    }

    def "fails when initializing in a directory that contains an invalid settings file"() {
        when:
        targetDir.file("settings.gradle") << """
            nonsense
        """

        then:
        fails "init"
        failure.assertHasCause("Aborting build initialization due to existing files in the project directory: '${targetDir.path}'")
        targetDir.assertContainsDescendants("settings.gradle")
    }

    def "can create build in user home directory"() {
        when:
        useTestDirectoryThatIsNotEmbeddedInAnotherBuild()
        def dotGradleDir = targetDir.file('.gradle')
        dotGradleDir.mkdirs()
        def gradlePropertiesFile = dotGradleDir.file("gradle.properties").touch()
        gradlePropertiesFile << """
            foo=bar
        """
        def snapshot = gradlePropertiesFile.snapshot()
        executer.withGradleUserHomeDir(dotGradleDir)
        executer.withArguments("--project-cache-dir", dotGradleDir.path)

        then:
        succeeds "init", '--overwrite'
        targetDir.file("gradlew").assertIsFile()
        targetDir.file("settings.gradle.kts").assertIsFile()
        targetDir.file("build.gradle.kts").assertIsFile()
        targetDir.file(".gradle/gradle.properties").assertHasNotChangedSince(snapshot)
    }

    def "can create build in user home directory when user home directory has custom name"() {
        when:
        useTestDirectoryThatIsNotEmbeddedInAnotherBuild()
        def dotGradleDir = targetDir.file('.guh')
        dotGradleDir.mkdirs()
        executer.withGradleUserHomeDir(dotGradleDir)

        then:
        succeeds "init", '--overwrite'
        targetDir.file("gradlew").assertIsFile()
        targetDir.file("settings.gradle.kts").assertIsFile()
        targetDir.file("build.gradle.kts").assertIsFile()
    }

    def "can specify a different project directory"() {
        when:
        succeeds "init", "--into=./other-dir"

        then:
        targetDir.file("other-dir/settings.gradle.kts").isFile()
    }

    private static pomValuesUsed(ScriptDslFixture dslFixture) {
        dslFixture.buildFile.assertContents(containsPomGroup(dslFixture))
        dslFixture.buildFile.assertContents(containsPomVersion(dslFixture))
        dslFixture.settingsFile.assertContents(containsPomArtifactId(dslFixture))
    }

    private static pomValuesNotUsed(ScriptDslFixture dslFixture) {
        dslFixture.buildFile.assertContents(not(containsPomGroup(dslFixture)))
        dslFixture.buildFile.assertContents(not(containsPomVersion(dslFixture)))
        dslFixture.settingsFile.assertContents(not(containsPomArtifactId(dslFixture)))
    }

    private static Matcher<String> containsPomGroup(ScriptDslFixture dslFixture) {
        dslFixture.containsStringAssignment('group', 'util')
    }

    private static Matcher<String> containsPomVersion(ScriptDslFixture dslFixture) {
        dslFixture.containsStringAssignment('version', '2.5')
    }

    private static Matcher<String> containsPomArtifactId(ScriptDslFixture dslFixture) {
        dslFixture.containsStringAssignment('rootProject.name', 'util')
    }
}
