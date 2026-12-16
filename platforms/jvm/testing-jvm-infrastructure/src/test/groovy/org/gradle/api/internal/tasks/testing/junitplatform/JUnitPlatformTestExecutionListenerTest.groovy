/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.junitplatform

import org.gradle.api.internal.tasks.testing.DefaultTestKeyValueDataEvent
import org.gradle.api.internal.tasks.testing.TestResultProcessor
import org.gradle.api.tasks.testing.TestFileAttachmentDataEvent
import org.gradle.api.tasks.testing.TestResult
import org.gradle.internal.id.IdGenerator
import org.gradle.internal.time.Clock
import org.gradle.internal.time.FixedClock
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.UniqueId
import org.junit.platform.engine.reporting.FileEntry
import org.junit.platform.engine.reporting.ReportEntry
import org.junit.platform.launcher.TestIdentifier
import org.junit.platform.launcher.TestPlan
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * Unit tests for {@link JUnitPlatformTestExecutionListener}.
 */
class JUnitPlatformTestExecutionListenerTest extends Specification {
    def "published events use timestamp from junit ReportEntry, not from clock in execution listener"() {
        given:
        long startTime = 100L // Arbitrary time long, long ago
        Clock testClock = FixedClock.createAt(startTime)
        String id = "[test:1]"
        IdGenerator<String> idGenerator = { id } as IdGenerator
        TestDescriptor mockParentTestDescriptor = Mock(TestDescriptor) {
            getUniqueId() >> UniqueId.parse("[test:0]")
            getSource() >> Optional.empty()
            getParent() >> Optional.empty()
            getType() >> TestDescriptor.Type.TEST
            getTags() >> []
        }
        TestDescriptor mockTestDescriptor = Mock(TestDescriptor) {
            getUniqueId() >> UniqueId.parse(idGenerator.generateId())
            getSource() >> Optional.empty()
            getParent() >> Optional.of(mockParentTestDescriptor)
            getType() >> TestDescriptor.Type.TEST
            getTags() >> []
        }
        TestIdentifier testIdentifier = TestIdentifier.from(mockTestDescriptor)
        TestPlan mockTestPlan = Mock()
        TestResultProcessor mockResultProcessor = Mock()
        File workingDir = new File("working-dir")

        when:
        def recentTime = Instant.now().minusSeconds(600)
        ReportEntry entry = ReportEntry.from("key", "value")
        FileEntry fileEntry = FileEntry.from(workingDir.toPath(), "application/directory")
        FileEntry nonExistent = FileEntry.from(Path.of("does-not-exist"), "text/plain")

        then:
        testClock.currentTime == startTime

        when:
        JUnitPlatformTestExecutionListener listener = new JUnitPlatformTestExecutionListener(mockResultProcessor, testClock, idGenerator, [workingDir.toPath()])
        listener.testPlanExecutionStarted(mockTestPlan)
        listener.executionStarted(testIdentifier)
        listener.reportingEntryPublished(testIdentifier, entry)
        listener.fileEntryPublished(testIdentifier, fileEntry)
        listener.fileEntryPublished(testIdentifier, nonExistent)

        then:
        1 * mockResultProcessor.published(id) { e ->
            assert e instanceof DefaultTestKeyValueDataEvent
            assert e.values.size() == 1
            assert e.values["key"] == "value"
            assert recentTime.isBefore(e.logTime)
        }
        and:
        1 * mockResultProcessor.published(id) { e ->
            assert e instanceof TestFileAttachmentDataEvent
            assert e.path.isAbsolute()
            assert Files.isSameFile(e.path, workingDir.toPath().toAbsolutePath())
            assert e.mediaType == "application/directory"
            assert recentTime.isBefore(e.logTime)
        }
        and:
        1 * mockResultProcessor.published(id) { e ->
            assert e instanceof TestFileAttachmentDataEvent
            assert e.path.isAbsolute()
            assert !Files.exists(e.path)
            assert Files.isSameFile(e.path, nonExistent.path.toAbsolutePath())
            assert e.mediaType == "text/plain"
            assert recentTime.isBefore(e.logTime)
        }
    }

    def "entry published before a test starts goes to its closest running ancestor"() {
        given:
        def identifiers = engineContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.executionStarted(identifiers.container)
        listener.reportingEntryPublished(identifiers.test, ReportEntry.from("key", "value"))

        then:
        1 * resultProcessor.started({ it.id == "1" }, _)
        1 * resultProcessor.published("1", { it instanceof DefaultTestKeyValueDataEvent && it.values == [key: "value"] })
        0 * resultProcessor._
    }

    def "entry published after a test #outcome goes to its closest running ancestor"() {
        given:
        def identifiers = engineContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.executionStarted(identifiers.container)
        listener.executionStarted(identifiers.test)
        listener.executionFinished(identifiers.test, result)
        listener.reportingEntryPublished(identifiers.test, ReportEntry.from("key", "value"))

        then:
        2 * resultProcessor.started(_, _)
        1 * resultProcessor.completed("2", _)
        1 * resultProcessor.published("1", { it instanceof DefaultTestKeyValueDataEvent && it.values == [key: "value"] })
        0 * resultProcessor._

        where:
        outcome         | result
        "succeeded"     | TestExecutionResult.successful()
        "was aborted"   | TestExecutionResult.aborted(null)
    }

    def "entry published while a test's start is still being reported goes to its closest running ancestor"() {
        given:
        def identifiers = engineContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.executionStarted(identifiers.container)
        listener.executionStarted(identifiers.test)

        then:
        1 * resultProcessor.started({ it.id == "1" }, _)
        1 * resultProcessor.started({ it.id == "2" }, _) >> {
            // Stands in for an engine thread publishing between the test's descriptor being created and its start
            // being reported
            listener.reportingEntryPublished(identifiers.test, ReportEntry.from("key", "value"))
        }
        1 * resultProcessor.published("1", _)
        0 * resultProcessor._
    }

    def "entry published after a test and its ancestors finished is dropped"() {
        given:
        def identifiers = engineContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.executionStarted(identifiers.container)
        listener.executionStarted(identifiers.test)
        listener.executionFinished(identifiers.test, TestExecutionResult.successful())
        listener.executionFinished(identifiers.container, TestExecutionResult.successful())
        listener.reportingEntryPublished(identifiers.test, ReportEntry.from("key", "value"))

        then:
        2 * resultProcessor.started(_, _)
        2 * resultProcessor.completed(_, _)
        0 * resultProcessor._
    }

    def "entry published before a test or any of its ancestors started is dropped"() {
        given:
        def identifiers = engineContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.reportingEntryPublished(identifiers.test, ReportEntry.from("key", "value"))

        then:
        0 * resultProcessor._
    }

    def "entry published after the test plan has finished is dropped"() {
        given:
        def identifiers = engineContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.testPlanExecutionFinished(Mock(TestPlan))
        listener.reportingEntryPublished(identifiers.test, ReportEntry.from("key", "value"))

        then:
        0 * resultProcessor._
    }

    def "entry is dropped when the test plan finishes during its ancestor lookup"() {
        given:
        def identifiers = engineContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        JUnitPlatformTestExecutionListener listener = null
        def listenerRef = { listener }
        // Stands in for the launcher thread finishing the plan while an engine thread walks the ancestors
        listener = newListener(resultProcessor, identifiers) {
            listenerRef().testPlanExecutionFinished(Mock(TestPlan))
        }

        when:
        listener.reportingEntryPublished(identifiers.test, ReportEntry.from("key", "value"))

        then:
        noExceptionThrown()
        0 * resultProcessor._
    }

    def "reports a test inside a container and test node without children that #outcome"() {
        given:
        def identifiers = engineAndContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.executionStarted(identifiers.node)
        listener.executionFinished(identifiers.node, result)

        then:
        1 * resultProcessor.started({ it.id == "1" && it.composite }, _)
        1 * resultProcessor.started({ it.id == "2" && !it.composite && it.name == "[engine:e]/[node:n]" }, { it.parentId == "1" })
        failures * resultProcessor.failure("2", _)
        1 * resultProcessor.completed("2", { it.resultType == resultType })
        1 * resultProcessor.completed("1", _)
        0 * resultProcessor._

        where:
        outcome         | result                                                  | failures | resultType
        "succeeded"     | TestExecutionResult.successful()                        | 0        | null
        "failed"        | TestExecutionResult.failed(new RuntimeException("boom")) | 1        | null
        "was aborted"   | TestExecutionResult.aborted(new RuntimeException("skip")) | 1       | TestResult.ResultType.SKIPPED
    }

    def "reports a skipped test inside a skipped container and test node without children"() {
        given:
        def identifiers = engineAndContainerAndTest()
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.executionSkipped(identifiers.node, "disabled")

        then:
        1 * resultProcessor.started({ it.id == "1" && it.composite }, _)
        1 * resultProcessor.started({ it.id == "2" && !it.composite }, { it.parentId == "1" })
        1 * resultProcessor.completed("2", { it.resultType == TestResult.ResultType.SKIPPED })
        1 * resultProcessor.completed("1", _)
        0 * resultProcessor._
    }

    def "does not report an extra test for a container and test node with children"() {
        given:
        def identifiers = engineAndContainerAndTest(true)
        def resultProcessor = Mock(TestResultProcessor)
        def listener = newListener(resultProcessor, identifiers)

        when:
        listener.executionStarted(identifiers.engine)
        listener.executionStarted(identifiers.node)
        listener.executionStarted(identifiers.child)
        listener.executionFinished(identifiers.child, TestExecutionResult.successful())
        listener.executionFinished(identifiers.node, TestExecutionResult.successful())

        then:
        1 * resultProcessor.started({ it.id == "1" && it.composite }, _)
        1 * resultProcessor.started({ it.id == "2" && !it.composite }, { it.parentId == "1" })
        1 * resultProcessor.completed("2", _)
        1 * resultProcessor.completed("1", _)
        0 * resultProcessor._
    }

    private JUnitPlatformTestExecutionListener newListener(
        TestResultProcessor resultProcessor,
        Map<String, TestIdentifier> identifiers,
        Closure<?> onLookup = {}
    ) {
        int nextId = 1
        IdGenerator<String> idGenerator = { String.valueOf(nextId++) } as IdGenerator
        def byUniqueId = identifiers.values().collectEntries { [it.uniqueId, it] }
        TestPlan testPlan = Mock(TestPlan) {
            getTestIdentifier(_) >> { args ->
                onLookup()
                byUniqueId[args[0].toString()]
            }
            getChildren(_ as TestIdentifier) >> []
            getDescendants(_ as TestIdentifier) >> { TestIdentifier node ->
                identifiers.values().findAll { it.uniqueId.startsWith(node.uniqueId + "/") } as Set
            }
            getParent(_) >> { TestIdentifier child ->
                onLookup()
                child.parentId.map { byUniqueId[it] }
            }
        }
        def listener = new JUnitPlatformTestExecutionListener(resultProcessor, FixedClock.createAt(100L), idGenerator, [])
        listener.testPlanExecutionStarted(testPlan)
        return listener
    }

    private Map<String, TestIdentifier> engineContainerAndTest() {
        def engine = descriptor("[engine:e]", null, TestDescriptor.Type.CONTAINER)
        def container = descriptor("[engine:e]/[container:c]", engine, TestDescriptor.Type.CONTAINER)
        def test = descriptor("[engine:e]/[container:c]/[test:t]", container, TestDescriptor.Type.TEST)
        return [engine: TestIdentifier.from(engine), container: TestIdentifier.from(container), test: TestIdentifier.from(test)]
    }

    private Map<String, TestIdentifier> engineAndContainerAndTest(boolean withChild = false) {
        def engine = descriptor("[engine:e]", null, TestDescriptor.Type.CONTAINER)
        def node = descriptor("[engine:e]/[node:n]", engine, TestDescriptor.Type.CONTAINER_AND_TEST)
        def identifiers = [engine: TestIdentifier.from(engine), node: TestIdentifier.from(node)]
        if (withChild) {
            identifiers.child = TestIdentifier.from(descriptor("[engine:e]/[node:n]/[test:t]", node, TestDescriptor.Type.TEST))
        }
        return identifiers
    }

    private TestDescriptor descriptor(String uniqueId, TestDescriptor parent, TestDescriptor.Type type) {
        return Mock(TestDescriptor) {
            getUniqueId() >> UniqueId.parse(uniqueId)
            getDisplayName() >> uniqueId
            getLegacyReportingName() >> uniqueId
            getSource() >> Optional.empty()
            getParent() >> Optional.ofNullable(parent)
            getType() >> type
            getTags() >> []
        }
    }
}
