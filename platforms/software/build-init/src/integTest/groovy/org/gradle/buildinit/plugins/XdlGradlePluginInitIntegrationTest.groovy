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

package org.gradle.buildinit.plugins

import org.gradle.test.fixtures.archive.JarTestFixture
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.JdkVersionTestPreconditions
import spock.lang.Issue

import static org.hamcrest.CoreMatchers.containsString

class XdlGradlePluginInitIntegrationTest extends AbstractInitIntegrationSpec {

    @Override
    String subprojectName() { null }

    def "generates a declarative plugin project with a Java reaction"() {
        when:
        run('init', '--type', 'java-gradle-plugin', '--dsl', 'xdl', '--project-name', 'demo')

        then:
        outputContains("XDL is an experimental feature.")
        pluginProjectFilesGenerated("src/main/java/com/example/greeting/GreetingReaction.java")

        when:
        run('build')

        then:
        pluginJarBuilt()
    }

    @Requires(
        value = JdkVersionTestPreconditions.KotlinSupportedJdk,
        reason = "The Kotlin compiler falls back to its highest known JVM target on a newer JDK, which the Kotlin plugin then rejects as inconsistent with javac's"
    )
    def "generates a declarative plugin project with a Kotlin reaction"() {
        when:
        run('init', '--type', 'kotlin-gradle-plugin', '--dsl', 'xdl', '--project-name', 'demo')

        then:
        outputContains("XDL is an experimental feature.")
        pluginProjectFilesGenerated("src/main/kotlin/com/example/greeting/GreetingReaction.kt")

        when:
        run('build')

        then:
        pluginJarBuilt()
    }

    def "fails without changing the files of an existing #type project when run again with --overwrite"() {
        given:
        run('init', '--type', type, '--dsl', 'xdl', '--project-name', 'demo')
        def firstRun = pluginProjectFiles(reaction).collectEntries { [it, targetDir.file(it).text] }

        when:
        // init always runs with empty settings, so the generated settings.gradle.xdl is not evaluated.
        // The root build.gradle.xdl is evaluated anyway and fails without XDL settings, so no file is written.
        fails('init', '--type', type, '--dsl', 'xdl', '--project-name', 'demo', '--overwrite')

        then:
        failure.assertThatCause(containsString("a build.gradle.xdl requires the build's settings to be a settings.gradle.xdl"))
        firstRun.each { path, text ->
            assert targetDir.file(path).text == text
        }

        where:
        type                   | reaction
        "java-gradle-plugin"   | "src/main/java/com/example/greeting/GreetingReaction.java"
        "kotlin-gradle-plugin" | "src/main/kotlin/com/example/greeting/GreetingReaction.kt"
    }

    def "rejects a package name"() {
        when:
        fails('init', '--type', 'java-gradle-plugin', '--dsl', 'xdl', '--package', 'org.acme')

        then:
        failure.assertHasCause("Package name is not supported for 'java-gradle-plugin' build type.")
    }

    @Issue("https://github.com/gradle/gradle/issues/40298")
    def "rejects a Java version"() {
        when:
        fails('init', '--type', 'java-gradle-plugin', '--dsl', 'xdl', '--java-version', '17')

        then:
        failure.assertHasCause("Java version is not supported for 'java-gradle-plugin' build type with the 'xdl' DSL.")
    }

    private static List<String> pluginProjectFiles(String reaction) {
        [
            "settings.gradle.xdl",
            "build.gradle.xdl",
            "src/main/xdl/demo-plugin.xdls",
            "src/main/xdl/com.example.greeting.xdl",
            reaction,
        ]
    }

    private void pluginProjectFilesGenerated(String reaction) {
        pluginProjectFiles(reaction).each { targetDir.file(it).assertIsFile() }
        targetDir.file("src/test").assertDoesNotExist()
        targetDir.file("src/functionalTest").assertDoesNotExist()
        assertWrapperGenerated()
    }

    private void pluginJarBuilt() {
        def jar = new JarTestFixture(targetDir.file("build/libs/demo.jar"))
        jar.assertContainsFile("META-INF/gradle-plugins/com.example.greeting.properties")
        jar.assertContainsFile("com/example/greeting/GreetingReaction.class")
    }
}
