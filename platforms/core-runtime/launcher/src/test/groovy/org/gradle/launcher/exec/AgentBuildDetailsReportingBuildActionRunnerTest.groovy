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
import org.gradle.execution.MultipleBuildFailures
import org.gradle.initialization.BuildEventConsumer
import org.gradle.internal.build.event.types.AgentBuildDetails
import org.gradle.internal.buildtree.BuildActionRunner
import org.gradle.internal.buildtree.BuildTreeLifecycleController
import org.gradle.internal.exceptions.LocationAwareException
import org.gradle.internal.invocation.BuildAction
import org.gradle.internal.problems.failure.DefaultFailureFactory
import org.gradle.tooling.internal.provider.action.ExecuteBuildAction
import spock.lang.Specification

class AgentBuildDetailsReportingBuildActionRunnerTest extends Specification {
    def delegate = Mock(BuildActionRunner)
    def eventConsumer = Mock(BuildEventConsumer)
    def controller = Stub(BuildTreeLifecycleController)
    def runner = new AgentBuildDetailsReportingBuildActionRunner(eventConsumer, delegate)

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

    def "sends nothing when not in agent mode"() {
        def action = new ExecuteBuildAction(startParameter(false))

        when:
        runner.run(action, controller)

        then:
        1 * delegate.run(action, controller) >> failed(new RuntimeException("<error>"))
        0 * eventConsumer._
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

    private static BuildActionRunner.Result failed(Throwable failure) {
        return BuildActionRunner.Result.failed(failure, DefaultFailureFactory.withDefaultClassifier().create(failure))
    }
}
