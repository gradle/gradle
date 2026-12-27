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

package org.gradle.api.internal.tasks.testing.report.generic

import org.gradle.api.internal.tasks.testing.TestCompleteEvent
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal
import org.gradle.api.internal.tasks.testing.TestStartEvent
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResultStore
import org.gradle.api.internal.tasks.testing.source.DefaultNoSource
import org.gradle.api.tasks.testing.TestFailure
import org.gradle.api.tasks.testing.TestResult
import org.gradle.internal.html.SimpleHtmlWriter
import org.gradle.reporting.ReportRenderer
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path

import static org.gradle.api.tasks.testing.TestResult.ResultType.FAILURE
import static org.gradle.api.tasks.testing.TestResult.ResultType.SUCCESS

class PerRootTabRendererTest extends Specification {

    private static final String RETRIED_MARKER = '<span class="retried" role="img" title="retried" aria-label="retried">\u21BB</span>'

    @TempDir
    Path tempDir

    private int nextDescriptorId = 1
    private TestTreeModel classModel

    def setup() {
        // A test that failed, and passed when it was retried
        def storeDir = tempDir.resolve("store")
        def writer = new SerializableTestResultStore(storeDir, new SerializableTestResult.Codec(storeDir.toAbsolutePath())).openWriter(0)
        try {
            def root = descriptor("root", null)
            writer.started(root, new TestStartEvent(0))
            def testClass = descriptor("FlakyTests", root)
            writer.started(testClass, new TestStartEvent(0))

            def firstRun = descriptor("flaky", testClass)
            writer.started(firstRun, new TestStartEvent(100))
            writer.completed(firstRun, result(100, 200, FAILURE, false), new TestCompleteEvent(200, FAILURE))

            def retriedRun = descriptor("flaky", testClass)
            writer.started(retriedRun, new TestStartEvent(300))
            writer.completed(retriedRun, result(300, 400, SUCCESS, true), new TestCompleteEvent(400, SUCCESS).asRetried())

            writer.completed(testClass, result(0, 400, SUCCESS, false), new TestCompleteEvent(400))
            writer.completed(root, result(0, 400, SUCCESS, false), new TestCompleteEvent(400))
        } finally {
            writer.close()
        }
        def storeForReading = new SerializableTestResultStore(storeDir, new SerializableTestResult.Codec(storeDir.toAbsolutePath()))
        classModel = TestTreeModel.loadModelFromStores([storeForReading]).children[0]
    }

    def "keeps whether each run of a leaf was retried"() {
        expect:
        classModel.perRootInfo[0]*.retried == [false]
        def runs = classModel.children[0].perRootInfo[0]
        runs*.results*.startTime == [[100L], [300L]]
        runs*.retried == [false, true]
    }

    def "marks the retried run in the table of children"() {
        when:
        def html = render(new PerRootTabRenderer.ForChildren(false, { true }, 0, 0), classModel)
        def rows = html.split("<tr>").findAll { it.contains(">flaky<") }

        then:
        // The failed run is listed in the "Failed" and "All" tabs, the retried run only in the "All" tab
        rows.size() == 3
        def retriedRows = rows.findAll { it.contains(RETRIED_MARKER) }
        retriedRows.size() == 1
        retriedRows[0].startsWith('<td class="success">')
        rows.findAll { !it.contains(RETRIED_MARKER) }.every { it.startsWith('<td class="failures">') }
    }

    def "marks the summary of the retried run only"() {
        def leafModel = classModel.children[0]

        expect:
        !render(new PerRootTabRenderer.ForSummary(0, 0), leafModel).contains(RETRIED_MARKER)
        render(new PerRootTabRenderer.ForSummary(0, 1), leafModel).contains('<div class="retried">' + RETRIED_MARKER + '</div>')
    }

    def "does not mark the summary of a container"() {
        expect:
        !render(new PerRootTabRenderer.ForSummary(0, 0), classModel).contains(RETRIED_MARKER)
    }

    private static String render(ReportRenderer<TestTreeModel, SimpleHtmlWriter> renderer, TestTreeModel model) {
        def output = new StringWriter()
        def htmlWriter = new SimpleHtmlWriter(output)
        renderer.render(model, htmlWriter)
        htmlWriter.flush()
        return output.toString()
    }

    private TestDescriptorInternal descriptor(String name, TestDescriptorInternal parent) {
        def uniqueId = nextDescriptorId++
        return Mock(TestDescriptorInternal) {
            getId() >> uniqueId
            getName() >> name
            getDisplayName() >> name
            getClassName() >> (parent == null ? null : "acme.FlakyTests")
            getParent() >> parent
            getSource() >> DefaultNoSource.getInstance()
        }
    }

    private TestResult result(long startTime, long endTime, TestResult.ResultType resultType, boolean retried) {
        def failures = resultType == FAILURE ? [TestFailure.fromTestFrameworkFailure(new RuntimeException("fail me!"))] : []
        return Mock(TestResult) {
            getStartTime() >> startTime
            getEndTime() >> endTime
            getResultType() >> resultType
            getAssumptionFailure() >> null
            getFailures() >> failures
            isRetried() >> retried
        }
    }
}
