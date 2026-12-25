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

package org.gradle.launcher.cli

import groovy.json.JsonSlurper
import org.gradle.initialization.ReportedException
import org.gradle.internal.build.event.types.AgentBuildDetails
import org.gradle.launcher.bootstrap.ExecutionListener
import org.gradle.launcher.cli.converter.AgentOutputFiles
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

class AgentOutputTest extends Specification {
    @Rule
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def stdoutBytes = new ByteArrayOutputStream()
    def stderrBytes = new ByteArrayOutputStream()
    def stdout = new PrintStream(stdoutBytes, true)
    def stderr = new PrintStream(stderrBytes, true)
    def files = new AgentOutputFiles(tmpDir.testDirectory, tmpDir.file(".gradle/agent/builds/abc"))

    def "writes the start line, the log and the summary"() {
        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.log.write("Hello\n".bytes)
        output.finish()

        then:
        def lines = stdoutBytes.toString().readLines()
        lines.size() == 2
        json(lines[0]) == [type: "start", base_path: tmpDir.testDirectory.absolutePath, log_file: ".gradle/agent/builds/abc/build-output.log"]
        json(lines[1]).outcome == "SUCCESS"
        json(files.summaryFile.text) == json(lines[1])
        files.logFile.text == "Hello\n"
        stderrBytes.size() == 0
    }

    def "reports a failure passed to the listener"() {
        given:
        def delegate = Mock(ExecutionListener)
        def failure = new RuntimeException()

        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.recordingFailures(delegate).onFailure(failure)
        output.finish()

        then:
        1 * delegate.onFailure(failure)
        json(stdoutBytes.toString().readLines()[1]).outcome == "FAILED"
    }

    def "writes the rest of an unfinished line to the log before the summary"() {
        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.log.write("no line end".bytes)
        output.finish()

        then:
        files.logFile.text == "no line end"
    }

    def "prints the summary line when the summary file cannot be written"() {
        given:
        files.summaryFile.mkdirs()

        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.finish()

        then:
        def lines = stdoutBytes.toString().readLines()
        lines.size() == 2
        json(lines[1]).summary_file == ".gradle/agent/builds/abc/build-summary.json"
        stderrBytes.toString().startsWith("Could not write agent build summary ${files.summaryFile}")
    }

    def "writes the failures of the build to both forms of the summary"() {
        when:
        finishFailedBuild(details(failure("Build file 'build.gradle' line: 3", "A problem occurred.\n> Something broke.")))

        then:
        stdoutSummary().failures == [[where: "Build file 'build.gradle' line: 3", what: "A problem occurred.\n> Something broke."]]
        fileSummary().failures == stdoutSummary().failures
    }

    def "leaves out where when the failure has no location"() {
        when:
        finishFailedBuild(details(failure(null, "Something broke.")))

        then:
        stdoutSummary().failures == [[what: "Something broke."]]
        fileSummary().failures == [[what: "Something broke."]]
    }

    def "keeps only the first and last lines of a long what on standard output"() {
        def lines = (1..AgentOutput.MAX_WHAT_LINES_ON_STDOUT + leftOut).collect { "line $it" }

        when:
        finishFailedBuild(details(failure(null, lines.join("\n"))))

        then:
        stdoutSummary().failures == [[what: firstAndLastLines(lines, marker), what_truncated: true]]
        fileSummary().failures == [[what: lines.join("\n")]]

        where:
        leftOut | marker
        1       | "... (1 line not shown)"
        5       | "... (5 lines not shown)"
    }

    def "does not cut a what that has exactly the maximum number of lines"() {
        def what = (1..AgentOutput.MAX_WHAT_LINES_ON_STDOUT).collect { "line $it" }.join("\n")

        when:
        finishFailedBuild(details(failure(null, what)))

        then:
        stdoutSummary().failures == [[what: what]]
    }

    def "cuts each failure on its own"() {
        def lines = (1..AgentOutput.MAX_WHAT_LINES_ON_STDOUT + 1).collect { "line $it" }

        when:
        finishFailedBuild(details(failure(null, lines.join("\n")), failure(null, "Short.")))

        then:
        stdoutSummary().failures == [[what: firstAndLastLines(lines, "... (1 line not shown)"), what_truncated: true], [what: "Short."]]
    }

    def "writes no failures for a successful build"() {
        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.recordingFailures(Mock(ExecutionListener)).onBuildEvent(details())
        output.finish()

        then:
        stdoutSummary().outcome == "SUCCESS"
        !stdoutSummary().containsKey("failures")
        !fileSummary().containsKey("failures")
    }

    def "writes no failures for a failed build without details"() {
        when:
        finishFailedBuild()

        then:
        stdoutSummary().outcome == "FAILED"
        !stdoutSummary().containsKey("failures")
        !fileSummary().containsKey("failures")
    }

    def "writes the aggregates after the log file and the failures after the aggregates"() {
        when:
        finishFailedBuild(details(failure(null, "Something broke.")))

        then:
        stdoutSummary().keySet().toList().takeRight(3) == ["log_file", "aggregates", "failures"]
        fileSummary().keySet().toList().takeRight(3) == ["log_file", "aggregates", "failures"]
    }

    def "writes the task counts to both forms of the summary"() {
        when:
        finishFailedBuild(details(new AgentBuildDetails.TaskCounts(3, 2, 1), failure(null, "Something broke.")))

        then:
        stdoutSummary().aggregates.tasks == [executed: 3, avoided: 2, failed: 1]
        fileSummary().aggregates == stdoutSummary().aggregates
    }

    def "writes the test counts to both forms of the summary"() {
        when:
        finishFailedBuild(details(new AgentBuildDetails.TestCounts(5, 2, 1), failure(null, "Something broke.")))

        then:
        stdoutSummary().aggregates.tests == [passed: 5, failed: 2, skipped: 1]
        fileSummary().aggregates == stdoutSummary().aggregates
    }

    def "writes the test counts after the task counts"() {
        when:
        finishFailedBuild(details(failure(null, "Something broke.")))

        then:
        stdoutSummary().aggregates.keySet().toList() == ["tasks", "tests"]
        fileSummary().aggregates.keySet().toList() == ["tasks", "tests"]
    }

    def "writes the problem counts to both forms of the summary"() {
        when:
        finishFailedBuild(details(new AgentBuildDetails.ProblemCounts(3, 5), failure(null, "Something broke.")))

        then:
        stdoutSummary().aggregates.problems == [failures: 3, warnings: 5]
        fileSummary().aggregates == stdoutSummary().aggregates
    }

    def "writes the problem counts after the test counts"() {
        when:
        finishFailedBuild(details(new AgentBuildDetails.ProblemCounts(1, 1), failure(null, "Something broke.")))

        then:
        stdoutSummary().aggregates.keySet().toList() == ["tasks", "tests", "problems"]
        fileSummary().aggregates.keySet().toList() == ["tasks", "tests", "problems"]
    }

    def "writes both problem counts when only the #description is not zero"() {
        when:
        finishFailedBuild(details(new AgentBuildDetails.ProblemCounts(failures, warnings), failure(null, "Something broke.")))

        then:
        stdoutSummary().aggregates.problems == [failures: failures, warnings: warnings]
        fileSummary().aggregates == stdoutSummary().aggregates

        where:
        description     | failures | warnings
        "failure count" | 2        | 0
        "warning count" | 0        | 2
    }

    def "writes task and test counts that are all zero"() {
        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.recordingFailures(Mock(ExecutionListener)).onBuildEvent(details())
        output.finish()

        then:
        stdoutSummary().aggregates == [tasks: [executed: 0, avoided: 0, failed: 0], tests: [passed: 0, failed: 0, skipped: 0]]
        fileSummary().aggregates == stdoutSummary().aggregates
    }

    def "writes no aggregates without build details"() {
        when:
        finishWithFailure(new RuntimeException("Unknown command-line option '--foo'."))

        then:
        stdoutSummary().outcome == "FAILED"
        !stdoutSummary().containsKey("aggregates")
        !fileSummary().containsKey("aggregates")
    }

    def "passes build events on and ignores those that are not build details"() {
        given:
        def delegate = Mock(ExecutionListener)
        def event = new Object()
        def buildDetails = details(failure(null, "Something broke."))

        when:
        def output = AgentOutput.start(files, stdout, stderr)
        def listener = output.recordingFailures(delegate)
        listener.onBuildEvent(event)
        listener.onBuildEvent(buildDetails)
        listener.onFailure(new ReportedException())
        output.finish()

        then:
        1 * delegate.onBuildEvent(event)
        1 * delegate.onBuildEvent(buildDetails)
        stdoutSummary().failures == [[what: "Something broke."]]
    }

    def "writes a failure without build details as one entry"() {
        when:
        finishWithFailure(new RuntimeException("Could not start the daemon."))

        then:
        stdoutSummary().failures == [[what: "Could not start the daemon."]]
        fileSummary().failures == [[what: "Could not start the daemon."]]
    }

    def "writes the causes of a failure without build details as lines"() {
        when:
        finishWithFailure(new RuntimeException("Outer.", new IllegalStateException("Middle.", new IOException("Inner."))))

        then:
        stdoutSummary().failures == [[what: "Outer.\n> Middle.\n> Inner."]]
    }

    def "for a failure without build details, writes #description"() {
        when:
        finishWithFailure(failure)

        then:
        stdoutSummary().failures == [[what: what]]

        where:
        description                                    | failure                                                                           | what
        "the class name when there is no message"      | new IllegalStateException()                                                       | "java.lang.IllegalStateException"
        "a message once when its cause repeats it"     | new RuntimeException("Could not connect.", new IOException("Could not connect.")) | "Could not connect."
        "only the cause of an exception that wraps it" | new RuntimeException(new IOException("Disk full."))                               | "Disk full."
    }

    def "writes the cause of a reported failure without build details"() {
        when:
        finishWithFailure(new ReportedException(new IllegalArgumentException("The specified initialization script does not exist.")))

        then:
        stdoutSummary().failures == [[what: "The specified initialization script does not exist."]]
    }

    def "writes the failures from the build details instead of the failure passed to the listener"() {
        when:
        def output = AgentOutput.start(files, stdout, stderr)
        def listener = output.recordingFailures(Mock(ExecutionListener))
        listener.onBuildEvent(details(failure(null, "Something broke.")))
        listener.onFailure(new RuntimeException("Something else broke."))
        output.finish()

        then:
        stdoutSummary().failures == [[what: "Something broke."]]
        fileSummary().failures == [[what: "Something broke."]]
    }

    def "keeps only the first and last lines of a long failure without build details on standard output"() {
        def lines = (1..AgentOutput.MAX_WHAT_LINES_ON_STDOUT + 1).collect { "line $it" }

        when:
        finishWithFailure(new RuntimeException(lines.join("\n")))

        then:
        stdoutSummary().failures == [[what: firstAndLastLines(lines, "... (1 line not shown)"), what_truncated: true]]
        fileSummary().failures == [[what: lines.join("\n")]]
    }

    private void finishWithFailure(Throwable failure) {
        def output = AgentOutput.start(files, stdout, stderr)
        output.recordingFailures(Mock(ExecutionListener)).onFailure(failure)
        output.finish()
    }

    private void finishFailedBuild(AgentBuildDetails... events) {
        def output = AgentOutput.start(files, stdout, stderr)
        def listener = output.recordingFailures(Mock(ExecutionListener))
        events.each { listener.onBuildEvent(it) }
        listener.onFailure(new ReportedException())
        output.finish()
    }

    private static AgentBuildDetails details(AgentBuildDetails.FailureEntry... failures) {
        details(new AgentBuildDetails.TaskCounts(0, 0, 0), failures)
    }

    private static AgentBuildDetails details(AgentBuildDetails.TaskCounts tasks, AgentBuildDetails.FailureEntry... failures) {
        new AgentBuildDetails(tasks, new AgentBuildDetails.TestCounts(0, 0, 0), new AgentBuildDetails.ProblemCounts(0, 0), failures.toList())
    }

    private static AgentBuildDetails details(AgentBuildDetails.TestCounts tests, AgentBuildDetails.FailureEntry... failures) {
        new AgentBuildDetails(new AgentBuildDetails.TaskCounts(0, 0, 0), tests, new AgentBuildDetails.ProblemCounts(0, 0), failures.toList())
    }

    private static AgentBuildDetails details(AgentBuildDetails.ProblemCounts problems, AgentBuildDetails.FailureEntry... failures) {
        new AgentBuildDetails(new AgentBuildDetails.TaskCounts(0, 0, 0), new AgentBuildDetails.TestCounts(0, 0, 0), problems, failures.toList())
    }

    private static AgentBuildDetails.FailureEntry failure(String where, String what) {
        new AgentBuildDetails.FailureEntry(where, what)
    }

    private static String firstAndLastLines(List<String> lines, String marker) {
        int first = AgentOutput.MAX_WHAT_LINES_ON_STDOUT.intdiv(2)
        int last = AgentOutput.MAX_WHAT_LINES_ON_STDOUT - first
        return (lines.take(first) + marker + lines.takeRight(last)).join("\n")
    }

    private Map<String, Object> stdoutSummary() {
        json(stdoutBytes.toString().readLines()[1])
    }

    private Map<String, Object> fileSummary() {
        json(files.summaryFile.text)
    }

    private static Map<String, Object> json(String text) {
        new JsonSlurper().parseText(text) as Map<String, Object>
    }
}
