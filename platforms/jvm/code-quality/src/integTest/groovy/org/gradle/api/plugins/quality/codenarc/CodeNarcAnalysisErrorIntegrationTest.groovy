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

package org.gradle.api.plugins.quality.codenarc

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.AvailableJavaHomes
import org.gradle.integtests.fixtures.jvm.JavaToolchainFixture
import org.junit.Assume
import spock.lang.Issue

/**
 * CodeNarc logs the source files it cannot analyze. The {@code CodeNarc} task fails on them,
 * because Gradle sets {@code failOnError} on the CodeNarc Ant task.
 */
@Issue("https://github.com/gradle/gradle/issues/40302")
class CodeNarcAnalysisErrorIntegrationTest extends AbstractIntegrationSpec implements JavaToolchainFixture {

    def setup() {
        file("config/codenarc/codenarc.xml") << """
            <ruleset xmlns="http://codenarc.org/ruleset/1.0">
                <rule class="org.codenarc.rule.enhanced.MissingOverrideAnnotationRule"/>
                <rule class="org.codenarc.rule.basic.EmptyMethodRule"/>
            </ruleset>
        """
        buildFile """
            plugins {
                id 'groovy'
                id 'codenarc'
            }

            ${mavenCentralRepository()}

            dependencies {
                implementation localGroovy()
            }

            codenarc {
                reportFormat = 'console'
            }
        """
    }

    def "fails when a source file does not parse"() {
        given:
        unparsableScript()

        when:
        fails("codenarcScripts")

        then:
        outputContains("Compilation failed for [SourceFile[")
        failure.assertHasDescription("Execution failed for task ':codenarcScripts'")
        failure.assertHasCause("CodeNarc could not analyze 1 source file(s). See the errors that CodeNarc logged above.")
    }

    def "fails when a source file does not parse even if failures are ignored"() {
        given:
        unparsableScript()
        buildFile """
            codenarc {
                ignoreFailures = true
            }
        """

        when:
        fails("codenarcScripts")

        then:
        failure.assertHasCause("CodeNarc could not analyze 1 source file(s). See the errors that CodeNarc logged above.")
    }

    def "fails when analyzing a source file throws"() {
        // The Groovy that CodeNarc 3.5.0-groovy-4.0 depends on, 4.0.7, cannot read class files of Java 21 (major version 65).
        // CodeNarc catches the error per file and leaves the file out of the results.
        def jdk21 = AvailableJavaHomes.jdk21
        Assume.assumeNotNull(jdk21)
        withInstallations(jdk21)

        given:
        buildFile """
            java {
                toolchain {
                    languageVersion = JavaLanguageVersion.of(21)
                }
            }

            codenarc {
                // An older version, so the test uses a Groovy that cannot read Java 21 class files
                toolVersion = '3.5.0-groovy-4.0'
            }

            tasks.named('codenarcMain') {
                compilationClasspath = sourceSets.main.compileClasspath + sourceSets.main.output
            }
        """
        groovyFile "src/main/groovy/Name.groovy", """
            class Name {
                String value = 'world'
            }
        """
        groovyFile "src/main/groovy/Greeting.groovy", """
            class Greeting {
                Name name = new Name()

                String toString() { "hello \${name.value}" }
            }
        """

        when:
        // CodeNarc logs the stack trace of the error to standard error
        executer.withStackTraceChecksDisabled()
        fails("codenarcMain")

        then:
        outputContains("Error processing file: 'Greeting.groovy'")
        outputContains("Unsupported class file major version 65")
        failure.assertHasDescription("Execution failed for task ':codenarcMain'")
        failure.assertHasCause("CodeNarc could not analyze 1 source file(s). See the errors that CodeNarc logged above.")
    }

    def "passes when a source file does not parse with a CodeNarc version that cannot fail on errors"() {
        // CodeNarc 1.5 added failOnError. CodeNarc 1.4 depends on Groovy 2.3, which does not run on recent JDKs.
        def jdk11 = AvailableJavaHomes.jdk11
        Assume.assumeNotNull(jdk11)
        withInstallations(jdk11)

        given:
        unparsableScript()
        buildFile """
            java {
                toolchain {
                    languageVersion = JavaLanguageVersion.of(11)
                }
            }

            codenarc {
                toolVersion = '1.4'
            }
        """

        when:
        succeeds("codenarcScripts")

        then:
        outputContains("Compilation failed for [SourceFile[")
        outputContains("Summary: TotalFiles=1 FilesWithViolations=0 P1=0 P2=0 P3=0")
    }

    private void unparsableScript() {
        buildFile """
            tasks.register('codenarcScripts', CodeNarc) {
                source = fileTree('scripts')
            }
        """
        // The closing brace of the class is missing on purpose
        groovyFile "scripts/broken.groovy", """
            class Broken {
                void empty() { }
        """
    }
}
