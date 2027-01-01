/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.api.problems

import org.gradle.api.logging.configuration.WarningMode
import org.gradle.api.problems.internal.StackTraceLocation
import org.gradle.api.problems.internal.TaskLocation
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.GroovyBuildScriptLanguage
import org.gradle.integtests.fixtures.problems.ProblemsReportFixture
import spock.lang.Issue

import static org.gradle.api.problems.fixtures.ReportingScript.getProblemReportingScript

class ProblemsServiceIntegrationTest extends AbstractIntegrationSpec {

    public static final int PROBLEM_LOCATION_LINE = 23

    def setup() {
        enableProblemsApiCheck()
    }

    def withReportProblemTask(@GroovyBuildScriptLanguage String taskActionMethodBody) {
        buildFile getProblemReportingScript(taskActionMethodBody)
    }

    def "can emit a problem with minimal configuration"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {}
        """

        when:
        run('reportProblem')

        then:
        verifyAll(receivedProblem) {
            definition.id.fqid == 'Others:Generic:label'
            definition.id.displayName == 'label'
            definition.severity == Severity.WARNING
            with(oneLocation(StackTraceLocation).fileLocation) {
                length == -1
                column == -1
                line == PROBLEM_LOCATION_LINE
                path == buildFile.absolutePath
            }
            with(oneLocation(TaskLocation)) {
                buildTreePath == ':reportProblem'
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/38091")
    def "problem from an included build task has a build-tree-qualified path"() {
        given:
        settingsFile """
            includeBuild("included-lib")
        """
        file("included-lib/settings.gradle") << "rootProject.name = 'included-lib'"
        file("included-lib/build.gradle") << getProblemReportingScript("""
            ${problemIdScript()}
            problems.getReporter().report(problemId) {}
        """)

        when:
        run(":included-lib:reportProblem")

        then:
        verifyAll(receivedProblem) {
            with(oneLocation(TaskLocation)) {
                buildTreePath == ':included-lib:reportProblem'
            }
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/38147")
    def "identical problems reported by different tasks are all reported"() {
        given:
        // Both tasks are instances of the same task type reporting from the same source location, so the
        // reported problems only differ by their task location. They must not be deduplicated against each other.
        buildFile getProblemReportingScript("""
            ${problemIdScript()}
            problems.getReporter().report(problemId) {}
        """)
        buildFile """
            tasks.register("reportProblem2", ProblemReportingTask)
        """

        when:
        run('reportProblem', 'reportProblem2')

        then:
        def taskPaths = [receivedProblem(0), receivedProblem(1)]*.oneLocation(TaskLocation)*.buildTreePath
        taskPaths.toSet() == [':reportProblem', ':reportProblem2'].toSet()
        // the console rendering has no task path, the grouping under the task header tells the copies apart
        result.groupedOutput.task(':reportProblem').output.contains('Problem found: label')
        result.groupedOutput.task(':reportProblem2').output.contains('Problem found: label')
    }

    // This test will fail when the deprecated space-assignment syntax is removed.
    // Once this happens we need to find another test to validate the behavior.
    @Issue("https://github.com/gradle/gradle/issues/31980")
    def "correct location for space-assignment deprecation"() {
        buildFile '''
            class GroovyTask extends DefaultTask {
                @Input
                def String prop
                void doStuff(Action<Task> action) { action.execute(this) }
            }
            tasks.withType(GroovyTask) { conventionMapping.prop = { '[default]' } }
            task test(type: GroovyTask)
            test {
                description 'does something'
            }
'''

        executer.expectDocumentedDeprecationWarning(
            "Properties should be assigned using the 'propName = value' syntax. Setting a property via the Gradle-generated 'propName value' or 'propName(value)' syntax in Groovy DSL has been deprecated. " +
                "This is scheduled to be removed in Gradle 10. Use assignment ('description = <value>') instead. " +
                "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#groovy_space_assignment_syntax"
        )

        expect:
        succeeds("test")
        verifyAll(receivedProblem(0)) {
            definition.id.fqid == """Gradle:Deprecation:Property set via the Gradle-generated 'propName value' or 'propName(value)' syntax in Groovy DSL"""
            definition.id.displayName == """Property set via the Gradle-generated 'propName value' or 'propName(value)' syntax in Groovy DSL"""
            originLocations.size() == 1
            //guarantee no duplicate locations
            originLocations.size() == 1
            with(originLocations[0] as StackTraceLocation) {
                with(fileLocation as LineInFileLocation) {
                    length == -1
                    column == -1
                    line == 10
                    path == buildFile.absolutePath
                }
            }
            contextualLocations.empty
        }
    }

    def "can emit a problem with stack location"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.stackLocation()
            }
        """

        when:
        run('reportProblem')


        then:
        verifyAll(receivedProblem) {
            definition.id.fqid == 'Others:Generic:label'
            definition.id.displayName == 'label'
            with(oneLocation(StackTraceLocation)) {
                with(fileLocation as LineInFileLocation) {
                    length == -1
                    column == -1
                    line == PROBLEM_LOCATION_LINE
                    path == buildFile.absolutePath
                }
                stackTrace.find { it.className == 'ProblemReportingTask' && it.methodName == 'run' }
            }
        }

    }

    def "can emit a problem with documentation"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.documentedAt("https://example.org/doc")
            }
        """

        when:
        run('reportProblem')

        then:
        receivedProblem.definition.documentationLink.url == 'https://example.org/doc'
    }

    def "can emit a problem with offset location"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.offsetInFileLocation("test-location", 1, 2)
            }
        """

        when:
        run('reportProblem')

        then:
        verifyAll(receivedProblem) {
            originLocations.size() == 1
            with(originLocations[0] as OffsetInFileLocation) {
                path == 'test-location'
                offset == 1
                length == 2
            }
            with(contextualLocations[0] as TaskLocation) {
                buildTreePath == ':reportProblem'
            }
        }
    }

    def "can emit a problem with file and line number"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.lineInFileLocation("test-location", 1, 2)
            }
        """

        when:
        run('reportProblem')

        then:
        verifyAll(receivedProblem) {
            originLocations.size() == 1
            with(originLocations[0] as LineInFileLocation) {
                length == -1
                column == 2
                line == 1
                path == 'test-location'
            }
            contextualLocations.size() == 1
            (contextualLocations.get(0) as TaskLocation).buildTreePath == ':reportProblem'
        }
    }

    def "can emit a problem with a solution"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.solution("solution")
            }
        """

        when:
        run('reportProblem')

        then:
        receivedProblem.solutions == ['solution']
    }

    def "can emit a problem with exception cause"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.withException(new RuntimeException("test"))
            }
        """

        when:
        run('reportProblem')

        then:
        verifyAll(receivedProblem) {
            exception.message == 'test'
            exception.stacktrace.length() > 0
        }
    }

    def "can emit a problem with additional data"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.additionalDataInternal(org.gradle.api.problems.internal.GeneralDataSpec) {
                    it.put('key','value')
                }
            }
        """

        when:
        run('reportProblem')

        then:
        receivedProblem.additionalData.asMap == ['key': 'value']
    }

    def "cannot set additional data with different type"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.additionalData(org.gradle.api.problems.internal.GeneralDataSpec) {
                    it.put('key','value')
                }
                .additionalData(org.gradle.api.problems.internal.DeprecationDataSpec) {
                    it.put('key2','value2')
                }
            }
        """

        when:
        run('reportProblem')

        then:
        thrown(RuntimeException)
    }

    def "cannot emit a problem with invalid additional data"() {
        given:
        buildFile 'class InvalidData implements AdditionalData {}'
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.additionalDataInternal(InvalidData) {}
            }
        """

        when:
        run('reportProblem')

        then:
        verifyAll(receivedProblem) {
            definition.id.fqid == 'Gradle:Build Logic:Unsupported additional data type in reported problem'
            definition.id.displayName == 'Unsupported additional data type in reported problem'
            with(oneLocation(StackTraceLocation).fileLocation as LineInFileLocation) {
                length == -1
                column == -1
                line == PROBLEM_LOCATION_LINE
                path == buildFile.absolutePath
            }
        }
    }

    def "can throw a problem with a wrapper exception"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().throwing(new RuntimeException('test'), problemId) {
            }
        """

        when:
        fails('reportProblem')

        then:
        verifyAll(receivedProblem) {
            exception.message == 'test'
            definition.severity == Severity.ERROR
        }
    }

    def "can rethrow a caught exception"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            try {
                problems.getReporter().throwing(new RuntimeException("test"), problemGroup.problemId("inner")) {
                }
            } catch (RuntimeException ex) {
                problems.getReporter().throwing(ex, problemGroup.problemId("outer")) {
                }
            }
        """

        when:
        fails('reportProblem')

        then:
        receivedProblem(0).definition.id.displayName == 'inner'
        receivedProblem(1).definition.id.displayName == 'outer'
    }

    def "problem progress events are not aggregated"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            for (int i = 0; i < 10; i++) {
                problems.getReporter().report(problemId) {
                    it.solution("solution \$i")
                }
            }
        """

        when:
        run("reportProblem")

        then:
        10.times { index ->
            verifyAll(receivedProblem(index)) {
                definition.id.displayName == 'label'
                definition.id.name == 'label'
                definition.severity == Severity.WARNING
                solutions == ["solution $index"]
            }
        }
    }

    def problemsReportHtmlName = "problems-report.html"
    def problemsReportOutputPrefix = "[Incubating] Problems report is available at: "
    def problemsReportOutputDirectory = "build/reports/problems"

    def "problem progress events in report"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            for (int i = 0; i < 10; i++) {
                problems.getReporter().report(problemGroup.problemId("This is the heading problem text\$i")) {
                    it.details("This is a huge amount of extremely and very relevant details for this problem\$i")
                        .solution("solution")
                }
            }
        """

        when:
        executer.withArgument("--problems-report")
        run("reportProblem")


        then:
        testDirectory.file(problemsReportOutputDirectory, problemsReportHtmlName).exists()

        output.contains(problemsReportOutputPrefix)

        10.times { num ->
            verifyAll(receivedProblem(num)) {
                definition.id.displayName == "This is the heading problem text$num"
                definition.id.name == "This is the heading problem text$num"
                definition.severity == Severity.WARNING
                details == "This is a huge amount of extremely and very relevant details for this problem$num"
                solutions == ["solution"]
            }
        }
    }

    def "problems report carries the reported problems and the build context"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.contextualLabel("Some problem")
                    .details("Some details")
                    .solution("Some solution")
            }
        """

        when:
        executer.withArgument("--problems-report")
        run("reportProblem")

        then:
        def report = new ProblemsReportFixture(testDirectory.file(problemsReportOutputDirectory, problemsReportHtmlName))

        report.summary.requestedTasks == "reportProblem"
        report.summary.documentationLink.toString().contains("reporting_problems")

        report.problemIds == ["Others.Generic.label"]
        verifyAll(report.problems[0]) {
            it['severity'] == "WARNING"
            it['contextualLabel'] == "Some problem"
            it['problemDetails'] == "Some details"
            it['solutions'] == ["Some solution"]
        }

        and:
        receivedProblem != null
    }

    @Issue("https://github.com/gradle/gradle/issues/39281")
    def "problems report lists the groups of the reported problems in display order, with their descriptions"() {
        given:
        withReportProblemTask """
            problems.getReporter().report(problems.groups.others.group("My plugin").problemId("Plugin problem")) {}
            problems.getReporter().report(problems.groups.compilation.java.problemId("Unused import")) {}
            problems.getReporter().report(problems.groups.compilation.undefined.problemId("Unknown compiler")) {}
            problems.getReporter().report(problems.groups.dependencies.declaration.problemId("Declaration problem")) {}
        """

        when:
        executer.withArgument("--problems-report")
        run("reportProblem")

        then:
        def report = new ProblemsReportFixture(testDirectory.file(problemsReportOutputDirectory, problemsReportHtmlName))
        def groups = report.summary['groups'] as List<Map<String, Object>>

        groups*.get('path') == [
            ["Dependencies"],
            ["Dependencies", "Declaration"],
            ["Compilation"],
            ["Compilation", "Java"],
            ["Compilation", "Undefined"],
            ["Others"],
            ["Others", "My plugin"],
        ]
        groups.findAll { it['path'] != ["Others", "My plugin"] }.every { it['description'] }
        !groups.find { it['path'] == ["Others", "My plugin"] }.containsKey('description')

        and:
        (0..3).collect { receivedProblem(it).definition.id.fqid } as Set == [
            "Others:My plugin:Plugin problem",
            "Compilation:Java:Unused import",
            "Compilation:Undefined:Unknown compiler",
            "Dependencies:Declaration:Declaration problem",
        ] as Set
    }

    def "problem report can be disabled"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            for (int i = 0; i < 10; i++) {
                problems.getReporter().report(problemGroup.problemId("This is the heading problem text\$i")) {
                    it.details("This is a huge amount of extremely and very relevant details for this problem\$i")
                        .solution("solution")
                }
            }
        """

        when:
        executer.withArgument("--no-problems-report")
        run("reportProblem")

        then:
        !testDirectory.file(problemsReportOutputDirectory, problemsReportHtmlName).exists()
        !output.contains(problemsReportOutputPrefix)

        10.times { num ->
            verifyAll(receivedProblem(num)) {
                definition.id.displayName == "This is the heading problem text$num"
                definition.id.name == "This is the heading problem text$num"
                details == "This is a huge amount of extremely and very relevant details for this problem$num"
                solutions == ["solution"]
            }
        }
    }

    def "problem report message is not rendered in the output if --warning-mode=none is set"() {
        given:
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().report(problemId) {
                it.contextualLabel("Some problem")
            }
        """

        when:
        executer.withWarningMode(WarningMode.None)
        run("reportProblem")

        then:
        testDirectory.file(problemsReportOutputDirectory, problemsReportHtmlName).exists()
        !output.contains(problemsReportOutputPrefix)
        receivedProblem != null
    }

    def "problems are rendered on the console when WarningMode=all configured"() {
        given:
        withReportProblemTask """
            def problemId = problems.getGroups().getOthers().group("Sample Problems").problemId("Project is a prototype")
            problems.getReporter().report(problemId) { spec ->
                spec.contextualLabel("This is a prototype and not a guideline for modeling real-life projects")
                spec.details("Complex build logic like the Problems API usage should be integrated into plugins")
                spec.solution("Look up the samples index for real-life examples")
                spec.documentedAt("https://example.com/some-problem")
                spec.lineInFileLocation("/path/to/script", 20)
            }
        """

        when:
        run('reportProblem')

        then:
        outputContains """
Problem found: Project is a prototype (in Others > Sample Problems)
  This is a prototype and not a guideline for modeling real-life projects
    Complex build logic like the Problems API usage should be integrated into plugins
    For more information, please refer to https://example.com/some-problem.
    Location: /path/to/script:20
    Possible solution: Look up the samples index for real-life examples.
        """
        verifyAll(receivedProblem) {
            definition.id.fqid == 'Others:Sample Problems:Project is a prototype'
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/36170")
    def "problem reported by #task is indented consistently with nested causes"() {
        given:
        disableProblemsApiCheck()
        def reportProblem = """
            ${problemIdScript()}
            problems.reporter.throwing(new RuntimeException("Invalid input"), problemId) {
                it.details("The file is empty.\\nExpected at least one line.")
                it.solution("Add a line to the file")
                it.solution("Choose another file")
            }
        """
        withReportProblemTask(reportProblem)
        buildFile """
            abstract class FailingWork implements WorkAction<org.gradle.workers.WorkParameters.None> {
                @Inject
                abstract Problems getProblems()

                void execute() {
                    ${reportProblem}
                }
            }

            abstract class WorkerTask extends DefaultTask {
                @Inject
                abstract WorkerExecutor getWorkerExecutor()

                @TaskAction
                void run() {
                    workerExecutor.noIsolation().submit(FailingWork) {}
                }
            }

            tasks.register("runWorker", WorkerTask)
        """

        when:
        fails(task)

        then:
        failure.assertHasErrorOutput("""
${indent}> label
${indent}   Invalid input
${indent}      The file is empty.
${indent}      Expected at least one line.""")
        failure.assertHasErrorOutput("""
${indent}      Possible solutions:
${indent}         1. Add a line to the file.
${indent}         2. Choose another file.""")

        where:
        task            | indent
        "reportProblem" | ""
        "runWorker"     | "   "
    }

    @Issue("https://github.com/gradle/gradle/issues/39461")
    def "solution is rendered on the console without changing its case"() {
        given:
        withReportProblemTask """
            def problemId = problems.getGroups().getOthers().group("Sample Problems").problemId("Project is a prototype")
            problems.getReporter().report(problemId) { spec ->
                spec.solution("gradlew help --task reportProblem")
            }
        """

        when:
        run('reportProblem')

        then:
        outputContains "Possible solution: gradlew help --task reportProblem."
        receivedProblem.solutions == ['gradlew help --task reportProblem']
    }

    @Issue("https://github.com/gradle/gradle/issues/39461")
    def "solution is rendered in the build failure without changing its case"() {
        given:
        disableProblemsApiCheck()
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().throwing(new RuntimeException(), problemId) { spec ->
                spec.solution("gradlew help --task reportProblem")
            }
        """

        when:
        fails('reportProblem')

        then:
        errorOutput.contains("Possible solution: gradlew help --task reportProblem.")
    }

    @Issue("https://github.com/gradle/gradle/issues/35914")
    def "build failure message does not contain duplicate information"() {
        given:
        disableProblemsApiCheck()
        def solution = 'Look up the samples index for real-life examples'
        def docLink = 'https://example.com/some-problem'
        withReportProblemTask """
            ${problemIdScript()}
            problems.getReporter().throwing(new RuntimeException(), problemId) { spec ->
                spec.solution("$solution")
                spec.documentedAt("$docLink")
            }
        """

        when:
        fails('reportProblem')

        then:
        errorOutput.count(solution) == 1
        errorOutput.count(docLink) == 1
    }

    @Issue("https://github.com/gradle/gradle/issues/35699")
    def "cli rendering preserves the order they were emitted"() {
        given:
        disableProblemsApiCheck()
        withReportProblemTask """
            def problemGroup = problems.getGroups().getOthers().group("Sample Problems")
            def reporter = problems.getReporter()
            def orderedProblems = ['a', 'b', 'c', 'e', 'd'].collect { letter ->
                def id = problemGroup.problemId("Problem " + letter)
                reporter.create(id) { spec ->
                    spec.contextualLabel("Context " + letter)
                }
            }
            throw reporter.throwing(new RuntimeException("Multiple problems reported"), orderedProblems)
        """

        when:
        fails('reportProblem')

        then:
        def out = errorOutput
        def positions = ['a', 'b', 'c', 'e', 'd'].collect { out.indexOf("Problem $it") }
        System.err.println(positions)
        positions == positions.toSorted()
    }

    @Issue("https://github.com/gradle/gradle/issues/36719")
    def "minimal DeprecationLogger nagging can emit problems"() {
        setup:
        ignoreCleanupAssertions()
        buildFile << """
            org.gradle.internal.deprecation.DeprecationLogger
                .deprecate("Feature")
                .willBeRemovedInGradle10()
                .undocumented()
                .nagUser()
        """
        executer.expectDocumentedDeprecationWarning("Feature has been deprecated. This is scheduled to be removed in Gradle 10.")

        expect:
        succeeds("help")
        verifyAll(receivedProblem) {
            it.definition.id.fqid == 'Gradle:Deprecation:Feature'
        }
    }

    static String problemIdScript() {
        """def problemGroup = problems.getGroups().getOthers().group("Generic")
           def problemId = problemGroup.problemId("label")"""
    }
}
