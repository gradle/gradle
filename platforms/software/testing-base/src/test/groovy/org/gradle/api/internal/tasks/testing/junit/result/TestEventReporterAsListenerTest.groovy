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

package org.gradle.api.internal.tasks.testing.junit.result

import org.gradle.api.internal.tasks.testing.GroupTestEventReporterInternal
import org.gradle.api.internal.tasks.testing.SimpleTestResult
import org.gradle.api.internal.tasks.testing.TestCompleteEvent
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal
import org.gradle.api.internal.tasks.testing.TestEventReporterInternal
import org.gradle.api.internal.tasks.testing.TestStartEvent
import org.gradle.api.tasks.testing.TestEventReporter
import org.gradle.api.tasks.testing.TestResult
import spock.lang.Issue
import spock.lang.Specification

import java.util.function.Function

class TestEventReporterAsListenerTest extends Specification {

    def "marks the reporter of a retried test as retried before it completes"() {
        given:
        def rootGroupReporter = Mock(GroupTestEventReporterInternal)
        def testReporter = Mock(TestEventReporterInternal)
        def listener = new TestEventReporterAsListener({ desc -> rootGroupReporter })
        def root = Mock(TestDescriptorInternal) {
            getId() >> "root"
            getParent() >> null
            isComposite() >> true
        }
        def test = Mock(TestDescriptorInternal) {
            getId() >> "test"
            getParent() >> root
            isComposite() >> false
        }
        rootGroupReporter.reportTestDirectly(test) >> testReporter
        listener.started(root, new TestStartEvent(0L))
        listener.started(test, new TestStartEvent(0L))

        when:
        listener.completed(test, new SimpleTestResult(resultType: TestResult.ResultType.SUCCESS, retried: retried), new TestCompleteEvent(100L))

        then:
        (retried ? 1 : 0) * testReporter.markRetried()

        then:
        1 * testReporter.succeeded(_)
        1 * testReporter.close()

        where:
        retried << [true, false]
    }

    /*
     * Negative regression test: pins the consumer-side invariant that any descriptor which will acquire children
     * is registered as composite from the start, so the parent-slot reporter is always
     * a GroupTestEventReporterInternal. If that producer-side invariant is ever broken
     * (a future change emits a non-composite parent slot) the cast will throw
     * IllegalStateException — and this test goes red as the canary.
     */
    @Issue("https://github.com/gradle/gradle/issues/38193")
    def "throws IllegalStateException when fed a non-composite parent"() {
        given:
        def rootGroupReporter = Mock(GroupTestEventReporterInternal)
        def specClassReporter = Mock(TestEventReporter)
        Function<TestDescriptorInternal, GroupTestEventReporterInternal> rootCreator = { desc -> rootGroupReporter }
        def listener = new TestEventReporterAsListener(rootCreator)

        def root = Mock(TestDescriptorInternal) {
            getId() >> "root"
            getParent() >> null
            isComposite() >> true
        }
        def specClass = Mock(TestDescriptorInternal) {
            getId() >> "specClass"
            getParent() >> root
            isComposite() >> false
        }
        def classMethod = Mock(TestDescriptorInternal) {
            getId() >> "classMethod"
            getParent() >> specClass
            isComposite() >> false
        }

        and: "the spec-class descriptor is reported as a non-composite leaf under the root group"
        rootGroupReporter.reportTestDirectly(specClass) >> specClassReporter

        and: "the root and the spec-class start normally"
        listener.started(root, new TestStartEvent(0L))
        listener.started(specClass, new TestStartEvent(0L))

        when: "a synthetic child descriptor is started under the (now-leaf) spec-class"
        listener.started(classMethod, new TestStartEvent(0L))

        then: "the guarded cast throws IllegalStateException with a ClassCastException cause naming GroupTestEventReporterInternal"
        def e = thrown(IllegalStateException)
        e.message == "An internal test structure error occurred. Please file a new issue on https://github.com/gradle/gradle/issues, and if possible include the test class causing this failure."
        def cause = e.cause
        cause instanceof ClassCastException
        cause.message.contains("GroupTestEventReporterInternal")
    }
}
