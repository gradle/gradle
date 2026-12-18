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
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "output is redirected by the command-line client")
class AgentModeTestCountsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile << "rootProject.name = 'root'"
    }

    def "counts the tests that passed, failed and were skipped"() {
        given:
        buildFile << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["a=passed", "b=passed", "c=passed", "d=failed", "e=skipped", "f=skipped"]
            }
        """

        when:
        fails("customTest", "--agent")

        then:
        testCounts() == [passed: 3, failed: 1, skipped: 2]
    }

    def "counts the tests of a JUnit test task as the console does"() {
        given:
        javaProjectWithJUnit()
        file("src/test/java/SomeTest.java") << """
            import org.junit.*;

            public class SomeTest {
                @Test public void passes() {}
                @Test public void alsoPasses() {}
                @Test public void fails() { Assert.fail("broken"); }
                @Test @Ignore public void ignored() {}
                @Test public void assumptionFails() { Assume.assumeTrue(false); }
            }
        """

        when:
        fails("test", "--agent")

        then:
        testCounts() == [passed: 2, failed: 1, skipped: 2]
        consoleTestCounts() == "5 tests completed, 1 failed, 2 skipped"
    }

    def "counts a failure of a test class as one failed test, as the console does"() {
        given:
        javaProjectWithJUnit()
        file("src/test/java/SomeTest.java") << """
            import org.junit.*;

            public class SomeTest {
                @BeforeClass public static void broken() { throw new RuntimeException("broken"); }
                @Test public void first() {}
                @Test public void second() {}
            }
        """

        when:
        fails("test", "--agent")

        then:
        testCounts() == [passed: 0, failed: 1, skipped: 0]
        consoleTestCounts() == "1 test completed, 1 failed"
    }

    def "adds up the tests of several test tasks in several projects"() {
        given:
        settingsFile << "\ninclude('a', 'b')"
        file("a/build.gradle") << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["a1=passed", "a2=skipped"]
            }
        """
        file("b/build.gradle") << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["b1=passed", "b2=passed"]
            }
            tasks.register("otherTest", CustomTest) {
                tests = ["b3=passed"]
            }
        """

        when:
        succeeds("customTest", "otherTest", "--agent")

        then:
        testCounts() == [passed: 4, failed: 0, skipped: 1]
    }

    def "counts no tests for a test task that is up to date"() {
        given:
        buildFile << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["a=passed", "b=passed"]
            }
        """

        when:
        succeeds("customTest", "--agent")

        then:
        testCounts() == [passed: 2, failed: 0, skipped: 0]

        when:
        succeeds("customTest", "--agent")

        then:
        stdoutSummary().aggregates.tasks == [executed: 0, avoided: 1, failed: 0]
        testCounts() == [passed: 0, failed: 0, skipped: 0]
    }

    def "writes test counts of zero when #description"() {
        given:
        buildFile << script

        when:
        succeeds(task, "--agent")

        then:
        testCounts() == [passed: 0, failed: 0, skipped: 0]

        where:
        description                       | script                                                       | task
        "the build has no test tasks"     | "tasks.register('hello') { doLast {} }"                      | "hello"
        "the test task has no tests"      | "apply plugin: 'java'"                                       | "test"
        "the test task reports no tests"  | "${customTestTask()}\ntasks.register('customTest', CustomTest)" | "customTest"
    }

    def "writes test counts of zero when the build fails before any test runs"() {
        given:
        buildFile << """
            notAMethod()
        """

        when:
        fails("help", "--agent")

        then:
        testCounts() == [passed: 0, failed: 0, skipped: 0]
    }

    def "does not count a failed group of tests as a failed test"() {
        given:
        buildFile << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["a=passed"]
                groupFails = true
            }
        """

        when:
        fails("customTest", "--agent")

        then:
        stdoutSummary().aggregates.tasks.failed == 1
        testCounts() == [passed: 1, failed: 0, skipped: 0]
    }

    def "counts each run of a test that is run again"() {
        given:
        buildFile << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["flaky=failed", "flaky=passed"]
                groupFails = false
            }
        """

        when:
        succeeds("customTest", "--agent")

        then:
        testCounts() == [passed: 1, failed: 1, skipped: 0]
    }

    def "counts the tests of buildSrc and of an included build"() {
        given:
        file("buildSrc/build.gradle") << """
            ${customTestTask()}
            def customTest = tasks.register("customTest", CustomTest) {
                tests = ["fromBuildSrc=passed"]
            }
            tasks.named("jar") {
                dependsOn(customTest)
            }
        """
        settingsFile << "\nincludeBuild('included')"
        file("included/settings.gradle") << "rootProject.name = 'included'"
        file("included/build.gradle") << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["fromIncluded1=passed", "fromIncluded2=skipped"]
            }
        """
        buildFile << """
            ${customTestTask()}
            tasks.register("customTest", CustomTest) {
                tests = ["fromRoot=failed"]
            }
        """

        when:
        fails("customTest", ":included:customTest", "--continue", "--agent")

        then:
        testCounts() == [passed: 2, failed: 1, skipped: 1]
    }

    /**
     * A test task that reports the given tests with the public test event reporter API. Each entry of `tests` is `<name>=<passed|failed|skipped>`.
     * By default, the group of tests fails when a test fails.
     */
    private static String customTestTask() {
        return """
            abstract class CustomTest extends DefaultTask {
                @Input
                abstract ListProperty<String> getTests()

                @Input
                abstract Property<Boolean> getGroupFails()

                @OutputDirectory
                abstract DirectoryProperty getResultsDirectory()

                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                CustomTest() {
                    tests.convention([])
                    groupFails.convention(tests.map { entries -> entries.any { it.endsWith("=failed") } })
                    resultsDirectory.convention(project.layout.buildDirectory.dir("custom-tests/" + name))
                }

                @TaskAction
                void run() {
                    try (def group = testEventReporterFactory.createTestEventReporter(name, resultsDirectory.dir("binary").get(), resultsDirectory.dir("html").get())) {
                        group.started(java.time.Instant.now())
                        tests.get().each { entry ->
                            def (testName, result) = entry.split("=")
                            try (def test = group.reportTest(testName, testName)) {
                                test.started(java.time.Instant.now())
                                if (result == "passed") {
                                    test.succeeded(java.time.Instant.now())
                                } else if (result == "failed") {
                                    test.failed(java.time.Instant.now(), "broken")
                                } else {
                                    test.skipped(java.time.Instant.now())
                                }
                            }
                        }
                        if (groupFails.get()) {
                            group.failed(java.time.Instant.now())
                        } else {
                            group.succeeded(java.time.Instant.now())
                        }
                    }
                }
            }
        """
    }

    private void javaProjectWithJUnit() {
        buildFile << """
            apply plugin: 'java'
            ${mavenCentralRepository()}
            dependencies {
                testImplementation 'junit:junit:4.13.2'
            }
        """
    }

    /**
     * Returns the test counts from the summary line, after checking that the summary file has the same aggregates.
     */
    private Map<String, Object> testCounts() {
        def aggregates = stdoutSummary().aggregates
        assert fileSummary().aggregates == aggregates
        return aggregates.tests
    }

    /**
     * Returns the "tests completed" line that the console wrote to the log file.
     */
    private String consoleTestCounts() {
        def lines = logFile().text.readLines().findAll { it ==~ /\d+ tests? completed.*/ }
        assert lines.size() == 1
        return lines[0]
    }

    private TestFile logFile() {
        return file(stdoutSummary().log_file)
    }

    private Map<String, Object> stdoutSummary() {
        def lines = output.readLines()
        assert lines.size() == 2
        def summary = parseJson(lines[1])
        assert summary.type == "summary"
        return summary
    }

    private Map<String, Object> fileSummary() {
        return parseJson(file(stdoutSummary().summary_file).text)
    }

    private static Map<String, Object> parseJson(String json) {
        return new JsonSlurper().parseText(json) as Map<String, Object>
    }
}
