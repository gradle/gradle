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
import org.gradle.initialization.StartParameterBuildOptions
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "output is redirected by the command-line client")
class AgentModeReportsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile << "rootProject.name = 'root'"
    }

    def "lists a failed test task on standard output with its JUnit XML results"() {
        given:
        javaProjectWithJUnit()
        failingTest()

        when:
        fails("test", "--agent")

        then:
        stdoutSummary().reports == [
            [name: "Test", task: ":test", failed: true, formats: [junitXml: "build/test-results/test"]]
        ]
        fileSummary().reports == [
            [name: "Test", task: ":test", failed: true, formats: [html: "build/reports/tests/test", junitXml: "build/test-results/test"]]
        ]
    }

    def "lists a test task that passed only in the summary file"() {
        given:
        javaProjectWithJUnit()
        passingTest()

        when:
        succeeds("test", "--agent")

        then:
        !stdoutSummary().containsKey("reports")
        fileSummary().reports == [
            [name: "Test", task: ":test", failed: false, formats: [html: "build/reports/tests/test", junitXml: "build/test-results/test"]]
        ]
    }

    def "lists a test task that is up to date in the summary file"() {
        given:
        javaProjectWithJUnit()
        passingTest()
        succeeds("test", "--agent")

        when:
        succeeds("test", "--agent")

        then:
        !stdoutSummary().containsKey("reports")
        fileSummary().reports*.task == [":test"]
        fileSummary().reports[0].failed == false
    }

    def "lists only the failed one of two test tasks on standard output"() {
        given:
        settingsFile << "\ninclude('a', 'b')"
        file("a/build.gradle") << javaProjectWithJUnitScript()
        file("b/build.gradle") << javaProjectWithJUnitScript()
        passingTest("a")
        failingTest("b")

        when:
        fails("test", "--continue", "--agent")

        then:
        stdoutSummary().reports == [
            [name: "Test", task: ":b:test", failed: true, formats: [junitXml: "b/build/test-results/test"]]
        ]
        fileSummary().reports*.task == [":a:test", ":b:test"]
        fileSummary().reports*.failed == [false, true]
    }

    def "leaves out a report format that is not enabled"() {
        given:
        javaProjectWithJUnit()
        buildFile << """
            tasks.named("test") {
                reports.html.required = false
            }
        """
        failingTest()

        when:
        fails("test", "--agent")

        then:
        fileSummary().reports == [
            [name: "Test", task: ":test", failed: true, formats: [junitXml: "build/test-results/test"]]
        ]
    }

    def "leaves out the reports of a task that failed before it wrote them"() {
        given:
        javaProjectWithJUnit()
        passingTest()
        buildFile << """
            tasks.named("test") {
                doFirst {
                    throw new RuntimeException("broken before the tests ran")
                }
            }
        """

        when:
        fails("test", "--agent")

        then:
        stdoutSummary().failures.size() == 1
        !stdoutSummary().containsKey("reports")
        !fileSummary().containsKey("reports")
    }

    def "lists the reports of a task in an included build with the task path in the build tree"() {
        given:
        settingsFile << "\nincludeBuild('included')"
        file("included/settings.gradle") << "rootProject.name = 'included'"
        file("included/build.gradle") << javaProjectWithJUnitScript()
        failingTest("included")

        when:
        fails(":included:test", "--agent")

        then:
        stdoutSummary().reports == [
            [name: "Test", task: ":included:test", failed: true, formats: [junitXml: "included/build/test-results/test"]]
        ]
    }

    def "lists the problems report when there are problems"() {
        given:
        deprecatedTask()

        when:
        succeeds("deprecated", "--agent")

        then:
        stdoutSummary().reports == [
            [name: "Problems", failed: false, formats: [json: "build/reports/problems/problems-report.json"]]
        ]
        fileSummary().reports == [
            [name: "Problems", failed: false, formats: [html: "build/reports/problems/problems-report.html", json: "build/reports/problems/problems-report.json"]]
        ]
    }

    def "marks the problems report as failed when a problem failed the build"() {
        given:
        deprecatedTask()
        executer.noDeprecationChecks().withWarningMode(null)

        when:
        fails("deprecated", "--agent", "--warning-mode=fail")

        then:
        stdoutSummary().reports == [
            [name: "Problems", failed: true, formats: [json: "build/reports/problems/problems-report.json"]]
        ]
    }

    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "the configuration cache executers fail the build on the first configuration cache problem")
    def "lists the configuration cache report when it has problems in warn mode"() {
        given:
        projectAtExecutionTask()

        when:
        succeeds("useProject", "--agent", "--configuration-cache", "--configuration-cache-problems=warn", "-Dorg.gradle.configuration-cache.max-problems=10")

        then:
        def report = configurationCacheReport(stdoutSummary(), ["json"])
        report.failed == false
        file(report.formats.json as String).isFile()

        and:
        def reportInFile = configurationCacheReport(fileSummary(), ["html", "json"])
        file(reportInFile.formats.html as String).isFile()
        reportInFile.formats.json == report.formats.json
    }

    def "marks the configuration cache report as failed when its problems failed the build"() {
        given:
        projectAtExecutionTask()

        when:
        fails("useProject", "--agent", "--configuration-cache", "--configuration-cache-problems=fail")

        then:
        def report = configurationCacheReport(stdoutSummary(), ["json"])
        report.failed == true
        file(report.formats.json as String).isFile()
    }

    def "does not mark the configuration cache report as failed for a problem of a task that is not compatible"() {
        given:
        buildFile << """
            tasks.register("useProject") {
                notCompatibleWithConfigurationCache("uses the project at execution time")
                doLast {
                    println(project.name)
                }
            }
        """

        when:
        succeeds("useProject", "--agent", "--configuration-cache")

        then:
        configurationCacheReport(stdoutSummary(), ["json"]).failed == false
    }

    def "lists the configuration cache report only in the summary file when its problems are not shown on the console"() {
        given:
        buildFile << """
            tasks.register("useProject") {
                org.gradle.api.internal.ConfigurationCacheDegradation.requireDegradation(it, "uses the project at execution time")
                doLast {
                    println(project.name)
                }
            }
        """

        when:
        succeeds("useProject", "--agent", "--configuration-cache")

        then:
        stdoutSummary().reports == null || stdoutSummary().reports.every { it.name != "Configuration Cache" }
        configurationCacheReport(fileSummary(), ["html", "json"]).failed == false
    }

    def "does not mark the configuration cache report as failed when isolated projects problems are ignored"() {
        given:
        createDirs("a", "b")
        settingsFile << "\ninclude('a', 'b')"
        buildFile << """
            allprojects {
                plugins.apply('java-library')
            }
        """

        when:
        succeeds(
            "help",
            "--agent",
            "-D${StartParameterBuildOptions.IsolatedProjectsOption.PROPERTY_NAME}=true",
            "-D${StartParameterBuildOptions.IsolatedProjectsDangerouslyIgnoreProblemsOption.PROPERTY_NAME}=true"
        )

        then:
        configurationCacheReport(stdoutSummary(), ["json"]).failed == false
    }

    def "writes no reports when the build wrote none"() {
        given:
        buildFile << """
            tasks.register("nothing") {
                doLast { }
            }
        """

        when:
        succeeds("nothing", "--agent")

        then:
        !stdoutSummary().containsKey("reports")
        !fileSummary().containsKey("reports")
    }

    private void javaProjectWithJUnit() {
        buildFile << javaProjectWithJUnitScript()
    }

    private String javaProjectWithJUnitScript() {
        return """
            apply plugin: 'java'
            ${mavenCentralRepository()}
            dependencies {
                testImplementation 'junit:junit:4.13.2'
            }
        """
    }

    private void passingTest(String projectDir = ".") {
        file("${projectDir}/src/test/java/PassingTest.java") << """
            public class PassingTest {
                @org.junit.Test public void passes() {}
            }
        """
    }

    private void failingTest(String projectDir = ".") {
        file("${projectDir}/src/test/java/FailingTest.java") << """
            public class FailingTest {
                @org.junit.Test public void fails() { org.junit.Assert.fail("broken"); }
            }
        """
    }

    private void deprecatedTask() {
        buildFile << """
            tasks.register("deprecated") {
                doLast {
                    org.gradle.internal.deprecation.DeprecationLogger.deprecate("Something").willBeRemovedInGradle10().undocumented().nagUser()
                }
            }
        """
    }

    private void projectAtExecutionTask() {
        buildFile << """
            tasks.register("useProject") {
                doLast {
                    println(project.name)
                }
            }
        """
    }

    /**
     * Returns the only configuration cache report entry. Its directory has a hash in its name and depends on the executer, so only the file names are checked.
     */
    private static Map<String, Object> configurationCacheReport(Map<String, Object> summary, List<String> formatNames) {
        def reports = summary.reports.findAll { it.name == "Configuration Cache" }
        assert reports.size() == 1
        def report = reports[0] as Map<String, Object>
        assert report.keySet().toList() == ["name", "failed", "formats"]
        def formats = report.formats as Map<String, String>
        assert formats.keySet().toList() == formatNames
        formats.each { formatName, path ->
            assert path.endsWith("/configuration-cache-report.$formatName")
        }
        return report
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
