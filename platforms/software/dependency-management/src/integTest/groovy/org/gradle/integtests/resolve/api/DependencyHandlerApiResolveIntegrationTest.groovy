/*
 * Copyright 2018 the original author or authors.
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

package org.gradle.integtests.resolve.api

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.ExecutionResult
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import org.gradle.util.GradleVersion

class DependencyHandlerApiResolveIntegrationTest extends AbstractIntegrationSpec {
    public static final String GRADLE_TEST_KIT_JAR_BASE_NAME = 'gradle-test-kit-'

    def setup() {
        buildFile << """
            apply plugin: 'java'

            def libsDir = file("\$buildDir/libs")
            task resolveLibs(type: Copy) {
                from configurations.testCompileClasspath
                into libsDir
            }

            task verifyTestKitJars {
                dependsOn tasks.resolveLibs
            }
        """

        file('src/test/java/com/gradle/example/MyTest.java') << javaClassReferencingTestKit()
    }

    def "gradleTestKit dependency API adds test-kit classes and can compile against them"() {
        given:
        buildFile << """
            dependencies {
                testImplementation gradleTestKit()
            }

            tasks.verifyTestKitJars {
                doLast {
                    def jarFiles = libsDir.listFiles()
                    def testKitFunctionalJar = jarFiles.find { it.name.startsWith('$GRADLE_TEST_KIT_JAR_BASE_NAME') }
                    assert testKitFunctionalJar

                    def jar = new java.util.jar.JarFile(testKitFunctionalJar)
                    def classFiles
                    try {
                        classFiles = jar.entries().collect {
                            it.name.startsWith('org/gradle/testkit') && it.name.endsWith('.class')
                        }
                    } finally {
                        jar.close()
                    }

                    assert !classFiles.empty
                }
            }
        """

        when:
        ExecutionResult result = succeeds('verifyTestKitJars', 'compileTestJava')

        then:
        result.assertTaskExecuted(':compileTestJava')
    }

    def "gradleApi dependency API does not include test-kit JAR"() {
        when:
        buildFile << """
            dependencies {
                testImplementation gradleApi()
            }
            tasks.verifyTestKitJars {
                doLast {
                    def jarFiles = libsDir.listFiles()
                    def testKitFunctionalJar = jarFiles.find { it.name.startsWith('$GRADLE_TEST_KIT_JAR_BASE_NAME') }
                    assert !testKitFunctionalJar
                }
            }
        """

        then:
        succeeds('verifyTestKitJars')
    }

    def "gradleApi dependency API cannot compile class that relies on test-kit JAR"() {
        given:
        buildFile << """
            dependencies {
                testImplementation gradleApi()
            }
        """

        when:
        ExecutionResult result = fails('compileTestJava')

        then:
        result.assertTaskExecuted(':compileTestJava')
        result.assertHasErrorOutput('package org.gradle.testkit.runner does not exist')
    }

    @Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "Uses a different classpath when embedded")
    def "artifact metadata is available for files added by dependency declarations"() {
        given:
        buildFile << """
            configurations { a; b; c }
            dependencies {
                a gradleApi()
                b gradleTestKit()
                c localGroovy()
            }
            task showArtifacts {
                def filesA = configurations.a
                def idsA = configurations.a.incoming.artifacts.resolvedArtifacts.map { it.id }
                def filesB = configurations.b
                def idsB = configurations.b.incoming.artifacts.resolvedArtifacts.map { it.id }
                def filesC = configurations.c
                def idsC = configurations.c.incoming.artifacts.resolvedArtifacts.map { it.id }
                doLast {
                    println "gradleApi() files: " + filesA.collect { it.name }
                    println "gradleApi() ids: " + idsA.get()
                    println "gradleTestKit() files: " + filesB.collect { it.name }
                    println "gradleTestKit() ids: " + idsB.get()
                    println "localGroovy() files: " + filesC.collect { it.name }
                    println "localGroovy() ids: " + idsC.get()
                }
            }
"""

        when:
        succeeds("showArtifacts")

        then:
        def gradleVersion = GradleVersion.current().version
        def gradleBaseVersion = GradleVersion.current().baseVersion.version
        def groovyVersion = GroovySystem.version
        def kotlinVersion = getGradleKotlinVersion()
        def javaParserVersion = "3.28.2"
        def groovyModules = ["groovy-${groovyVersion}.jar", "groovy-ant-${groovyVersion}.jar", "groovy-astbuilder-${groovyVersion}.jar", "groovy-datetime-${groovyVersion}.jar", "groovy-dateutil-${groovyVersion}.jar", "groovy-groovydoc-${groovyVersion}.jar", "groovy-json-${groovyVersion}.jar", "groovy-nio-${groovyVersion}.jar", "groovy-templates-${groovyVersion}.jar", "groovy-xml-${groovyVersion}.jar", "javaparser-core-${javaParserVersion}.jar"]
        def gradleApiArtifacts = ["gradle-api-${gradleVersion}.jar"] + groovyModules + ["kotlin-reflect-${kotlinVersion}.jar", "kotlin-stdlib-${kotlinVersion}.jar", "gradle-installation-beacon-${gradleBaseVersion}.jar"]

        assertResolvedArtifacts("gradleApi() files: ", gradleApiArtifacts)
        assertResolvedArtifacts("gradleApi() ids: ", gradleApiArtifacts.collect { "$it (Gradle API)" })
        assertResolvedArtifacts("gradleTestKit() files: ", ["gradle-test-kit-${gradleVersion}.jar"] + gradleApiArtifacts)
        assertResolvedArtifacts("gradleTestKit() ids: ", ["gradle-test-kit-${gradleVersion}.jar (Gradle TestKit)"] + gradleApiArtifacts.collect { "$it (Gradle TestKit)" })
        assertResolvedArtifacts("localGroovy() files: ", groovyModules)
        assertResolvedArtifacts("localGroovy() ids: ", groovyModules.collect { "$it (Local Groovy)" })
    }

    private void assertResolvedArtifacts(String prefix, Collection<?> expected) {
        def line = output.readLines().find { it.startsWith(prefix) }
        assert line != null: "No output line starting with '${prefix}'"
        def list = line.substring(prefix.length()).trim()
        assert list.startsWith("[") && list.endsWith("]"): "Unexpected list format: ${list}"
        def actual = list[1..-2].split(", ").findAll { !it.isEmpty() }.toSet()
        def expectedSet = expected*.toString().toSet()
        assert actual == expectedSet: "Artifacts for '${prefix}' differ:\n  missing:    ${(expectedSet - actual).sort()}\n  unexpected: ${(actual - expectedSet).sort()}"
    }

    private static String getGradleKotlinVersion() {
        def props = new Properties()
        def resource = DependencyHandlerApiResolveIntegrationTest.getResource("/gradle-kotlin-dsl-versions.properties")
        props.load(new StringReader(resource.text))
        return props.kotlin
    }

    private static String javaClassReferencingTestKit() {
        """package com.gradle.example;

           import org.gradle.testkit.runner.GradleRunner;

           public class MyTest {}
        """
    }
}
