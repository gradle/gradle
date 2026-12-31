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

package org.gradle.launcher

import groovy.json.JsonSlurper
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

/**
 * Failures copied from other integration tests, run with agent mode.
 * The failures in the summary must be the same as the "Where" and "What went wrong" blocks on the console.
 */
@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "output is redirected by the command-line client")
class AgentModeFailuresIntegrationTest extends AbstractIntegrationSpec {

    // From BuildScriptErrorIntegrationTest
    def "build script throws an exception"() {
        given:
        settingsFile << "rootProject.name = 'ProjectError'"
        buildFile << """
    createTakk('do-stuff')
"""

        expect:
        agentFailuresMatchConsole("build script throws an exception", "help")
    }

    // From BuildScriptErrorIntegrationTest
    def "build script does not compile"() {
        given:
        settingsFile << "rootProject.name = 'ProjectError'"
        buildFile << """
    // a comment
    import org.gradle.unknown.Unknown
    new Unknown()
"""

        expect:
        agentFailuresMatchConsole("build script does not compile", "help")
    }

    // From BuildScriptErrorIntegrationTest
    def "nested build script fails"() {
        given:
        settingsFile << """
rootProject.name = 'ProjectError'
include 'child'
"""
        buildFile << """
    evaluationDependsOn 'child'
    task t
"""
        file("child/build.gradle") << """
    def broken = { ->
        throw new RuntimeException('failure')
    }
    broken()
"""

        expect:
        agentFailuresMatchConsole("nested build script fails", "help")
    }

    // From JavaCompileProblemsIntegrationTest
    def "Java compilation fails with #errorCount errors"() {
        given:
        buildFile << """
            plugins {
                id 'java'
            }

            tasks {
                compileJava {
                    options.compilerArgs += ["-Xlint:all"]
                }
            }
        """
        def source = new StringBuilder("import java.util.List;\n\npublic class Foo {\n\n")
        (1..errorCount).each { i ->
            source << """\
public void error${i}() {
    // Missing semicolon will trigger an error
    String s = "Hello, World!"
}
"""
        }
        source << "\n}"
        file("src/main/java/Foo.java").text = source

        expect:
        agentFailuresMatchConsole("Java compilation fails with $errorCount errors", "compileJava")

        where:
        errorCount << [2, 50]
    }

    // From ResolutionFailureHandlerIntegrationTest
    def "dependency resolution fails with conflicting version constraints"() {
        given:
        settingsKotlinFile << """
            rootProject.name = "example"
        """
        buildKotlinFile << """
            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            configurations {
                dependencyScope("deps")

                resolvable("resolveMe") {
                    extendsFrom(configurations.getByName("deps"))
                }
            }

            dependencies {
                add("deps", "org.apache.httpcomponents:httpclient")
                constraints {
                    add("deps", "org.apache.httpcomponents:httpclient") {
                        version {
                            strictly("4.5.3")
                        }
                    }
                    add("deps", "org.apache.httpcomponents:httpclient") {
                        version {
                            strictly("4.1.0")
                        }
                    }
                }
            }

            ${forceConsumerResolution()}
        """

        expect:
        agentFailuresMatchConsole("conflicting version constraints", "forceResolution")
    }

    // From ResolutionFailureHandlerIntegrationTest
    def "dependency resolution fails with no matching graph variants"() {
        given:
        settingsKotlinFile << """
            rootProject.name = "example"
        """
        buildKotlinFile << """
            plugins {
                id("base")
            }

            val color = Attribute.of("color", String::class.java)

            configurations {
                getByName("default") {
                    attributes.attribute(color, "blue")
                }

                dependencyScope("defaultDependencies")

                resolvable("resolveMe") {
                    extendsFrom(configurations.getByName("defaultDependencies"))
                    attributes.attribute(color, "green")
                }
            }

            dependencies {
                add("defaultDependencies", project(":"))
            }

            ${forceConsumerResolution()}
        """

        expect:
        agentFailuresMatchConsole("no matching graph variants", "forceResolution")
    }

    // From AbstractJUnitTestFailureIntegrationTest
    def "tests fail"() {
        given:
        buildFile << """
            plugins {
                id 'java'
            }
            ${mavenCentralRepository()}
            dependencies {
                testImplementation 'junit:junit:4.13.2'
            }
            test {
                useJUnit()
            }
        """
        ["BrokenAfter": "@After", "BrokenBefore": "@Before"].each { className, annotation ->
            file("src/test/java/org/gradle/${className}.java") << """
                package org.gradle;

                import org.junit.*;
                import static org.junit.Assert.*;

                public class ${className} {
                    ${annotation}
                    public void broken() {
                        fail("failed");
                    }

                    @Test
                    public void ok() {
                    }
                }
            """.stripIndent()
        }
        file("src/test/java/org/gradle/BrokenTest.java") << """
            package org.gradle;

            import org.junit.*;
            import static org.junit.Assert.*;

            public class BrokenTest {
                @Test
                public void failure() {
                    fail("failed");
                }

                @Test
                public void broken() {
                    throw new IllegalStateException("html: <> cdata: ]]>");
                }
            }
        """.stripIndent()

        expect:
        agentFailuresMatchConsole("tests fail", "test")
    }

    // From ConfigurationCacheProblemReportingIntegrationTest
    def "configuration cache problems"() {
        given:
        buildFile << """
            class BrokenTaskType extends DefaultTask {
                @Internal final prop = project
                @Internal final anotherProp = project.configurations
            }

            task problems {
                inputs.property 'brokenProperty', project
                inputs.property 'otherBrokenProperty', project
            }

            task moreProblems(type: BrokenTaskType)

            task ok

            task all {
                dependsOn 'problems', 'moreProblems', 'ok'
            }
        """

        expect:
        agentFailuresMatchConsole("configuration cache problems", "all", "--configuration-cache")
    }

    // From ContinueIntegrationTest, with a second failing task
    def "several tasks fail with --continue"() {
        given:
        buildFile """
            def failing = tasks.register("failTask") {
                doFirst {
                    throw new RuntimeException("failTask failed")
                }
            }

            tasks.register("alsoFailTask") {
                doFirst {
                    throw new RuntimeException("alsoFailTask failed")
                }
            }

            tasks.register("successTask") {
                mustRunAfter failing
                doFirst {
                    println("successTask success")
                }
            }
        """

        expect:
        agentFailuresMatchConsole("several tasks fail with --continue", ":failTask", ":alsoFailTask", ":successTask", "--continue")
    }

    // From BuildFailureIntegrationTest
    def "exception misbehaves"() {
        given:
        // When running in-process, the NPE propagates out of the test fixtures
        executer.requireIsolatedDaemons()
        executer.requireDaemon()

        buildFile << """
class BadException extends Exception {
   String getMessage() {
     throw new NullPointerException()
   }
}

throw new BadException()
"""

        expect:
        agentFailuresMatchConsole("exception misbehaves", "help")
    }

    /**
     * Runs the build without and with agent mode, and checks that the failures in the summary file are the blocks that the console shows.
     */
    private boolean agentFailuresMatchConsole(String scenario, String... args) {
        executer.withStackTraceChecksDisabled()
        fails(args)
        def consoleFailures = consoleFailures(result.error)
        assert !consoleFailures.empty
        if (consoleFailures.size() > 1) {
            failure.assertHasFailures(consoleFailures.size())
        }

        executer.withStackTraceChecksDisabled()
        fails((args.toList() + "--agent") as String[])
        def summaryLine = parseJson(output.readLines()[1])
        def fileFailures = parseJson(file(summaryLine.summary_file).text).failures

        // The two builds can run tasks in parallel, so several failures can come in a different order
        assert fileFailures.sort(false) { it.toString() } == consoleFailures.sort(false) { it.toString() }
        fileFailures.each { failure ->
            assert !(failure.what =~ /(?m)^\s+at \S+\(.*\)$/)
        }

        def stdoutFailures = summaryLine.failures
        assert stdoutFailures*.where == fileFailures*.where
        [stdoutFailures, fileFailures].transpose().each { stdoutFailure, fileFailure ->
            if (stdoutFailure.what_truncated) {
                assertCutFrom(stdoutFailure.what, fileFailure.what)
            } else {
                assert stdoutFailure == fileFailure
            }
        }

        fileFailures.eachWithIndex { failure, i ->
            def lines = failure.what.readLines()
            println("Agent failure measurement | $scenario | entry ${i + 1} | ${lines.size()} lines | longest line ${lines*.length().max()} characters")
        }
        return true
    }

    /**
     * Checks that the cut text is the start and the end of the full text, with a line between them that gives the number of lines left out.
     */
    private static void assertCutFrom(String cut, String full) {
        def cutLines = cut.readLines()
        def fullLines = full.readLines()
        def markerIndex = cutLines.findIndexOf { it ==~ /\.\.\. \(\d+ lines? not shown\)/ }
        assert markerIndex > 0
        def first = cutLines.take(markerIndex)
        def last = cutLines.drop(markerIndex + 1)
        assert !last.empty
        assert fullLines.take(first.size()) == first
        assert fullLines.takeRight(last.size()) == last
        def leftOut = fullLines.size() - first.size() - last.size()
        assert cutLines[markerIndex] == "... ($leftOut ${leftOut == 1 ? "line" : "lines"} not shown)"
    }

    /**
     * Returns the "Where" and "What went wrong" blocks of the console output, as summary entries.
     */
    private static List<Map<String, String>> consoleFailures(String consoleOutput) {
        def lines = consoleOutput.readLines()
        def failures = []
        String where = null
        lines.eachWithIndex { line, i ->
            if (line == "* Where:" || line == "* What went wrong:") {
                def block = lines.drop(i + 1).takeWhile { !it.startsWith("* ") && !it.startsWith("=====") && it != "BUILD FAILED" && !it.startsWith("BUILD FAILED ") }
                while (!block.empty && block.last().empty) {
                    block = block.dropRight(1)
                }
                def text = block.join("\n")
                if (line == "* Where:") {
                    where = text
                } else {
                    failures << (where == null ? [what: text] : [where: where, what: text])
                    where = null
                }
            }
        }
        return failures
    }

    private static String forceConsumerResolution() {
        return """
            abstract class ForceResolution : DefaultTask() {
                @get:InputFiles
                abstract val resolvedFiles: ConfigurableFileCollection
            }

            tasks.register<ForceResolution>("forceResolution") {
                resolvedFiles.from(configurations.getByName("resolveMe"))
                doLast {
                    resolvedFiles.forEach { println(it) }
                }
            }
        """
    }

    private static Map<String, Object> parseJson(String json) {
        return new JsonSlurper().parseText(json) as Map<String, Object>
    }
}
