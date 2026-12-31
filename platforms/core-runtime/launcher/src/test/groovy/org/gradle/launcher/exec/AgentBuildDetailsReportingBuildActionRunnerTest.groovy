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

import org.gradle.api.internal.StartParameterInternal
import org.gradle.api.internal.project.taskfactory.TestTaskIdentities
import org.gradle.api.internal.tasks.TaskExecutionOutcome
import org.gradle.api.internal.tasks.TaskStateInternal
import org.gradle.api.problems.internal.ProblemCounts
import org.gradle.execution.MultipleBuildFailures
import org.gradle.initialization.BuildEventConsumer
import org.gradle.internal.build.event.types.AgentBuildDetails
import org.gradle.internal.buildevents.TestResultCounts
import org.gradle.internal.buildtree.BuildActionRunner
import org.gradle.internal.buildtree.BuildTreeLifecycleController
import org.gradle.internal.event.ListenerManager
import org.gradle.internal.exceptions.LocationAwareException
import org.gradle.internal.invocation.BuildAction
import org.gradle.internal.problems.failure.DefaultFailureFactory
import org.gradle.tooling.internal.provider.action.ExecuteBuildAction
import spock.lang.Specification

class AgentBuildDetailsReportingBuildActionRunnerTest extends Specification {
    def delegate = Mock(BuildActionRunner)
    def eventConsumer = Mock(BuildEventConsumer)
    def listenerManager = Mock(ListenerManager)
    def testResultCounts = Mock(TestResultCounts)
    def problemCounts = Mock(ProblemCounts)
    def controller = Stub(BuildTreeLifecycleController)
    def runner = new AgentBuildDetailsReportingBuildActionRunner(eventConsumer, listenerManager, [testResultCounts], [problemCounts], delegate)

    def "sends the failures of a failed build in agent mode"() {
        def action = new ExecuteBuildAction(startParameter(true))
        def result = failed(new MultipleBuildFailures([
            new LocationAwareException(new RuntimeException("<error1>"), "<location>", 42),
            new RuntimeException("<error2>")
        ]))
        AgentBuildDetails details = null

        when:
        runner.run(action, controller)

        then:
        1 * delegate.run(action, controller) >> result
        1 * eventConsumer.dispatch(_ as AgentBuildDetails) >> { args -> details = args[0] }
        0 * eventConsumer._
        details.failures*.where == ["<location> line: 42", null]
        details.failures*.what == ["<error1>", "<error2>"]
    }

    def "sends no failures for a successful build in agent mode"() {
        def action = new ExecuteBuildAction(startParameter(true))
        AgentBuildDetails details = null

        when:
        runner.run(action, controller)

        then:
        1 * delegate.run(action, controller) >> BuildActionRunner.Result.of(null)
        1 * eventConsumer.dispatch(_ as AgentBuildDetails) >> { args -> details = args[0] }
        0 * eventConsumer._
        details.failures.empty
    }

    def "sends the counts of the tasks that ran in agent mode"() {
        def action = new ExecuteBuildAction(startParameter(true))
        TaskOutcomeCounter counter = null
        AgentBuildDetails details = null

        when:
        runner.run(action, controller)

        then:
        1 * listenerManager.addListener(_ as TaskOutcomeCounter) >> { args -> counter = args[0] }

        then:
        1 * delegate.run(action, controller) >> {
            finish(counter, TaskExecutionOutcome.EXECUTED)
            finish(counter, TaskExecutionOutcome.EXECUTED)
            finish(counter, TaskExecutionOutcome.UP_TO_DATE)
            BuildActionRunner.Result.of(null)
        }
        1 * eventConsumer.dispatch(_ as AgentBuildDetails) >> { args -> details = args[0] }
        0 * eventConsumer._
        details.tasks.executed == 2
        details.tasks.avoided == 1
        details.tasks.failed == 0
    }

    def "sends the counts of the tests that ran in agent mode"() {
        def action = new ExecuteBuildAction(startParameter(true))
        AgentBuildDetails details = null

        when:
        runner.run(action, controller)

        then:
        1 * testResultCounts.start()

        then:
        1 * delegate.run(action, controller) >> BuildActionRunner.Result.of(null)

        then:
        _ * testResultCounts.passed >> 4
        _ * testResultCounts.failed >> 2
        _ * testResultCounts.skipped >> 1
        1 * eventConsumer.dispatch(_ as AgentBuildDetails) >> { args -> details = args[0] }
        0 * eventConsumer._
        details.tests.passed == 4
        details.tests.failed == 2
        details.tests.skipped == 1
    }

    def "sends zero test counts when nothing counts tests"() {
        def runner = new AgentBuildDetailsReportingBuildActionRunner(eventConsumer, listenerManager, [], [problemCounts], delegate)
        def action = new ExecuteBuildAction(startParameter(true))
        AgentBuildDetails details = null

        when:
        runner.run(action, controller)

        then:
        1 * delegate.run(action, controller) >> BuildActionRunner.Result.of(null)
        1 * eventConsumer.dispatch(_ as AgentBuildDetails) >> { args -> details = args[0] }
        details.tests.passed == 0
        details.tests.failed == 0
        details.tests.skipped == 0
    }

    def "sends the counts of the problems in agent mode"() {
        def action = new ExecuteBuildAction(startParameter(true))
        AgentBuildDetails details = null

        when:
        runner.run(action, controller)

        then:
        1 * problemCounts.start()

        then:
        1 * delegate.run(action, controller) >> BuildActionRunner.Result.of(null)

        then:
        _ * problemCounts.failures >> 3
        _ * problemCounts.warnings >> 5
        1 * eventConsumer.dispatch(_ as AgentBuildDetails) >> { args -> details = args[0] }
        0 * eventConsumer._
        details.problems.failures == 3
        details.problems.warnings == 5
    }

    def "sends zero problem counts when nothing counts problems"() {
        def runner = new AgentBuildDetailsReportingBuildActionRunner(eventConsumer, listenerManager, [testResultCounts], [], delegate)
        def action = new ExecuteBuildAction(startParameter(true))
        AgentBuildDetails details = null

        when:
        runner.run(action, controller)

        then:
        1 * delegate.run(action, controller) >> BuildActionRunner.Result.of(null)
        1 * eventConsumer.dispatch(_ as AgentBuildDetails) >> { args -> details = args[0] }
        details.problems.failures == 0
        details.problems.warnings == 0
    }

    def "sends nothing when not in agent mode"() {
        def action = new ExecuteBuildAction(startParameter(false))

        when:
        runner.run(action, controller)

        then:
        1 * delegate.run(action, controller) >> failed(new RuntimeException("<error>"))
        0 * eventConsumer._
        0 * listenerManager._
        0 * testResultCounts._
        0 * problemCounts._
    }

    def "sends nothing for a Tooling API build in agent mode"() {
        def action = Stub(BuildAction) {
            getStartParameter() >> startParameter(true)
        }

        when:
        runner.run(action, controller)

        then:
        1 * delegate.run(action, controller) >> failed(new RuntimeException("<error>"))
        0 * eventConsumer._
        0 * listenerManager._
        0 * testResultCounts._
        0 * problemCounts._
    }

    def "returns the result of the delegate"() {
        def action = new ExecuteBuildAction(startParameter(agentMode))
        delegate.run(action, controller) >> result

        expect:
        runner.run(action, controller).is(result)

        where:
        agentMode | result
        true      | BuildActionRunner.Result.of("thing")
        true      | failed(new RuntimeException("<error>"))
        false     | failed(new RuntimeException("<error>"))
    }

    private static StartParameterInternal startParameter(boolean agentMode) {
        def startParameter = new StartParameterInternal()
        startParameter.agentMode = agentMode
        return startParameter
    }

    private static void finish(TaskOutcomeCounter counter, TaskExecutionOutcome outcome) {
        def state = new TaskStateInternal()
        state.setOutcome(outcome)
        counter.afterExecute(TestTaskIdentities.createWithSource(null), state)
    }

    private static BuildActionRunner.Result failed(Throwable failure) {
        return BuildActionRunner.Result.failed(failure, DefaultFailureFactory.withDefaultClassifier().create(failure))
    }
}
