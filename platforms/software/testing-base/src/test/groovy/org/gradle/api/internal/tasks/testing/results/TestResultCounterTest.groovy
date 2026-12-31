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

package org.gradle.api.internal.tasks.testing.results

import org.gradle.api.internal.tasks.testing.DefaultTestDescriptor
import org.gradle.api.internal.tasks.testing.DefaultTestOutputEvent
import org.gradle.api.internal.tasks.testing.DefaultTestSuiteDescriptor
import org.gradle.api.internal.tasks.testing.TestCompleteEvent
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal
import org.gradle.api.internal.tasks.testing.TestStartEvent
import org.gradle.api.tasks.testing.TestMetadataEvent
import org.gradle.api.tasks.testing.TestOutputEvent
import org.gradle.api.tasks.testing.TestResult.ResultType
import spock.lang.Specification

class TestResultCounterTest extends Specification {
    def counter = new TestResultCounter()

    def "counts a test with result #resultType"() {
        when:
        complete(test(), resultType)

        then:
        counts() == expected

        where:
        resultType           | expected
        ResultType.SUCCESS   | [1, 0, 0]
        ResultType.FAILURE   | [0, 1, 0]
        ResultType.SKIPPED   | [0, 0, 1]
    }

    def "does not count a group of tests with result #resultType"() {
        when:
        complete(new DefaultTestSuiteDescriptor("suite", "SomeClass"), resultType)

        then:
        counts() == [0, 0, 0]

        where:
        resultType << ResultType.values()
    }

    def "does not count started, output and metadata events"() {
        def test = test()

        when:
        counter.started(test, new TestStartEvent(0L))
        counter.output(test, new DefaultTestOutputEvent(0L, TestOutputEvent.Destination.StdOut, "<output>"))
        counter.metadata(test, Stub(TestMetadataEvent))

        then:
        counts() == [0, 0, 0]
    }

    def "counts nothing when there are no tests"() {
        expect:
        counts() == [0, 0, 0]
    }

    def "adds up the results of several tests"() {
        when:
        complete(test(), ResultType.SUCCESS)
        complete(test(), ResultType.SUCCESS)
        complete(test(), ResultType.SUCCESS)
        complete(test(), ResultType.FAILURE)
        complete(test(), ResultType.FAILURE)
        complete(test(), ResultType.SKIPPED)
        complete(new DefaultTestSuiteDescriptor("suite", "SomeClass"), ResultType.FAILURE)

        then:
        counts() == [3, 2, 1]
    }

    private List<Long> counts() {
        return [counter.passed, counter.failed, counter.skipped]
    }

    private void complete(TestDescriptorInternal descriptor, ResultType resultType) {
        counter.completed(descriptor, new DefaultTestResult(resultType, 0, 0, 1, 0, 0, [], null), new TestCompleteEvent(0L))
    }

    private static TestDescriptorInternal test() {
        return new DefaultTestDescriptor("test", "SomeClass", "someTest")
    }
}
