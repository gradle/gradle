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

package org.gradle.performance.results.report

import org.gradle.performance.ResultSpecification
import org.gradle.performance.results.NoResultsStore
import org.gradle.performance.results.PerformanceFlakinessDataProvider
import org.gradle.performance.results.PerformanceReportScenario
import org.gradle.performance.results.PerformanceReportScenarioHistoryExecution
import org.gradle.performance.results.PerformanceTestExecutionResult
import org.gradle.performance.results.UnmeasuredExecution

import java.util.regex.Matcher

class IndexPageGeneratorTest extends ResultSpecification {

    private static final String BUILD_ID = 'build-1'
    private static final String COMMIT = 'commit-under-test'

    def 'a scenario that passed on retry is counted as successful and tagged as such'() {
        when:
        def html = render(scenario('retried', ['FAILURE', 'SUCCESS'], [regressedExecution(), improvedExecution()]))

        then:
        html.contains('Scenarios (1 successful)')
        !html.contains('Failed scenarios')
        cardOf(html, 'retried') == ['alert-warning', 'PASSED-ON-RETRY']
    }

    def 'a scenario that regressed on every attempt is counted as failed and shown under failed scenarios'() {
        when:
        def html = render(
            scenario('regressed', ['FAILURE', 'FAILURE'], [regressedExecution(), regressedExecution()]),
            scenario('passed', ['SUCCESS'], [improvedExecution()])
        )

        then:
        html.contains('Scenarios (1 successful, 1 failed)')
        html.contains('Failed scenarios')
        cardOf(html, 'regressed') == ['alert-danger', 'REGRESSED']
    }

    def 'a failure restored from the build cache is not counted as failed'() {
        when:
        def html = render(scenario('cached', ['FAILURE'], []))

        then:
        html.contains('Scenarios (1 successful)')
        cardOf(html, 'cached') == ['alert-success', 'FROM-CACHE']
    }

    def 'a scenario that errored in this pipeline is counted as failed'() {
        when:
        def html = render(new PerformanceReportScenario(
            [result('errored', 'FAILURE')], [], [new UnmeasuredExecution(BUILD_ID, COMMIT)], false, [BUILD_ID] as Set, COMMIT))

        then:
        html.contains('Scenarios (0 successful, 1 failed)')
        cardOf(html, 'errored') == ['alert-danger', 'FAILED']
    }

    private static String render(PerformanceReportScenario... scenarios) {
        def provider = new PerformanceExecutionDataProvider(NoResultsStore.instance, [], [BUILD_ID] as Set) {
            @Override
            TreeSet<PerformanceReportScenario> getReportScenarios() {
                def result = new TreeSet<PerformanceReportScenario>(DefaultPerformanceExecutionDataProvider.SCENARIO_COMPARATOR)
                result.addAll(scenarios)
                return result
            }

            @Override
            protected TreeSet<PerformanceReportScenario> queryExecutionData(List<PerformanceTestExecutionResult> scenarioExecutions) {
                throw new UnsupportedOperationException()
            }
        }
        def writer = new StringWriter()
        new IndexPageGenerator(PerformanceFlakinessDataProvider.EmptyPerformanceFlakinessDataProvider.INSTANCE, provider).render(NoResultsStore.instance, writer)
        return writer.toString()
    }

    private static List<String> cardOf(String html, String scenarioName) {
        Matcher matcher = html =~ /(?s)<div class="card m-0 p-0 alert ([\w-]+)" tag="([^"]*)" id="scenario\d+">((?!<div class="card ).)*?<big>\s*${scenarioName} \|/
        assert matcher.find()
        return [matcher.group(1), matcher.group(2)]
    }

    private PerformanceReportScenario scenario(String name, List<String> statuses, List<PerformanceReportScenarioHistoryExecution> currentExecutions) {
        return new PerformanceReportScenario(statuses.collect { result(name, it) }, currentExecutions, [], false, [BUILD_ID] as Set, COMMIT)
    }

    private static PerformanceTestExecutionResult result(String name, String status) {
        return new PerformanceTestExecutionResult(scenarioName: name, scenarioClass: 'org.example.C', testProject: 'p', status: status)
    }

    private PerformanceReportScenarioHistoryExecution regressedExecution() {
        return new PerformanceReportScenarioHistoryExecution(new Date().getTime(), BUILD_ID, COMMIT, measuredOperationList([1, 1, 1]), measuredOperationList([2, 2, 2]))
    }

    private PerformanceReportScenarioHistoryExecution improvedExecution() {
        return new PerformanceReportScenarioHistoryExecution(new Date().getTime(), BUILD_ID, COMMIT, measuredOperationList([2, 2, 2]), measuredOperationList([1, 1, 1]))
    }
}
