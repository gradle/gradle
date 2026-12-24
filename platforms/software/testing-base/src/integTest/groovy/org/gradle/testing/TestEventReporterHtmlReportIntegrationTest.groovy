/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.testing

import com.google.common.collect.ImmutableListMultimap
import org.gradle.api.internal.tasks.testing.report.AggregateTestReportFixture
import org.gradle.api.internal.tasks.testing.report.VerifiesGenericTestReportResults
import org.gradle.api.tasks.testing.TestResult
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.GroovyBuildScriptLanguage
import org.gradle.internal.logging.ConsoleRenderer
import org.gradle.util.internal.GUtil

import static org.gradle.util.Matchers.containsText
import static org.hamcrest.CoreMatchers.equalTo

class TestEventReporterHtmlReportIntegrationTest extends AbstractIntegrationSpec implements VerifiesGenericTestReportResults {
    def "successful tests do not emit HTML reports to console"() {
        given:
        buildFile << passingTask("passing")

        when:
        succeeds("passing")

        then:
        outputDoesNotContain("See the test results for more details")
        outputDoesNotContain("There were failing tests. See the report at:")

        // Aggregate report is still emitted even if we don't print the URL to console
        def aggregateReport = AggregateTestReportFixture.of(testDirectory)
        aggregateReport.rows == [new AggregateTestReportFixture.Row("passing", "../tests/passing/index.html", "passed", 1, 1, 0, 0)]
        aggregateReport.linkedReport("passing") == file("build/reports/tests/passing/index.html")
    }

    def "HTML report contains output at task level only"() {
        given:
        buildFile << passingTask("passing", true)

        when:
        succeeds("passing")

        then:
        def results = resultsFor("tests/passing")
        results
            .testPath(":passing suite")
            .onlyRoot()
            .assertStdout(equalTo(""))
            .assertStderr(equalTo(""))
        results
            .testPath(":passing suite:passing test")
            .onlyRoot()
            .assertStdout(equalTo("standard out text"))
            .assertStderr(equalTo("standard error text"))
    }

    def "HTML report contains failure message"() {
        given:
        buildFile << failingTask("failing")

        when:
        fails("failing")

        then:
        def results = resultsFor("tests/failing")
        results
            .testPath(":failing suite:failing test")
            .onlyRoot()
            .assertHasResult(TestResult.ResultType.FAILURE)
            .assertFailureMessages(containsText("failure message"))
    }

    def "HTML report only shows tabs that have content"() {
        given:
        buildFile << passingTask("passing", true)
        buildFile << failingTask("failing")

        when:
        fails("passing", "failing", "--continue")

        then:
        def passingResults = resultsFor("tests/passing")
        passingResults.testPath(":passing suite").onlyRoot()
            .assertSummaryCounts(1, 0, 0)
            .assertTabs("children")
        passingResults.testPath(":passing suite:passing test").onlyRoot()
            .assertSummaryCounts(1, 0, 0)
            .assertTabs("standard output", "error output")
        resultsFor("tests/failing").testPath(":failing suite:failing test").onlyRoot()
            .assertSummaryCounts(1, 1, 0)
            .assertTabs("failure")
            .assertFailureMessages(containsText("failure message"))
    }

    def "HTML report does not emit a page for skipped tests without details"() {
        given:
        buildFile """
            import java.time.Instant

            abstract class SkippingCustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "skipping",
                        getLayout().getBuildDirectory().dir("test-results/skipping").get(),
                        getLayout().getBuildDirectory().dir("reports/tests/skipping").get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup("skipping suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest("skipped test", "skipped test")) {
                                 myTest.started(Instant.now())
                                 myTest.skipped(Instant.now())
                            }
                            try (def myTest = mySuite.reportTest("skipped test with output", "skipped test with output")) {
                                 myTest.started(Instant.now())
                                 myTest.output(Instant.now(), TestOutputEvent.Destination.StdOut, "standard out text")
                                 myTest.skipped(Instant.now())
                            }
                            mySuite.succeeded(Instant.now())
                       }
                       reporter.succeeded(Instant.now())
                   }
                }
            }

            tasks.register("skipping", SkippingCustomTestTask)
        """

        when:
        succeeds("skipping")

        then:
        def results = resultsFor("tests/skipping")
        results.testPath(":skipping suite").onlyRoot()
            .assertSummaryCounts(2, 0, 2)
            .assertChildrenInTab("Skipped", "skipped test", "skipped test with output")
        !results.testPathExists(":skipping suite:skipped test")
        results.testPathExists(":skipping suite:skipped test with output")
        results.testPath(":skipping suite:skipped test with output").onlyRoot()
            .assertTabs("standard output")
    }

    def "HTML report contains metadata from both suites"() {
        given:
        buildFile """
            abstract class CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        name,
                        getLayout().getBuildDirectory().dir("test-results/" + name).get(),
                        getLayout().getBuildDirectory().dir("reports/tests/" + name).get()
                    )) {
                       reporter.started(Instant.now())
                       for (int i = 0; i < 2; i++) {
                           try (def mySuite = reporter.reportTestGroup(name + " suite")) {
                                mySuite.started(Instant.now())
                                try (def myTest = mySuite.reportTest(name + " test", name + " test")) {
                                     myTest.started(Instant.now())
                                     myTest.succeeded(Instant.now())
                                }
                                mySuite.metadata(Instant.now(), "index", ""+i)
                                mySuite.succeeded(Instant.now())
                           }
                       }
                       reporter.failed(Instant.now())
                   }
                }
            }
            tasks.register("doubled", CustomTestTask)
        """

        when:
        fails("doubled")

        then:
        def results = resultsFor("tests/doubled")
        results
            .testPath(":doubled suite")
            .onlyRoot()
            .assertOnlyChildrenExecuted("doubled test", "doubled test")
            .assertMetadata(ImmutableListMultimap.of(
                "index", "0",
                "index", "1"
            ).entries().toList())
    }

    def "HTML report is correct when test group is re-emitted without children"() {
        given:
        buildFile reemitsGroupWithoutChildren("succeeded(Instant.now())")

        when:
        succeeds("reemitted")

        then:
        def results = resultsFor("tests/reemitted")
        results
            .testPath(":reemitted suite")
            .onlyRoot()
            .assertChildCount(1, 0)
            .assertSummaryCounts(1, 0, 0)
        results
            .testPath(":")
            .onlyRoot()
            .assertSummaryCounts(1, 0, 0)
    }

    def "HTML report shows failure of test group re-emitted without children as an execution error"() {
        given:
        buildFile reemitsGroupWithoutChildren("failed(Instant.now(), \"lost worker\")", "failed(Instant.now())")

        when:
        fails("reemitted")

        then:
        def results = resultsFor("tests/reemitted")
        results
            .testPath(":reemitted suite")
            .onlyRoot()
            .assertOnlyChildrenExecuted("reemitted test", "executionError")
            .assertChildrenFailed("executionError")
            .assertSummaryCounts(2, 1, 0)
            .assertChildrenInTab("Failed", "executionError")
        results
            .testPath(":reemitted suite:executionError")
            .onlyRoot()
            .assertHasResult(TestResult.ResultType.FAILURE)
            .assertFailureMessages(containsText("lost worker"))
        results
            .testPath(":")
            .onlyRoot()
            .assertSummaryCounts(2, 1, 0)
            .assertChildrenInTab("Failed", "reemitted suite")
    }

    def "HTML report does not count test group skipped when re-emitted without children"() {
        given:
        buildFile reemitsGroupWithoutChildren("skipped(Instant.now())")

        when:
        succeeds("reemitted")

        then:
        def results = resultsFor("tests/reemitted")
        results
            .testPath(":reemitted suite")
            .onlyRoot()
            .assertChildCount(1, 0)
            .assertSummaryCounts(1, 0, 0)
        results
            .testPath(":")
            .onlyRoot()
            .assertSummaryCounts(1, 0, 0)
            .assertChildrenInTab("Skipped")
    }

    def "HTML report shows test group that fails with only passing children as failed"() {
        given:
        buildFile """
            abstract class CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        name,
                        getLayout().getBuildDirectory().dir("test-results/" + name).get(),
                        getLayout().getBuildDirectory().dir("reports/tests/" + name).get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup(name + " suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest(name + " test", name + " test")) {
                                 myTest.started(Instant.now())
                                 myTest.succeeded(Instant.now())
                            }
                            mySuite.failed(Instant.now(), "teardown failed")
                       }
                       reporter.failed(Instant.now())
                   }
                }
            }
            tasks.register("failing", CustomTestTask)
        """

        when:
        fails("failing")

        then:
        def results = resultsFor("tests/failing")
        results
            .testPath(":failing suite")
            .onlyRoot()
            .assertSummaryCounts(1, 0, 0)
        results
            .testPath(":")
            .onlyRoot()
            .assertSummaryCounts(1, 0, 0)
            .assertChildrenInTab("Failed", "failing suite")
    }

    /**
     * A task that reports a test group with a single passing test, then reports the same group again without any children.
     */
    private static String reemitsGroupWithoutChildren(String secondRunOutcome, String rootOutcome = "succeeded(Instant.now())") {
        return """
            abstract class CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        name,
                        getLayout().getBuildDirectory().dir("test-results/" + name).get(),
                        getLayout().getBuildDirectory().dir("reports/tests/" + name).get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup(name + " suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest(name + " test", name + " test")) {
                                 myTest.started(Instant.now())
                                 myTest.succeeded(Instant.now())
                            }
                            mySuite.succeeded(Instant.now())
                       }
                       try (def mySuite = reporter.reportTestGroup(name + " suite")) {
                            mySuite.started(Instant.now())
                            mySuite.${secondRunOutcome}
                       }
                       reporter.${rootOutcome}
                   }
                }
            }
            tasks.register("reemitted", CustomTestTask)
        """
    }

    def "links to the aggregate report when test fails"() {
        given:
        buildFile << failingTask("failing")

        when:
        fails("failing")

        then:
        failure.assertHasCause("Test(s) failed.")
        resultsFor("tests/failing")
            .testPath(":failing suite")
            .onlyRoot()
            .assertChildCount(1, 1)

        def aggregateReport = AggregateTestReportFixture.of(testDirectory)
        outputContains("There were failing tests. See the report at: " + new ConsoleRenderer().asClickableFileUrl(aggregateReport.indexFile))
        aggregateReport.rows == [new AggregateTestReportFixture.Row("failing", "../tests/failing/index.html", "failed", 1, 0, 1, 0)]
    }

    def "prints aggregate test results URL if one of several test tasks fails"() {
        given:
        buildFile << passingTask("passing")
        buildFile << failingTask("failing")

        when:
        fails("passing", "failing", "--continue")

        then:
        def aggregateReport = AggregateTestReportFixture.of(testDirectory)
        outputContains("There were failing tests. See the report at: " + new ConsoleRenderer().asClickableFileUrl(aggregateReport.indexFile))
        aggregateReport.totals == [tests: "2", failures: "1", skipped: "0", successful: "50%"]
        aggregateReport.rows*.name() == ["failing", "passing"]
        aggregateReport.failedRows*.name() == ["failing"]
    }

    def "prints aggregate test results URL if multiple test tasks fail"() {
        given:
        buildFile << failingTask("failing1")
        buildFile << failingTask("failing2")

        when:
        fails("failing1", "failing2", "--continue")

        then:
        failure.assertHasDescription("Execution failed for task ':failing1'.")
        resultsFor("tests/failing1")
            .testPath(":failing1 suite")
            .onlyRoot()
            .assertChildCount(1, 1)

        failure.assertHasDescription("Execution failed for task ':failing2'.")
        resultsFor("tests/failing2")
            .testPath(":failing2 suite")
            .onlyRoot()
            .assertChildCount(1, 1)

        def aggregateReport = AggregateTestReportFixture.of(testDirectory)
        outputContains("There were failing tests. See the report at: " + new ConsoleRenderer().asClickableFileUrl(aggregateReport.indexFile))
        aggregateReport.rows*.name() == ["failing1", "failing2"]
        aggregateReport.linkedReport("failing1") == file("build/reports/tests/failing1/index.html")
        aggregateReport.linkedReport("failing2") == file("build/reports/tests/failing2/index.html")
    }

    def "aggregate report shows test executions that failed without failed tests as failed"() {
        given:
        buildFile << failingWithoutFailedTestsTask("broken1")
        buildFile << failingWithoutFailedTestsTask("broken2")

        when:
        fails("broken1", "broken2", "--continue")

        then:
        failure.assertHasFailures(2)

        def aggregateReport = AggregateTestReportFixture.of(testDirectory)
        outputContains("There were failing tests. See the report at: " + new ConsoleRenderer().asClickableFileUrl(aggregateReport.indexFile))
        aggregateReport.rows == [
            new AggregateTestReportFixture.Row("broken1", "../tests/broken1/index.html", "failed", 1, 1, 0, 0),
            new AggregateTestReportFixture.Row("broken2", "../tests/broken2/index.html", "failed", 1, 1, 0, 0)
        ]
        aggregateReport.failedRows*.name() == ["broken1", "broken2"]
    }

    def "aggregate report shows test executions with a failed test group as failed"() {
        given:
        buildFile("""
            abstract class CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        name,
                        getLayout().getBuildDirectory().dir("test-results/" + name).get(),
                        getLayout().getBuildDirectory().dir("reports/tests/" + name).get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup(name + " suite")) {
                            mySuite.started(Instant.now())
                            if (${hasChildren}) {
                                try (def myTest = mySuite.reportTest(name + " test", name + " test")) {
                                     myTest.started(Instant.now())
                                     myTest.succeeded(Instant.now())
                                }
                            }
                            mySuite.failed(Instant.now(), "suite failed")
                       }
                       reporter.succeeded(Instant.now())
                   }
                }
            }
            tasks.register("groupFailed", CustomTestTask)
        """)

        when:
        succeeds("groupFailed")

        then:
        def aggregateReport = AggregateTestReportFixture.of(testDirectory)
        outputContains("There were failing tests. See the report at: " + new ConsoleRenderer().asClickableFileUrl(aggregateReport.indexFile))
        def tests = hasChildren ? 1 : 0
        aggregateReport.rows == [new AggregateTestReportFixture.Row("groupFailed", "../tests/groupFailed/index.html", "failed", tests, tests, 0, 0)]
        aggregateReport.failedRows*.name() == ["groupFailed"]

        where:
        hasChildren << [false, true]
    }

    def "aggregate report shows test executions with a failed test group re-emitted without children as failed"() {
        given:
        buildFile << reemitsGroupWithoutChildren("failed(Instant.now(), \"lost worker\")")

        when:
        succeeds("reemitted")

        then:
        def aggregateReport = AggregateTestReportFixture.of(testDirectory)
        aggregateReport.rows == [new AggregateTestReportFixture.Row("reemitted", "../tests/reemitted/index.html", "failed", 1, 1, 0, 0)]
    }

    def "stale aggregate reports are deleted if no tests were executed"() {
        given:
        buildFile << failingTask("failing")

        when:
        fails("failing")

        then:
        def aggregateReportFile = file("build/reports/aggregate-test-results/index.html")
        aggregateReportFile.assertExists()

        // Run again without any tests
        when:
        succeeds("help")

        then:
        aggregateReportFile.assertDoesNotExist()
    }

    def "aggregate report lists test executions by name"() {
        given:
        buildFile << passingTask("aFirst")
        buildFile << failingTask("bSecond")
        buildFile << failingTask("cThird")
        buildFile << passingTask("dFourth")

        when:
        fails("--continue", "aFirst", "bSecond", "cThird", "dFourth")

        then:
        failure.assertHasFailures(2)

        AggregateTestReportFixture.of(testDirectory).rows*.name() == ["aFirst", "bSecond", "cThird", "dFourth"]
        AggregateTestReportFixture.of(testDirectory).failedRows*.name() == ["bSecond", "cThird"]
    }

    def "aggregate report disambiguates test executions with the same name and links to each of their reports"() {
        given:
        buildFile <<
            """
            abstract class CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @Input
                abstract Property<String> getChangingString()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "TheSameName",
                        getLayout().getBuildDirectory().dir("test-results/\${getChangingString().get()}").get(),
                        getLayout().getBuildDirectory().dir("reports/tests/\${getChangingString().get()}").get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup("TheSameName suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest("\${getChangingString().get()} test", "\${getChangingString().get()} test")) {
                                 myTest.started(Instant.now())
                                 myTest.succeeded(Instant.now())
                            }
                            mySuite.succeeded(Instant.now())
                       }
                       reporter.succeeded(Instant.now())
                   }
                }
            }

            tasks.register("theSameName1", CustomTestTask) {
                changingString = "theSameName1"
            }
            tasks.register("theSameName2", CustomTestTask) {
                changingString = "theSameName2"
            }
            """

        when:
        succeeds("theSameName1", "theSameName2")


        then:
        AggregateTestReportFixture.of(testDirectory).rows*.name() == ["TheSameName (1)", "TheSameName (2)"]
        AggregateTestReportFixture.of(testDirectory).rows*.href() == ["../tests/theSameName1/index.html", "../tests/theSameName2/index.html"]
    }

    def "child results are sorted lexicographically ignoring case"() {
        given:
        def identifyingString = "the test is: "
        def theResults = [
            "b", "z", "[", "4", "*", "!", "Θ", "Δ", "a", ":", "foo", "Foo", "bar", "Bar"
        ]

        def resultProducers = ""
        for (def result : theResults) {
            resultProducers += """
                try (def myTest = reporter.reportTest("${identifyingString}${result}", "${identifyingString}${result}")) {
                     myTest.started(Instant.now())
                     Thread.sleep(10)
                     myTest.succeeded(Instant.now())
                }
            """
        }

        buildFile <<
            """
            abstract class CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "MyTest",
                        getLayout().getBuildDirectory().dir("test-results/\${name}").get(),
                        getLayout().getBuildDirectory().dir("reports/tests/\${name}").get()
                    )) {
                        reporter.started(Instant.now())
                        ${resultProducers}
                        reporter.succeeded(Instant.now())
                    }
                }
            }

            tasks.register("test", CustomTestTask)
            """

        when:
        succeeds("test")


        then:
        def tests = resultsFor(testDirectory)
        def testNames = theResults.collect { "the test is: " + it }.toSorted(GUtil.caseInsensitive())
        tests.testPath(":").onlyRoot().assertOnlyChildrenExecuted(*testNames)
    }

    def "HTML report renders sortable markup for test-results tables"() {
        given:
        buildFile << passingTask("passing")

        when:
        succeeds("passing")

        then:
        def results = resultsFor("tests/passing")
        // Table is marked sortable and its data rows live inside a <tbody>
        results.assertHtml("table.test-results.sortable > tbody > tr") {
            assert !it.isEmpty()
        }
        // Numeric columns default to descending on first click
        results.assertHtml("table.test-results th[data-sort-default=desc]") {
            def headers = it*.text()
            assert headers.containsAll(["Tests", "Failures", "Skipped", "Duration"])
            assert !headers.contains("Success rate")
            assert !headers.contains("Child")
        }
        // Duration cells carry a numeric data-sort-value (parseable as a long)
        results.assertHtml("table.test-results > tbody > tr > td[data-sort-value]") {
            assert !it.isEmpty()
            it.each { cell ->
                Long.parseLong(cell.attr("data-sort-value"))
            }
        }
    }

    def "HTML report contains custom entries from contributors"() {
        given:
        buildFile << contributorTask("""
            abstract class CustomContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut ->
                        htmlOut.append("<p class='name'>").append(context.testDescriptor.displayName).append("</p>")
                        htmlOut.append("<p class='composite'>").append(String.valueOf(context.testDescriptor.composite)).append("</p>")
                        htmlOut.append("<p class='result'>").append(context.resultType.name()).append("</p>")
                        htmlOut.append("<p class='unclosed'>unclosed")
                    }
                }
            }
        """, 'entries.register("Custom", CustomContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")

        results.getAllTabNames("suite/withOutput.html").contains("Custom")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template[shadowrootmode=open] > p.name") {
            assert it*.text() == ["withOutput"]
        }
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.composite") {
            assert it*.text() == ["false"]
        }
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.result") {
            assert it*.text() == ["SUCCESS"]
        }
        // The unclosed element is closed by the end of the shadow root template, so it shouldn't affect the rest of the page
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.unclosed") {
            assert it*.text() == ["unclosed"]
        }
        results.assertHtml("suite/withOutput.html", "pre") {
            assert it.every { pre -> pre.parents().every { !it.hasClass("unclosed") } }
        }

        results.assertHtml("suite/failing.html", ".custom-entry > template > p.result") {
            assert it*.text() == ["FAILURE"]
        }

        // Containers get entries too
        results.assertHtml("suite/index.html", ".custom-entry > template > p.name") {
            assert it*.text() == ["suite"]
        }
        results.assertHtml("suite/index.html", ".custom-entry > template > p.composite") {
            assert it*.text() == ["true"]
        }
    }

    def "contributor receives key-value metadata and file attachments"() {
        given:
        buildFile << contributorTask("""
            abstract class MetadataContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut ->
                        context.metadataEvents.each { event ->
                            if (event instanceof TestKeyValueDataEvent) {
                                htmlOut.append("<p class='event'>values: \${event.values}</p>")
                            } else if (event instanceof TestFileAttachmentDataEvent) {
                                htmlOut.append("<p class='event'>file: \${event.path.fileName}, \${event.mediaType}, \${event.path.toFile().text}</p>")
                            }
                        }
                    }
                }
            }
        """, 'entries.register("Metadata", MetadataContributor)', """
            def screenshot = new File(temporaryDir, "screenshot.png")
            screenshot.text = "screenshot content"
            def log = new File(temporaryDir, "test.log")
            log.text = "log content"
            myTest.metadata(Instant.now(), "browser", "firefox")
            myTest.attachFile(Instant.now(), screenshot.toPath(), "image/png")
            myTest.metadata(Instant.now(), [width: "800", height: "600"])
            myTest.attachFile(Instant.now(), log.toPath())
        """)

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.event") {
            assert it*.text() == [
                "values: [browser:firefox]",
                "file: screenshot.png, image/png, screenshot content",
                "values: [width:800, height:600]",
                "file: test.log, null, log content",
            ]
        }
    }

    def "HTML report contains an entry when its contributor writes blank HTML"() {
        given:
        buildFile << contributorTask("""
            abstract class EmptyContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut -> }
                }
            }
        """, 'entries.register("Empty", EmptyContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.getAllTabNames("suite/withOutput.html").contains("Empty")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template") {
            assert it.every { it.childNodes().isEmpty() }
        }
    }

    def "HTML report does not contain an entry when its contributor returns an empty contribution"() {
        given:
        buildFile << contributorTask("""
            abstract class LeafOnlyContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    if (context.testDescriptor.composite) {
                        return TestReportEntryContribution.empty()
                    }
                    TestReportEntryContribution.html { htmlOut -> htmlOut.append("<p class='leaf'>leaf</p>") }
                }
            }
        """, 'entries.register("Leaf only", LeafOnlyContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        !results.getAllTabNames("suite/index.html").contains("Leaf only")
        results.getAllTabNames("suite/withOutput.html").contains("Leaf only")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.leaf") {
            assert it*.text() == ["leaf"]
        }
    }

    def "HTML report contains a page for a test without other details when a contributor returns a contribution for it"() {
        given:
        buildFile << contributorTask("""
            abstract class EveryTestContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut -> htmlOut.append("<p class='every'>every</p>") }
                }
            }
        """, 'entries.register("Every", EveryTestContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.assertHtml("suite/withoutOutput.html", ".custom-entry > template > p.every") {
            assert it*.text() == ["every"]
        }
        results.assertHtml("suite/index.html", "a[href='withoutOutput.html']") {
            assert it*.text() == ["withoutOutput"]
        }
    }

    def "HTML report does not contain a page for a test without other details when a contributor returns an empty contribution for it"() {
        given:
        buildFile << contributorTask("""
            abstract class OtherTestsContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    if (context.testDescriptor.name == "withoutOutput") {
                        return TestReportEntryContribution.empty()
                    }
                    TestReportEntryContribution.html { htmlOut -> htmlOut.append("<p class='other'>other</p>") }
                }
            }
        """, 'entries.register("Other", OtherTestsContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        !file("build/reports/tests/custom/suite/withoutOutput.html").exists()
        results.assertHtml("suite/index.html", ".test-results td:first-child") {
            def cells = it.findAll { it.text() == "withoutOutput" }
            assert !cells.isEmpty()
            assert cells.every { it.select("a").isEmpty() }
        }
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.other") {
            assert it*.text() == ["other"]
        }
    }

    def "HTML report contains large custom entries with text and comments between elements"() {
        given:
        buildFile << contributorTask("""
            abstract class LargeContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut ->
                        htmlOut.append("before")
                        for (int i = 0; i < 10000; i++) {
                            htmlOut.append("<!-- comment --><p class='line'>line ").append(String.valueOf(i)).append("</p>")
                            htmlOut.append('|')
                        }
                        htmlOut.append("after")
                    }
                }
            }
        """, 'entries.register("Large", LargeContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.line") {
            assert it.size() == 10000
            assert it.first().text() == "line 0"
            assert it.last().text() == "line 9999"
        }
        results.assertHtml("suite/withOutput.html", ".custom-entry > template") {
            def entry = it.first()
            assert entry.ownText() == "before" + ("|" * 10000) + "after"
            assert entry.html().contains("<!-- comment -->")
        }
    }

    def "build fails when a contributor fails #scenario"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            abstract class BoomContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    ${contributionFor}
                }
            }
        """, 'entries.register("Boom", BoomContributor)')

        when:
        fails("custom")

        then:
        failure.assertHasCause("Could not render custom test report entry 'Boom' with BoomContributor.")
        failure.assertHasCause("boom!")
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Custom test report entry cannot be rendered"
            contextualLabel == "Could not render custom test report entry 'Boom' with BoomContributor."
            solutions.empty
            definition.documentationLink.url == documentationRegistry.getDocumentationFor("test_reporting_api", "sec:custom_test_report_entries")
        }

        where:
        scenario                       | contributionFor
        "creating contribution"        | 'throw new RuntimeException("boom!")'
        "writing HTML of contribution" | 'TestReportEntryContribution.html { htmlOut -> htmlOut.append("<p>partial"); throw new RuntimeException("boom!") }'
    }

    def "build fails with a problem for each entry that cannot be rendered"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            abstract class BoomContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    if (context.testDescriptor.name == "custom") {
                        throw new RuntimeException("boom!")
                    }
                    TestReportEntryContribution.empty()
                }
            }
            abstract class NullContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    context.testDescriptor.name == "withOutput" ? null : TestReportEntryContribution.empty()
                }
            }
        """, """
            entries.register("Boom", BoomContributor)
            entries.register("Null", NullContributor)
        """)

        when:
        fails("custom")

        then:
        failure.assertHasCause("Could not render custom test report entry 'Boom' with BoomContributor.")
        failure.assertHasCause("Could not render custom test report entry 'Null' with NullContributor.")
        verifyAll(findReceivedProblem { it.contextualLabel == "Could not render custom test report entry 'Boom' with BoomContributor." }) {
            fqid == "Verification:Testing:Custom test report entry cannot be rendered"
            solutions.empty
        }
        verifyAll(findReceivedProblem { it.contextualLabel == "Could not render custom test report entry 'Null' with NullContributor." }) {
            fqid == "Verification:Testing:Custom test report entry cannot be rendered"
            solutions == ["Create the contribution with TestReportEntryContribution.html(...) or TestReportEntryContribution.empty()."]
        }
    }

    def "aggregate report shows the test execution when generating its HTML report fails"() {
        given:
        buildFile << contributorTask("""
            abstract class BoomContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    throw new RuntimeException("boom!")
                }
            }
        """, 'entries.register("Boom", BoomContributor)')

        when:
        fails("custom")

        then:
        AggregateTestReportFixture.of(testDirectory).rows == [new AggregateTestReportFixture.Row("custom", null, "failed", 3, 2, 1, 0)]
    }

    def "build fails when a contributor returns null"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            abstract class NullContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    null
                }
            }
        """, 'entries.register("Null", NullContributor)')

        when:
        fails("custom")

        then:
        failure.assertHasCause("Could not render custom test report entry 'Null' with NullContributor.")
        failure.assertHasCause("Unsupported contribution: null. Contributions must be created with the static factory methods of org.gradle.api.tasks.testing.TestReportEntryContribution.")
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Custom test report entry cannot be rendered"
            contextualLabel == "Could not render custom test report entry 'Null' with NullContributor."
            solutions == ["Create the contribution with TestReportEntryContribution.html(...) or TestReportEntryContribution.empty()."]
        }
        failure.assertHasErrorOutput("""Could not generate test report to '${file("build/reports/tests/custom")}'.
  Custom test report entry cannot be rendered
    Could not render custom test report entry 'Null' with NullContributor.
""")
    }

    def "build fails when a contributor writes #tag"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            abstract class TemplateContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut ->
                        ${appends.collect { "htmlOut.append('${it}')" }.join("\n")}
                    }
                }
            }
        """, 'entries.register("Template", TemplateContributor)')

        when:
        fails("custom")

        then:
        failure.assertHasCause("Could not render custom test report entry 'Template' with TemplateContributor.")
        failure.assertHasCause("The HTML of a custom test report entry must not contain <template> tags, as they could break out of the entry. Found '${found}'.")
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Custom test report entry cannot be rendered"
            contextualLabel == "Could not render custom test report entry 'Template' with TemplateContributor."
            solutions == [
                "Remove the <template> tags from the HTML of the entry.",
                "Escape the <template> tags as &lt;template&gt; to show them as text."
            ]
        }

        where:
        tag                                       | appends                            | found
        "a template start tag"                    | ["<template>"]                     | "<template"
        "a template end tag"                      | ["<p></p></template>"]             | "</template"
        "an upper case template end tag"          | ["</TEMPLATE >"]                   | "</TEMPLATE"
        "a template end tag split across appends" | ["<p></tem", "plate", ">"]         | "</template"
        "a template start tag with an attribute"  | ["<template shadowrootmode=open>"] | "<template"
    }

    def "build fails when a contributor leaves #comment"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            abstract class CommentContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut ->
                        ${appends.collect { "htmlOut.append('${it}')" }.join("\n")}
                    }
                }
            }
        """, 'entries.register("Comment", CommentContributor)')

        when:
        fails("custom")

        then:
        failure.assertHasCause("Could not render custom test report entry 'Comment' with CommentContributor.")
        failure.assertHasCause("The HTML of a custom test report entry must not end inside a comment, as it would hide the end of the entry. The unclosed comment starts with '${commentStart}'.")
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Custom test report entry cannot be rendered"
            contextualLabel == "Could not render custom test report entry 'Comment' with CommentContributor."
            solutions == [
                "Close the comment with -->.",
                "Escape the start of the comment as &lt;!-- to show it as text."
            ]
        }

        where:
        comment                                                   | appends                                  | commentStart
        "an unclosed comment"                                     | ["<p>a</p><!-- unclosed"]                | "<!-- unclosed"
        "an unclosed comment after a closed one"                  | ["<!-- closed --><p>a</p><!-- unclosed"] | "<!-- unclosed"
        "an unclosed comment with its start split across appends" | ["<!", "-", "- unclosed"]                | "<!-- unclosed"
        "an unclosed comment containing ->"                       | ["<!-- a -> b"]                          | "<!-- a -> b"
        "an unclosed comment ending in !>"                        | ["<!--!>"]                               | "<!--!>"
    }

    def "contributor can write closed comments"() {
        given:
        buildFile << contributorTask("""
            abstract class CommentContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut ->
                        htmlOut.append("<!-- normal --><!--><!---><!-- bang --!><!-- split -")
                        htmlOut.append("->")
                        htmlOut.append("<p class='after'>after</p>")
                    }
                }
            }
        """, 'entries.register("Comment", CommentContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.after") {
            assert it*.text() == ["after"]
        }
    }

    def "contributor can write custom elements starting with template"() {
        given:
        buildFile << contributorTask("""
            abstract class TemplateLikeContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.html { htmlOut -> htmlOut.append("<template-like>ok</template-like>") }
                }
            }
        """, 'entries.register("Template like", TemplateLikeContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > template-like") {
            assert it*.text() == ["ok"]
        }
    }

    def "build fails when registering an entry with #description"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            abstract class NamedContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.empty()
                }
            }
        """, "entries.register('${entryName}', NamedContributor)")

        when:
        fails("custom")

        then:
        failure.assertHasCause("Invalid custom test report entry name\n  ${expectedMessage}")
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Invalid custom test report entry name"
            contextualLabel == expectedMessage
            solutions == [solution]
        }

        where:
        description                              | entryName         | expectedMessage                                                                                            | solution
        "an empty entry name"                    | ""                | "The name of the custom test report entry registered with contributor NamedContributor must not be blank." | "Use an entry name that isn't blank."
        "a blank entry name"                     | "   "             | "The name of the custom test report entry registered with contributor NamedContributor must not be blank." | "Use an entry name that isn't blank."
        "an entry name with leading whitespace"  | " Custom"         | "Custom test report entry name ' Custom' must not have leading or trailing whitespace."                    | "Remove the leading and trailing whitespace from the entry name."
        "an entry name with trailing whitespace" | "Custom "         | "Custom test report entry name 'Custom ' must not have leading or trailing whitespace."                    | "Remove the leading and trailing whitespace from the entry name."
        "a reserved single-word entry name"      | "failure"         | "Custom test report entry name 'failure' is reserved for a built-in entry."                                | "Use an entry name that isn't used by a built-in entry. The built-in entries are 'attachments', 'children', 'data', 'error output', 'failure', 'skip reason', and 'standard output'."
        "a reserved multi-word entry name"       | "standard output" | "Custom test report entry name 'standard output' is reserved for a built-in entry."                        | "Use an entry name that isn't used by a built-in entry. The built-in entries are 'attachments', 'children', 'data', 'error output', 'failure', 'skip reason', and 'standard output'."
    }

    def "build fails when two entries use the same name"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            abstract class FirstContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.empty()
                }
            }

            abstract class SecondContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.empty()
                }
            }
        """, """
            entries.register("Custom", FirstContributor)
            entries.register("Custom", SecondContributor)
        """)

        when:
        fails("custom")

        then:
        def expectedMessage = "Custom test report entry 'Custom' cannot be registered with contributor SecondContributor, as it is already registered with contributor FirstContributor."
        failure.assertHasCause("Duplicate custom test report entry name\n  ${expectedMessage}")
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Duplicate custom test report entry name"
            contextualLabel == expectedMessage
            solutions == ["Use a different entry name for one of the entries."]
        }
    }

    def "contributor receives its parameters"() {
        given:
        buildFile << contributorTask("""
            interface GreetingParameters extends TestReportEntryContributorParameters {
                @Input
                Property<String> getGreeting()
            }

            abstract class GreetingContributor implements TestReportEntryContributor<GreetingParameters> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    def greeting = parameters.greeting.get()
                    TestReportEntryContribution.html { htmlOut ->
                        htmlOut.append("<p class='greeting'>").append(greeting).append("</p>")
                    }
                }
            }
        """, 'entries.register("Greeting", GreetingContributor) { it.greeting.set("hello") }')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.greeting") {
            assert it*.text() == ["hello"]
        }
    }

    def "contributor is created for each test run"() {
        given:
        buildFile << contributorTask("""
            abstract class CountingContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                private int calls = 0

                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    calls++
                    def count = calls
                    TestReportEntryContribution.html { htmlOut ->
                        htmlOut.append("<p class='calls'>").append(String.valueOf(count)).append("</p>")
                    }
                }
            }
        """, 'entries.register("Counting", CountingContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        ["suite/index.html", "suite/withOutput.html", "suite/failing.html"].each { page ->
            results.assertHtml(page, ".custom-entry > template > p.calls") {
                assert it*.text() == ["1"]
            }
        }
    }

    def "contributor can inject services"() {
        given:
        buildFile << contributorTask("""
            abstract class InjectingContributor implements TestReportEntryContributor<TestReportEntryContributorParameters.None> {
                @Inject
                abstract ProviderFactory getProviders()

                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    def value = providers.provider { "injected" }.get()
                    TestReportEntryContribution.html { htmlOut ->
                        htmlOut.append("<p class='injected'>").append(value).append("</p>")
                    }
                }
            }
        """, 'entries.register("Injecting", InjectingContributor)')

        when:
        fails("custom")

        then:
        def results = resultsFor("tests/custom")
        results.assertHtml("suite/withOutput.html", ".custom-entry > template > p.injected") {
            assert it*.text() == ["injected"]
        }
    }

    def "custom task is out of date when a parameter of a contributor changes"() {
        given:
        buildFile """
            import org.gradle.api.tasks.testing.TestReportEntryContributorParameters

            interface GreetingParameters extends TestReportEntryContributorParameters {
                @Input
                Property<String> getGreeting()
            }

            abstract class GreetingContributor implements TestReportEntryContributor<GreetingParameters> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    def greeting = parameters.greeting.get()
                    TestReportEntryContribution.html { htmlOut ->
                        htmlOut.append("<p class='greeting'>").append(greeting).append("</p>")
                    }
                }
            }

            abstract class PassingContributorTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @Nested
                abstract CustomHtmlReportEntries getCustomHtmlReportEntries()

                @OutputDirectory
                abstract DirectoryProperty getBinaryResultsDirectory()

                @OutputDirectory
                abstract DirectoryProperty getHtmlReportDirectory()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "custom",
                        binaryResultsDirectory.get(),
                        htmlReportDirectory.get()
                    ) { spec ->
                        spec.customHtmlReportEntries = customHtmlReportEntries
                    }) {
                        reporter.started(Instant.now())
                        try (def mySuite = reporter.reportTestGroup("suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest("passing", "passing")) {
                                myTest.started(Instant.now())
                                myTest.succeeded(Instant.now())
                            }
                            mySuite.succeeded(Instant.now())
                        }
                        reporter.succeeded(Instant.now())
                    }
                }
            }

            def greeting = providers.gradleProperty("greeting").getOrElse("hello")
            tasks.register("custom", PassingContributorTask) {
                binaryResultsDirectory = layout.buildDirectory.dir("test-results/custom")
                htmlReportDirectory = layout.buildDirectory.dir("reports/tests/custom")
                customHtmlReportEntries.register("Greeting", GreetingContributor) {
                    it.greeting.set(greeting)
                }
            }
        """

        when:
        succeeds("custom")
        succeeds("custom")

        then:
        skipped(":custom")

        when:
        succeeds("custom", "-Pgreeting=bye")

        then:
        executedAndNotSkipped(":custom")
        resultsFor("tests/custom").assertHtml("suite/passing.html", ".custom-entry > template > p.greeting") {
            assert it*.text() == ["bye"]
        }
    }

    def "build fails when an entry cannot be registered because #scenario"() {
        given:
        enableProblemsApiCheck()
        buildFile << contributorTask("""
            interface ObjectParameters extends TestReportEntryContributorParameters {
                // Not an input, so the value is first read when it's isolated
                @Internal
                Property<Object> getValue()
            }

            abstract class RawContributor implements TestReportEntryContributor {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.empty()
                }
            }

            abstract class ObjectContributor implements TestReportEntryContributor<ObjectParameters> {
                TestReportEntryContribution contributionFor(TestReportEntryContext context) {
                    TestReportEntryContribution.empty()
                }
            }
        """, registration)

        when:
        fails("custom")

        then:
        def expectedMessage = "Could not register custom test report entry 'Broken' with contributor ${contributorType}."
        failure.assertHasCause("Custom test report entry cannot be registered\n  ${expectedMessage}")
        failure.assertHasCause(cause)
        verifyAll(receivedProblem) {
            fqid == "Verification:Testing:Custom test report entry cannot be registered"
            contextualLabel == expectedMessage
            solutions == expectedSolutions
        }

        where:
        scenario                                             | contributorType     | registration                                                                            | cause                                                | expectedSolutions
        "its contributor does not declare a parameters type" | "RawContributor"    | 'entries.register("Broken", RawContributor)'                                            | "Could not create the parameters for RawContributor" | ["Declare the parameters type as the type argument of TestReportEntryContributor, or use TestReportEntryContributorParameters.None."]
        "its parameters cannot be isolated"                  | "ObjectContributor" | 'entries.register("Broken", ObjectContributor) { it.value.set(new Object()) }'          | "Could not isolate value"                            | []
        "its parameter action fails"                         | "ObjectContributor" | 'entries.register("Broken", ObjectContributor) { throw new RuntimeException("boom!") }' | "boom!"                                              | []
    }

    /**
     * A task named "custom" that reports a suite with a passing test with output and a failing test, using the given contributor registrations.
     * The passing test with output also runs {@code extraEvents}, which can report more events to {@code myTest}.
     */
    def contributorTask(@GroovyBuildScriptLanguage String contributorClasses, @GroovyBuildScriptLanguage String contributorRegistrations, @GroovyBuildScriptLanguage String extraEvents = "") {
        """
            // Nested types of default imports don't resolve in class declarations without an explicit import
            import org.gradle.api.tasks.testing.TestReportEntryContributorParameters

            ${contributorClasses}

            abstract class ContributorCustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @Nested
                abstract CustomHtmlReportEntries getCustomHtmlReportEntries()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "custom",
                        getLayout().getBuildDirectory().dir("test-results/custom").get(),
                        getLayout().getBuildDirectory().dir("reports/tests/custom").get()
                    ) { spec ->
                        spec.customHtmlReportEntries = customHtmlReportEntries
                    }) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup("suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest("withOutput", "withOutput")) {
                                 myTest.started(Instant.now())
                                 myTest.output(Instant.now(), org.gradle.api.tasks.testing.TestOutputEvent.Destination.StdOut, "out 1")
                                 myTest.output(Instant.now(), org.gradle.api.tasks.testing.TestOutputEvent.Destination.StdErr, "err 1")
                                 myTest.output(Instant.now(), org.gradle.api.tasks.testing.TestOutputEvent.Destination.StdOut, "out 2")
                                 ${extraEvents}
                                 myTest.succeeded(Instant.now())
                            }
                            try (def myTest = mySuite.reportTest("withoutOutput", "withoutOutput")) {
                                 myTest.started(Instant.now())
                                 myTest.succeeded(Instant.now())
                            }
                            try (def myTest = mySuite.reportTest("failing", "failing")) {
                                 myTest.started(Instant.now())
                                 myTest.failed(Instant.now(), "failure message")
                            }
                            mySuite.failed(Instant.now())
                       }
                       reporter.failed(Instant.now())
                   }
                }
            }

            tasks.register("custom", ContributorCustomTestTask) {
                def entries = it.customHtmlReportEntries
                ${contributorRegistrations}
            }
        """
    }

    def passingTask(String name, boolean print = false) {
        assert !name.toCharArray().any { it.isWhitespace() }

        """
            abstract class ${name}CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "${name}",
                        getLayout().getBuildDirectory().dir("test-results/${name}").get(),
                        getLayout().getBuildDirectory().dir("reports/tests/${name}").get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup("${name} suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest("${name} test", "passing test")) {
                                 myTest.started(Instant.now())
                                 ${print ? 'myTest.output(Instant.now(), org.gradle.api.tasks.testing.TestOutputEvent.Destination.StdOut, "standard out text")' : ""}
                                 ${print ? 'myTest.output(Instant.now(), org.gradle.api.tasks.testing.TestOutputEvent.Destination.StdErr, "standard error text")' : ""}
                                 myTest.succeeded(Instant.now())
                            }
                            mySuite.succeeded(Instant.now())
                       }
                       reporter.succeeded(Instant.now())
                   }
                }
            }

            tasks.register("${name}", ${name}CustomTestTask)
        """
    }

    def failingTask(String name) {
        assert !name.toCharArray().any { it.isWhitespace() }

        """
            abstract class ${name}CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "${name}",
                        getLayout().getBuildDirectory().dir("test-results/${name}").get(),
                        getLayout().getBuildDirectory().dir("reports/tests/${name}").get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup("${name} suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest("${name} test", "failing test")) {
                                 myTest.started(Instant.now())
                                 myTest.failed(Instant.now(), "failure message")
                            }
                            mySuite.failed(Instant.now())
                       }
                       reporter.failed(Instant.now())
                   }
                }
            }

            tasks.register("${name}", ${name}CustomTestTask)
        """
    }

    def failingWithoutFailedTestsTask(String name) {
        assert !name.toCharArray().any { it.isWhitespace() }

        """
            abstract class ${name}CustomTestTask extends DefaultTask {
                @Inject
                abstract TestEventReporterFactory getTestEventReporterFactory()

                @Inject
                abstract ProjectLayout getLayout()

                @TaskAction
                void runTests() {
                    try (def reporter = testEventReporterFactory.createTestEventReporter(
                        "${name}",
                        getLayout().getBuildDirectory().dir("test-results/${name}").get(),
                        getLayout().getBuildDirectory().dir("reports/tests/${name}").get()
                    )) {
                       reporter.started(Instant.now())
                       try (def mySuite = reporter.reportTestGroup("${name} suite")) {
                            mySuite.started(Instant.now())
                            try (def myTest = mySuite.reportTest("${name} test", "passing test")) {
                                 myTest.started(Instant.now())
                                 myTest.succeeded(Instant.now())
                            }
                            mySuite.succeeded(Instant.now())
                       }
                       reporter.failed(Instant.now(), "execution failed")
                   }
                }
            }

            tasks.register("${name}", ${name}CustomTestTask)
        """
    }
}
