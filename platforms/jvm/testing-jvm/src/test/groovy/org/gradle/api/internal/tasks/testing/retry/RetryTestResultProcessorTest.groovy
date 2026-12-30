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

package org.gradle.api.internal.tasks.testing.retry

import org.gradle.api.internal.tasks.testing.DefaultTestClassDescriptor
import org.gradle.api.internal.tasks.testing.DefaultTestDescriptor
import org.gradle.api.internal.tasks.testing.TestCompleteEvent
import org.gradle.api.internal.tasks.testing.TestResultProcessor
import org.gradle.api.internal.tasks.testing.TestStartEvent
import org.gradle.api.tasks.testing.TestResult.ResultType
import spock.lang.Specification

class RetryTestResultProcessorTest extends Specification {

    def delegate = Mock(TestResultProcessor)
    def testClass = new DefaultTestClassDescriptor("classId", "acme.FlakyTests")
    def test = new DefaultTestDescriptor("testId", "acme.FlakyTests", "flaky")

    def "passes on complete events of the first round as they are"() {
        given:
        def processor = new RetryTestResultProcessor(delegate, [:], true, false)
        def testComplete = new TestCompleteEvent(200L, ResultType.SUCCESS)
        def classComplete = new TestCompleteEvent(300L)

        when:
        runClassWithTest(processor, testComplete, classComplete)

        then:
        1 * delegate.completed("testId", testComplete)
        1 * delegate.completed("classId", classComplete)
    }

    def "marks the #resultType completion of an atomic test in a retry round as retried"() {
        given:
        def processor = new RetryTestResultProcessor(delegate, [:], true, true)
        def classComplete = new TestCompleteEvent(300L)

        when:
        runClassWithTest(processor, new TestCompleteEvent(200L, resultType), classComplete)

        then:
        1 * delegate.completed("testId", { TestCompleteEvent event ->
            event.retried && event.resultType == resultType && event.endTime == 200L
        })
        1 * delegate.completed("classId", classComplete)
        !classComplete.retried

        where:
        resultType << ResultType.values()
    }

    def "marks tests in a retry round as retried even if they did not fail before"() {
        given:
        // The test did not fail in the previous round, but runs again, e.g. because its class is retried as a whole
        def processor = new RetryTestResultProcessor(delegate, [:], true, true)

        when:
        runClassWithTest(processor, new TestCompleteEvent(200L), new TestCompleteEvent(300L))

        then:
        1 * delegate.completed("testId", { TestCompleteEvent event -> event.retried })
    }

    private void runClassWithTest(RetryTestResultProcessor processor, TestCompleteEvent testComplete, TestCompleteEvent classComplete) {
        processor.started(testClass, new TestStartEvent(100L))
        processor.started(test, new TestStartEvent(100L, "classId"))
        processor.completed("testId", testComplete)
        processor.completed("classId", classComplete)
    }
}
