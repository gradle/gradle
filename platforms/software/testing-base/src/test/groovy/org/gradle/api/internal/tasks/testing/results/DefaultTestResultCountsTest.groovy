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
import org.gradle.api.internal.tasks.testing.TestCompleteEvent
import org.gradle.api.tasks.testing.TestResult.ResultType
import org.gradle.internal.event.ListenerManager
import spock.lang.Specification

class DefaultTestResultCountsTest extends Specification {
    def listenerManager = Mock(ListenerManager)
    def counts = new DefaultTestResultCounts(listenerManager)

    def "does not listen to test events before it is started"() {
        when:
        def result = [counts.passed, counts.failed, counts.skipped]

        then:
        0 * listenerManager._
        result == [0, 0, 0]
    }

    def "counts the tests that complete after it is started"() {
        TestResultCounter counter = null

        when:
        counts.start()

        then:
        1 * listenerManager.addListener(_ as TestResultCounter) >> { args -> counter = args[0] }
        0 * listenerManager._

        when:
        complete(counter, ResultType.SUCCESS)
        complete(counter, ResultType.SUCCESS)
        complete(counter, ResultType.FAILURE)
        complete(counter, ResultType.SKIPPED)

        then:
        [counts.passed, counts.failed, counts.skipped] == [2, 1, 1]
    }

    private static void complete(TestResultCounter counter, ResultType resultType) {
        counter.completed(new DefaultTestDescriptor("test", "SomeClass", "someTest"), new DefaultTestResult(resultType, 0, 0, 1, 0, 0, [], null), new TestCompleteEvent(0L))
    }
}
