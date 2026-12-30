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

package org.gradle.api.internal.tasks.testing

import org.gradle.api.internal.tasks.testing.results.TestListenerInternal
import org.gradle.api.tasks.testing.TestFailure
import org.gradle.api.tasks.testing.TestResult
import spock.lang.Specification

import java.time.Instant

class DefaultTestEventReporterTest extends Specification {

    def listener = Mock(TestListenerInternal)
    def descriptor = new DefaultTestDescriptor("testId", "acme.FlakyTests", "flaky")
    def reporter = new DefaultTestEventReporter(listener, descriptor, new TestResultState(null))

    def "reports #resultType result of retried test as retried"() {
        given:
        reporter.started(Instant.ofEpochMilli(100))
        reporter.markRetried()

        when:
        complete(reporter, resultType)

        then:
        1 * listener.completed(descriptor, { TestResult result -> result.retried && result.resultType == resultType }, { TestCompleteEvent event -> event.retried && event.resultType == resultType })

        where:
        resultType << TestResult.ResultType.values()
    }

    def "does not report #resultType result of unmarked test as retried"() {
        given:
        reporter.started(Instant.ofEpochMilli(100))

        when:
        complete(reporter, resultType)

        then:
        1 * listener.completed(descriptor, { TestResult result -> !result.retried }, { TestCompleteEvent event -> !event.retried })

        where:
        resultType << TestResult.ResultType.values()
    }

    private static void complete(DefaultTestEventReporter reporter, TestResult.ResultType resultType) {
        def endTime = Instant.ofEpochMilli(200)
        switch (resultType) {
            case TestResult.ResultType.SUCCESS:
                reporter.succeeded(endTime)
                break
            case TestResult.ResultType.FAILURE:
                reporter.failed(endTime, [TestFailure.fromTestFrameworkFailure(new RuntimeException("fail me!"))])
                break
            case TestResult.ResultType.SKIPPED:
                reporter.skipped(endTime)
                break
        }
    }
}
