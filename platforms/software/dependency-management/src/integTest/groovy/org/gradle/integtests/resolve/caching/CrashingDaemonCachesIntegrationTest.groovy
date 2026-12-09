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

package org.gradle.integtests.resolve.caching

import org.gradle.integtests.fixtures.AbstractHttpDependencyResolutionTest
import org.gradle.integtests.fixtures.daemon.DaemonLogsAnalyzer
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "halts the daemon JVM")
class CrashingDaemonCachesIntegrationTest extends AbstractHttpDependencyResolutionTest {

    private static final List<String> DAMAGE_MESSAGES = ["is damaged", "damaged beyond repair", "could not be read"]
    private static final String[] TASKS = [":a:jar", ":b:jar", ":b:generate"]

    def setup() {
        requireOwnGradleUserHomeDir("caches must start empty and only see this test's builds")
        executer.requireDaemon()
        executer.requireIsolatedDaemons()

        mavenHttpRepo.module("org.test", "lib", "1.0").publish().allowAll()

        settingsFile << """
            rootProject.name = "crashing"
            include("a", "b")
        """
        buildFile << """
            import org.gradle.api.services.BuildServiceParameters

            abstract class Crasher implements BuildService<BuildServiceParameters.None>, AutoCloseable {
                void close() {
                    if (System.getProperty("haltIn") == "service-close") {
                        Runtime.runtime.halt(1)
                    }
                }
            }
            def crasher = gradle.sharedServices.registerIfAbsent("crasher", Crasher) {}

            tasks.register("crash") {
                dependsOn(":b:jar", ":b:generate")
                usesService(crasher)
                doLast {
                    crasher.get()
                    if (System.getProperty("haltIn") == "task-action") {
                        Runtime.runtime.halt(1)
                    }
                }
            }
        """
        file("a/build.gradle") << """
            plugins { id("java-library") }
        """
        file("a/src/main/java/a/A.java") << "package a; public class A {}"
        file("b/build.gradle") << """
            plugins { id("java") }
            repositories { maven { url = "${mavenHttpRepo.uri}" } }
            configurations { tool }
            dependencies {
                implementation(project(":a"))
                tool("org.test:lib:1.0")
            }

            abstract class Generate extends DefaultTask {
                @InputFile abstract RegularFileProperty getInput()
                @InputFiles abstract ConfigurableFileCollection getTool()
                @OutputFile abstract RegularFileProperty getOutput()

                @TaskAction
                void generate() {
                    output.get().asFile.text = input.get().asFile.text + tool.files*.name.sort()
                }
            }
            tasks.register("generate", Generate) {
                input = file("input.txt")
                tool.from(configurations.tool)
                output = layout.buildDirectory.file("generated.txt")
            }
        """
        changeInputs("initial")
    }

    def "caches survive the daemon halting #haltIn"() {
        given:
        succeeds(TASKS)

        when:
        def crashOutputs = (1..3).collect { iteration ->
            changeInputs("crash-${iteration}")
            def crashed = executer.withTasks("crash")
                .withArgument("-DhaltIn=${haltIn}")
                .withStackTraceChecksDisabled()
                .start()
                .waitForFailure()
            assert crashed.error.contains("Gradle build daemon disappeared unexpectedly")
            assert crashed.output.contains("> Task :b:generate")
            crashed.output + crashed.error
        }
        succeeds(TASKS)
        def finalOutput = output + errorOutput

        then:
        def daemonLogs = new DaemonLogsAnalyzer(executer.daemonBaseDir).daemons*.log
        def texts = crashOutputs + [finalOutput] + daemonLogs
        DAMAGE_MESSAGES.each { message ->
            assert texts.every { !it.contains(message) }: "Found '$message'"
        }
        reportUncleanlyClosedCaches(texts)

        when:
        succeeds(TASKS)

        then:
        result.assertAllTasksSkipped()

        where:
        haltIn << ["task-action", "service-close"]
    }

    private void changeInputs(String value) {
        file("b/input.txt").text = value
        file("b/src/main/java/b/B.java").text = "package b; public class B { String value = \"${value}\"; a.A a; }"
    }

    private static void reportUncleanlyClosedCaches(List<String> texts) {
        def invalidations = texts.collectMany { text ->
            text.readLines().findAll { it.contains("as it was not closed cleanly") }
        }
        println("Caches invalidated as not closed cleanly: ${invalidations.size()}")
        invalidations.each { println("  $it") }
    }
}
