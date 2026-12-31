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

package org.gradle.launcher.exec

import org.gradle.api.internal.project.taskfactory.TestTaskIdentities
import org.gradle.api.internal.tasks.TaskExecutionOutcome
import org.gradle.api.internal.tasks.TaskStateInternal
import spock.lang.Specification

class TaskOutcomeCounterTest extends Specification {
    def counter = new TaskOutcomeCounter()

    def "counts a task with outcome #outcome as #description"() {
        when:
        finish(state(outcome))

        then:
        counts() == expected

        where:
        outcome                         | description | expected
        TaskExecutionOutcome.EXECUTED   | "executed"  | [executed: 1, avoided: 0, failed: 0]
        TaskExecutionOutcome.UP_TO_DATE | "avoided"   | [executed: 0, avoided: 1, failed: 0]
        TaskExecutionOutcome.FROM_CACHE | "avoided"   | [executed: 0, avoided: 1, failed: 0]
        TaskExecutionOutcome.NO_SOURCE  | "avoided"   | [executed: 0, avoided: 1, failed: 0]
        TaskExecutionOutcome.SKIPPED    | "avoided"   | [executed: 0, avoided: 1, failed: 0]
    }

    def "counts a failed task as executed and failed"() {
        def state = new TaskStateInternal()
        state.setOutcome(new RuntimeException("<failure>"))

        when:
        finish(state)

        then:
        counts() == [executed: 1, avoided: 0, failed: 1]
    }

    def "does not count a task without actions with outcome #outcome"() {
        def state = state(outcome)
        state.actionable = false

        when:
        finish(state)

        then:
        counts() == [executed: 0, avoided: 0, failed: 0]

        where:
        outcome << TaskExecutionOutcome.values()
    }

    def "does not count a task without an outcome"() {
        when:
        finish(new TaskStateInternal())

        then:
        counts() == [executed: 0, avoided: 0, failed: 0]
    }

    def "counts nothing when no task finishes"() {
        expect:
        counts() == [executed: 0, avoided: 0, failed: 0]
    }

    def "adds up the counts of several tasks"() {
        def failed = new TaskStateInternal()
        failed.setOutcome(new RuntimeException("<failure>"))
        def withoutActions = state(TaskExecutionOutcome.EXECUTED)
        withoutActions.actionable = false

        when:
        finish(state(TaskExecutionOutcome.EXECUTED))
        finish(state(TaskExecutionOutcome.EXECUTED))
        finish(failed)
        finish(state(TaskExecutionOutcome.UP_TO_DATE))
        finish(state(TaskExecutionOutcome.FROM_CACHE))
        finish(state(TaskExecutionOutcome.NO_SOURCE))
        finish(state(TaskExecutionOutcome.SKIPPED))
        finish(withoutActions)

        then:
        counts() == [executed: 3, avoided: 4, failed: 1]
    }

    private static TaskStateInternal state(TaskExecutionOutcome outcome) {
        def state = new TaskStateInternal()
        state.setOutcome(outcome)
        return state
    }

    private void finish(TaskStateInternal state) {
        def identity = TestTaskIdentities.createWithSource(null)
        counter.beforeExecute(identity)
        counter.afterExecute(identity, state)
    }

    private Map<String, Integer> counts() {
        return [executed: counter.executed, avoided: counter.avoided, failed: counter.failed]
    }
}
