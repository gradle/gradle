/*
 * Copyright 2014 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.worker

import org.gradle.api.GradleException
import org.gradle.api.internal.tasks.testing.ClassTestDefinition
import org.gradle.api.internal.tasks.testing.DefaultTestClassDescriptor
import org.gradle.api.internal.tasks.testing.DefaultTestDescriptor
import org.gradle.api.internal.tasks.testing.DefaultTestMethodDescriptor
import org.gradle.api.internal.tasks.testing.DefaultTestOutputEvent
import org.gradle.api.internal.tasks.testing.DefaultTestSuiteDescriptor
import org.gradle.api.internal.tasks.testing.TestCompleteEvent
import org.gradle.api.internal.tasks.testing.TestFrameworkFailureDetails
import org.gradle.api.internal.tasks.testing.TestStartEvent
import org.gradle.api.internal.tasks.testing.source.DefaultClasspathResourceSource
import org.gradle.api.internal.tasks.testing.source.DefaultDirectorySource
import org.gradle.api.internal.tasks.testing.source.DefaultFilePosition
import org.gradle.api.internal.tasks.testing.source.DefaultFileSource
import org.gradle.api.tasks.testing.TestFailure
import org.gradle.api.tasks.testing.TestOutputEvent
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.source.ClasspathResourceSource
import org.gradle.api.tasks.testing.source.DirectorySource
import org.gradle.api.tasks.testing.source.FileSource
import org.gradle.internal.id.CompositeIdGenerator
import org.gradle.internal.serialize.SerializerSpec

class TestEventSerializerTest extends SerializerSpec {
    def serializer = TestEventSerializer.create()

    def "serializes DefaultTestClassRunInfo"() {
        def info = new ClassTestDefinition("some-test")

        when:
        def result = serialize(info)

        then:
        result instanceof ClassTestDefinition
        result.testClassName == "some-test"
    }

    def "serializes CompositeId"() {
        def id = new CompositeIdGenerator.CompositeId(1L, 2L)

        when:
        def result = serialize(id)

        then:
        result instanceof CompositeIdGenerator.CompositeId
        result == id
    }

    def "serializes DefaultTestSuiteDescriptor"() {
        def id = new CompositeIdGenerator.CompositeId(1L, 2L)
        def descriptor = new DefaultTestSuiteDescriptor(id, "some-test")

        when:
        def result = serialize(descriptor)

        then:
        result instanceof DefaultTestSuiteDescriptor
        result.id == id
        result.name == "some-test"
    }

    def "serializes WorkerTestSuiteDescriptor"() {
        def id = new CompositeIdGenerator.CompositeId(1L, 2L)
        def descriptor = new WorkerTestDefinitionProcessor.WorkerTestSuiteDescriptor(id, "some-test")

        when:
        def result = serialize(descriptor)

        then:
        result instanceof WorkerTestDefinitionProcessor.WorkerTestSuiteDescriptor
        result.id == id
        result.name == "some-test"
    }

    def "serializes DefaultTestClassDescriptor"() {
        def id = new CompositeIdGenerator.CompositeId(1L, 2L)
        def descriptor = new DefaultTestClassDescriptor(id, "some-test")

        when:
        def result = serialize(descriptor)

        then:
        result instanceof DefaultTestClassDescriptor
        result.id == id
        result.name == "some-test"
    }

    def "serializes DefaultTestDescriptor"() {
        def id = new CompositeIdGenerator.CompositeId(1L, 2L)
        def descriptor = new DefaultTestDescriptor(id, "some-class", "some-test")

        when:
        def result = serialize(descriptor)

        then:
        result instanceof DefaultTestDescriptor
        result.id == id
        result.className == "some-class"
        result.name == "some-test"
    }

    def "serializes DefaultTestDescriptor with file source with #description"() {
        def file = new File("some-dir/some-file").absoluteFile
        def descriptor = new DefaultTestDescriptor(new CompositeIdGenerator.CompositeId(1L, 2L), "some-class", "some-test", new DefaultFileSource(file, position))

        when:
        def result = serialize(descriptor)

        then:
        def source = result.source as FileSource
        source.file == file
        source.position?.line == line
        source.position?.column == column

        where:
        description       | position                         | line | column
        "line and column" | new DefaultFilePosition(7, 2)    | 7    | 2
        "line only"       | new DefaultFilePosition(7, null) | 7    | null
        "no position"     | null                             | null | null
    }

    def "serializes DefaultTestDescriptor with directory source"() {
        def dir = new File("some-dir").absoluteFile
        def descriptor = new DefaultTestDescriptor(new CompositeIdGenerator.CompositeId(1L, 2L), "some-class", "some-test", new DefaultDirectorySource(dir))

        when:
        def result = serialize(descriptor)

        then:
        def source = result.source as DirectorySource
        source.file == dir
    }

    def "serializes DefaultTestDescriptor with classpath resource source"() {
        def resourceSource = new DefaultClasspathResourceSource("some/resource.feature", new DefaultFilePosition(3, null))
        def descriptor = new DefaultTestDescriptor(new CompositeIdGenerator.CompositeId(1L, 2L), "some-class", "some-test", resourceSource)

        when:
        def result = serialize(descriptor)

        then:
        def source = result.source as ClasspathResourceSource
        source.classpathResourceName == "some/resource.feature"
        source.position.line == 3
        source.position.column == null
    }

    def "serializes DefaultTestMethodDescriptor"() {
        def id = new CompositeIdGenerator.CompositeId(1L, 2L)
        def descriptor = new DefaultTestMethodDescriptor(id, "some-class", "some-test")

        when:
        def result = serialize(descriptor)

        then:
        result instanceof DefaultTestMethodDescriptor
        result.id == id
        result.className == "some-class"
        result.name == "some-test"
    }

    def "serializes TestStartEvent"() {
        def id = new CompositeIdGenerator.CompositeId(1L, 2L)
        def event1 = new TestStartEvent(123L, id)
        def event2 = new TestStartEvent(456L)

        when:
        def result1 = serialize(event1)
        def result2 = serialize(event2)

        then:
        result1 instanceof TestStartEvent
        result1.parentId == id
        result1.startTime == 123L
        result2 instanceof TestStartEvent
        result2.parentId == null
        result2.startTime == 456L
    }

    def "serializes TestCompleteEvent"() {
        def event1 = new TestCompleteEvent(123L, TestResult.ResultType.SUCCESS)
        def event2 = new TestCompleteEvent(123L, null)

        when:
        def result1 = serialize(event1)
        def result2 = serialize(event2)

        then:
        result1 instanceof TestCompleteEvent
        result1.endTime == 123L
        result1.resultType == TestResult.ResultType.SUCCESS
        result2 instanceof TestCompleteEvent
        result2.endTime == 123L
        result2.resultType == null
    }

    def "serializes DefaultTestOutputEvent"() {
        def event = new DefaultTestOutputEvent(TestOutputEvent.Destination.StdErr, "hi")

        when:
        def result = serialize(event)

        then:
        result instanceof DefaultTestOutputEvent
        result.destination == TestOutputEvent.Destination.StdErr
        result.message == "hi"
    }

    def "serializes Throwable"() {
        def failure = new GradleException("broken", new RuntimeException("cause"))

        when:
        def result = serialize(failure, Throwable)

        then:
        result.class == GradleException
        result.message == "broken"
        result.cause.class == RuntimeException
        result.cause.message == "cause"
    }

    def "serializes TestFailure"() {
        TestFailure failure = TestFailure.fromTestAssertionFailure(new RuntimeException("cause"), 'expectedValue', 'actualValue')

        when:
        TestFailure result = serialize(failure, TestFailure)

        then:
        result.rawFailure.message == 'cause'
        result.details.assertionFailure == true
        result.details.message == 'cause'
        result.details.expected == 'expectedValue'
        result.details.actual == 'actualValue'
        result.details.stacktrace.contains('java.lang.RuntimeException: cause')
    }

    def "serializes framework-failure TestFailure preserving subtype"() {
        TestFailure failure = TestFailure.fromTestFrameworkFailure(new RuntimeException("boom"))

        when:
        TestFailure result = serialize(failure, TestFailure)

        then:
        result.details instanceof TestFrameworkFailureDetails
        result.details.frameworkFailure == true
        !result.details.assertionFailure
        !result.details.assumptionFailure
        !result.details.fileComparisonFailure
        result.details.message == 'boom'
        result.details.stacktrace.contains('java.lang.RuntimeException: boom')
    }

    <T> T serialize(T source, Class<T> type = source.getClass()) {
        return super.serialize(source, serializer.build(type))
    }
}
