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
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "output is redirected by the command-line client")
class AgentModeProblemCountsIntegrationTest extends AbstractIntegrationSpec {

    def "counts problems that do not fail the build as warnings"() {
        given:
        buildFile << """
            ${reportProblemsTask()}
            tasks.register("reportProblems", ReportProblems) {
                warnings = ["deprecatedOption", "slowInput"]
            }
        """

        when:
        succeeds("reportProblems", "--agent")

        then:
        problemCounts() == [failures: 0, warnings: 2]
    }

    def "counts a problem that fails the build as a failure"() {
        given:
        buildFile << """
            ${reportProblemsTask()}
            tasks.register("reportProblems", ReportProblems) {
                warnings = ["minorIssue"]
                failure = "brokenInput"
            }
        """

        when:
        fails("reportProblems", "--agent")

        then:
        problemCounts() == [failures: 1, warnings: 1]
        stdoutSummary().outcome == "FAILED"
        stdoutSummary().failures.size() == 1
    }

    def "counts a problem that a task reports several times once"() {
        given:
        buildFile << """
            ${reportProblemsTask()}
            tasks.register("reportProblems", ReportProblems) {
                warnings = ["sameIssue", "sameIssue", "sameIssue"]
            }
        """

        when:
        succeeds("reportProblems", "--agent")

        then:
        problemCounts() == [failures: 0, warnings: 1]
    }

    def "counts a problem that several tasks report once for each task"() {
        given:
        buildFile << """
            ${reportProblemsTask()}
            tasks.register("reportProblems", ReportProblems) {
                warnings = ["sameIssue"]
            }
            tasks.register("reportMoreProblems", ReportProblems) {
                warnings = ["sameIssue"]
            }
        """

        when:
        succeeds("reportProblems", "reportMoreProblems", "--agent")

        then:
        problemCounts() == [failures: 0, warnings: 2]
    }

    def "counts a deprecation as a warning"() {
        given:
        deprecatedTask()
        executer.noDeprecationChecks()

        when:
        succeeds("deprecated", "--agent")

        then:
        problemCounts() == [failures: 0, warnings: 1]
    }

    def "counts a deprecation when agent mode does not show warnings"() {
        given:
        deprecatedTask()
        executer.noDeprecationChecks().withWarningMode(null)

        when:
        succeeds("deprecated", "--agent")

        then:
        problemCounts() == [failures: 0, warnings: 1]
    }

    def "counts a deprecation as a failure when deprecations fail the build"() {
        given:
        deprecatedTask()
        executer.noDeprecationChecks().withWarningMode(null)

        when:
        fails("deprecated", "--agent", "--warning-mode=fail")

        then:
        problemCounts() == [failures: 1, warnings: 0]
        stdoutSummary().outcome == "FAILED"
    }

    def "counts the problems of buildSrc and of an included build"() {
        given:
        file("buildSrc/build.gradle") << """
            ${reportProblemsTask()}
            def reportProblems = tasks.register("reportProblems", ReportProblems) {
                warnings = ["fromBuildSrc"]
            }
            tasks.named("jar") {
                dependsOn(reportProblems)
            }
        """
        settingsFile << "\nincludeBuild('included')"
        file("included/settings.gradle") << "rootProject.name = 'included'"
        file("included/build.gradle") << """
            ${reportProblemsTask()}
            tasks.register("reportProblems", ReportProblems) {
                warnings = ["fromIncluded"]
            }
        """
        buildFile << """
            ${reportProblemsTask()}
            tasks.register("reportProblems", ReportProblems) {
                warnings = ["fromRoot"]
            }
        """

        when:
        succeeds("reportProblems", ":included:reportProblems", "--agent")

        then:
        problemCounts() == [failures: 0, warnings: 3]
    }

    def "counts a Java compiler warning as a warning"() {
        given:
        javaProject()
        file("src/main/java/Raw.java") << """
            import java.util.ArrayList;
            import java.util.List;

            public class Raw {
                @SuppressWarnings("rawtypes")
                public void add() {
                    List names = new ArrayList();
                    names.add("name");
                }
            }
        """

        when:
        succeeds("compileJava", "--agent")

        then:
        problemCounts() == [failures: 0, warnings: 1]
    }

    def "counts a Java compiler error as a failure"() {
        given:
        javaProject()
        file("src/main/java/Broken.java") << """
            public class Broken {
                public void broken() {
                    int value = "not a number";
                }
            }
        """

        when:
        fails("compileJava", "--agent")

        then:
        problemCounts() == [failures: 1, warnings: 0]
    }

    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "the configuration cache executers fail the build on the first configuration cache problem")
    def "counts a configuration cache problem as a warning in warn mode"() {
        given:
        projectAtExecutionTask()

        when:
        succeeds("useProject", "--agent", "--configuration-cache", "--configuration-cache-problems=warn", "-Dorg.gradle.configuration-cache.max-problems=10")

        then:
        problemCounts() == [failures: 0, warnings: 1]
    }

    def "counts a configuration cache problem as a failure when it fails the build"() {
        given:
        projectAtExecutionTask()

        when:
        fails("useProject", "--agent", "--configuration-cache", "--configuration-cache-problems=fail")

        then:
        problemCounts() == [failures: 1, warnings: 0]
    }

    def "leaves out the problem counts when there are no problems"() {
        given:
        buildFile << """
            tasks.register("clean") {
                doLast { }
            }
        """

        when:
        succeeds("clean", "--agent")

        then:
        !stdoutSummary().aggregates.containsKey("problems")
        !fileSummary().aggregates.containsKey("problems")
    }

    def "leaves out the problem counts when the build fails without a problem"() {
        given:
        buildFile << """
            throw new RuntimeException("broken build script")
        """

        when:
        fails("help", "--agent")

        then:
        stdoutSummary().outcome == "FAILED"
        !stdoutSummary().aggregates.containsKey("problems")
        !fileSummary().aggregates.containsKey("problems")
    }

    /**
     * A task that reports problems with the public Problems API: each of `warnings` with `report`,
     * and `failure`, when it is set, with `throwing`, which fails the task.
     */
    private static String reportProblemsTask() {
        return """
            abstract class ReportProblems extends DefaultTask {
                @Inject
                abstract org.gradle.api.problems.Problems getProblems()

                @Input
                abstract ListProperty<String> getWarnings()

                @Input
                @Optional
                abstract Property<String> getFailure()

                ReportProblems() {
                    warnings.convention([])
                }

                @TaskAction
                void run() {
                    warnings.get().each { name ->
                        problems.reporter.report(problemId(name)) { }
                    }
                    if (failure.present) {
                        problems.reporter.throwing(new RuntimeException("Problem " + failure.get() + " failed the task"), problemId(failure.get())) { }
                    }
                }

                def problemId(String name) {
                    problems.groups.others.group("Agent").problemId(name)
                }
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

    private void javaProject() {
        buildFile << """
            plugins {
                id("java")
            }
            tasks.withType(JavaCompile).configureEach {
                options.compilerArgs << "-Xlint:all"
            }
        """
    }

    /**
     * Returns the problem counts from the summary line, after checking that the summary file has the same aggregates.
     */
    private Map<String, Object> problemCounts() {
        def aggregates = stdoutSummary().aggregates
        assert fileSummary().aggregates == aggregates
        return aggregates.problems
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
