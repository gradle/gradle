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

package org.gradle.api.plugins

import org.gradle.api.JavaVersion
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.AvailableJavaHomes
import org.gradle.integtests.fixtures.jvm.JavaToolchainFixture
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.InstalledJdkTestPreconditions
import spock.lang.Issue

@Issue("https://github.com/gradle/gradle/issues/39116")
class JavaBasePluginJavaCompileIntegrationTest extends AbstractIntegrationSpec implements JavaToolchainFixture {
    def setup() {
        file('src/Hello.java') << """
            public class Hello {
            }
        """

        executer.withToolchainDetectionEnabled()
    }

    @Requires(InstalledJdkTestPreconditions.JavaHomeWithDifferentVersionAvailable)
    def "custom JavaCompile task defaults to java toolchain when java-base plugin is applied"() {
        def differentVersionMetadata = AvailableJavaHomes.getJvmInstallationMetadata(AvailableJavaHomes.differentVersion)
        assert differentVersionMetadata.languageVersion != JavaVersion.current()

        given:
        buildFile << """
            plugins {
                id 'java-base'
            }

            java {
                toolchain {
                    languageVersion = JavaLanguageVersion.of(${differentVersionMetadata.languageVersion.majorVersion})
                }
            }

            ${customCompileTask()}
        """

        when:
        def result = withInstallations(differentVersionMetadata).run("customCompile")

        then:
        compilerVersionFrom(result.groupedOutput.task(":customCompile").output) == differentVersionMetadata.languageVersion
    }

    @Requires(InstalledJdkTestPreconditions.JavaHomeWithDifferentVersionAvailable)
    def "custom JavaCompile task uses explicit java compiler over java toolchain"() {
        def differentVersionMetadata = AvailableJavaHomes.getJvmInstallationMetadata(AvailableJavaHomes.differentVersion)
        assert differentVersionMetadata.languageVersion != JavaVersion.current()

        given:
        buildFile << """
            plugins {
                id 'java-base'
            }

            java {
                toolchain {
                    languageVersion = JavaLanguageVersion.of(${differentVersionMetadata.languageVersion.majorVersion})
                }
            }

            ${customCompileTask("""
                javaCompiler = javaToolchains.compilerFor {
                    languageVersion = JavaLanguageVersion.of(${JavaVersion.current().majorVersion})
                }
            """)}
        """

        when:
        def result = withInstallations(differentVersionMetadata).run("customCompile")

        then:
        compilerVersionFrom(result.groupedOutput.task(":customCompile").output) == JavaVersion.current()
    }

    def "custom JavaCompile task defaults to current java when java-base plugin is applied but toolchain is not set"() {
        given:
        buildFile << """
            plugins {
                id 'java-base'
            }

            ${customCompileTask()}
        """

        when:
        def result = run("customCompile")

        then:
        compilerVersionFrom(result.groupedOutput.task(":customCompile").output) == JavaVersion.current()
    }

    def "custom JavaCompile task defaults to current java when java-base plugin is not applied"() {
        given:
        buildFile << customCompileTask("""
            sourceCompatibility = "${JavaVersion.current().majorVersion}"
            targetCompatibility = "${JavaVersion.current().majorVersion}"
        """)

        when:
        def result = run("customCompile")

        then:
        compilerVersionFrom(result.groupedOutput.task(":customCompile").output) == JavaVersion.current()
    }

    private static String customCompileTask(String extraConfiguration = "") {
        return """
            tasks.register("customCompile", JavaCompile) {
                source = fileTree(dir: "src", include: "**/*.java")
                classpath = files()
                destinationDirectory = layout.buildDirectory.dir("custom-classes")
                doFirst {
                    println "compiler version: " + javaCompiler.get().metadata.languageVersion.asInt()
                }
                ${extraConfiguration}
            }
        """
    }

    private JavaVersion compilerVersionFrom(String output) {
        def versionString = output.split("compiler version: ")[1].trim().split("\\s")[0]
        return JavaVersion.toVersion(versionString)
    }
}
