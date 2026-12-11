/*
 * Copyright 2019 the original author or authors.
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
import org.gradle.performance.measure.Duration
import org.gradle.performance.measure.MeasuredOperation
import org.gradle.performance.results.MeasuredOperationList
import org.gradle.performance.results.PerformanceReportScenario
import org.gradle.performance.results.PerformanceReportScenarioHistoryExecution
import org.gradle.performance.results.PerformanceTestExecutionResult
import org.gradle.performance.results.UnmeasuredExecution

class DefaultPerformanceExecutionDataProviderTest extends ResultSpecification {

    private static final String COMMIT = 'commit-under-test'

    def 'identifies this pipeline\'s executions by build id (CI) or commit (local) and gates the recorded verdict on them'() {
        given:
        // The result JSON no longer carries a build id - only the scenario identity and the test's status.
        def teamCityExecution = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')
        // The DB has a regressed row produced by this pipeline's bucket, plus a row from an unrelated build/commit.
        def pipelineRow = regressedExecution('114134082', COMMIT)
        def foreignRow = regressedExecution('114123152', 'other-commit')

        when:
        def scenario = new PerformanceReportScenario([teamCityExecution], [pipelineRow, foreignRow], [], false, pipelineBuildIds as Set, currentCommit)

        then:
        scenario.currentExecutions*.teamCityBuildId == expectedCurrentBuildIds
        scenario.regressedInThisPipeline == expectedRegressed
        // fromCache: this pipeline is known (CI) but none of its builds produced a measurement -> the bucket result
        // was restored from the build cache, and any carried-over status must not be shown as this chain's outcome.
        scenario.fromCache == expectedFromCache

        where:
        desc                  | pipelineBuildIds | currentCommit | expectedCurrentBuildIds | expectedRegressed | expectedFromCache
        'CI, fresh run'       | ['114134082']    | 'ignored'     | ['114134082']           | true              | false
        'CI, build-cache hit' | ['999999']       | 'ignored'     | []                      | false             | true
        'local, by commit'    | []               | COMMIT        | ['114134082']           | true              | false
    }

    def 'only a cross-version scenario is gated by the in-pipeline verdict'() {
        given:
        def failed = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')
        def row = regressedExecution('build-1', COMMIT)

        when:
        def scenario = new PerformanceReportScenario([failed], [row], [], crossBuild, ['build-1'] as Set, COMMIT)

        then:
        scenario.regressed
        scenario.regressedInThisPipeline == regressedInThisPipeline

        where:
        crossBuild | regressedInThisPipeline
        false      | true
        true       | false
    }

    def 'a flaky scenario that regresses once but recovers on retry does not fail the build'() {
        given:
        // On CI a scenario is retried once (testRetry.maxRetries = 1), so a flaky scenario produces two current
        // executions under the same bucket build id: one that regressed and one that recovered. The build must only
        // fail when the test failed on every attempt.
        def firstAttempt = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')
        def retryAttempt = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'SUCCESS')

        when:
        def scenario = new PerformanceReportScenario([firstAttempt, retryAttempt], [regressedExecution('build-1', COMMIT), improvedExecution('build-1', COMMIT)], [], false, ['build-1'] as Set, COMMIT)

        then:
        scenario.currentExecutions.size() == 2
        scenario.passedOnRetry
        !scenario.regressedInThisPipeline
    }

    def 'a scenario that regresses across every retry fails the build'() {
        given:
        def firstAttempt = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')
        def retryAttempt = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')

        when:
        def scenario = new PerformanceReportScenario([firstAttempt, retryAttempt], [regressedExecution('build-1', COMMIT), regressedExecution('build-1', COMMIT)], [], false, ['build-1'] as Set, COMMIT)

        then:
        scenario.currentExecutions.size() == 2
        !scenario.passedOnRetry
        scenario.regressedInThisPipeline
    }

    def 'a scenario whose own test passed does not fail the build, even if its measurements look regressed'() {
        given:
        def passed = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'SUCCESS')
        def slower = new PerformanceReportScenarioHistoryExecution(
            new Date().getTime(), 'build-1', COMMIT, millisOperationList([1000] * 10), millisOperationList([1030] * 10))

        when:
        def scenario = new PerformanceReportScenario([passed], [slower], [], false, ['build-1'] as Set, COMMIT)

        then:
        slower.confidentToSayWorse()
        scenario.aboutToRegress
        !scenario.regressedInThisPipeline
    }

    def 'a scenario that errored in this pipeline fails the build even though it produced no measurement'() {
        given:
        // An Android Studio sync that cannot start, a test project that no longer builds: the scenario fails before
        // recording anything, so it has no comparable measurement and isRegressedInThisPipeline() can never see it.
        // The runner reports from a finally block, so the errored run still writes a row stamped with its own build
        // id - and that row is the only evidence the gate has. This is how AGP 9.4.0 reached master with the Studio
        // sync failing on every run, see https://github.com/gradle/gradle/pull/39189.
        def teamCityExecution = new PerformanceTestExecutionResult(
            scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p',
            status: 'FAILURE', testFailure: 'Gradle sync has failed')

        when:
        def scenario = new PerformanceReportScenario(
            [teamCityExecution], [], [new UnmeasuredExecution('build-1', COMMIT)], false, ['build-1'] as Set, COMMIT)

        then:
        scenario.currentExecutions.empty
        !scenario.regressedInThisPipeline
        !scenario.fromCache          // it ran here, so it must not be excused as a cached result
        scenario.erroredInThisPipeline
    }

    def 'a bucket restored from the build cache leaves no row, so its carried-over failure does not fail the build'() {
        given:
        // A build-cache hit forks no test JVM, so it writes neither a measurement nor an errored run. The FAILURE in
        // the restored JSON belongs to the build that originally produced it.
        def replayed = new PerformanceTestExecutionResult(
            scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p',
            status: 'FAILURE', testFailure: 'failed in an unrelated build')

        when:
        def scenario = new PerformanceReportScenario([replayed], [], [], false, ['build-1'] as Set, COMMIT)

        then:
        scenario.fromCache
        !scenario.erroredInThisPipeline
    }

    def 'an errored run from an unrelated build is not attributed to this pipeline'() {
        given:
        // Rows for this scenario exist from earlier builds that errored; none of them is ours.
        when:
        def scenario = new PerformanceReportScenario(
            [new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')],
            [],
            [new UnmeasuredExecution('some-older-build', 'other-commit')],
            false,
            ['build-1'] as Set,
            COMMIT)

        then:
        scenario.fromCache
        !scenario.erroredInThisPipeline
    }

    def 'a scenario that errors once and measures on the in-pipeline retry does not fail the build'() {
        given:
        // testRetry.maxRetries = 1 on CI: the first attempt errored and wrote a measurement-less row, the retry ran
        // to completion and measured. Consistent with isRegressedInThisPipeline(), a recovered scenario stays green.
        def teamCityExecution = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'SUCCESS')

        when:
        def scenario = new PerformanceReportScenario(
            [teamCityExecution], [improvedExecution('build-1', COMMIT)], [new UnmeasuredExecution('build-1', COMMIT)], false, ['build-1'] as Set, COMMIT)

        then:
        !scenario.erroredInThisPipeline
    }

    def 'a regression is left to the measured verdict rather than reported as an error'() {
        given:
        // A regression fails the test but still measures, so the row is complete and the flakiness model decides.
        // The error gate must not pre-empt that.
        def failed = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')

        when:
        def scenario = new PerformanceReportScenario([failed], [regressedExecution('build-1', COMMIT)], [], false, ['build-1'] as Set, COMMIT)

        then:
        !scenario.erroredInThisPipeline
        scenario.regressedInThisPipeline
    }

    def 'locally the authoritative build ids are unknown, so an errored run is matched by commit'() {
        when:
        def scenario = new PerformanceReportScenario(
            [new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')],
            [],
            [new UnmeasuredExecution(null, COMMIT), new UnmeasuredExecution(null, 'other-commit')],
            false,
            [] as Set,
            COMMIT)

        then:
        scenario.currentUnmeasuredExecutions.size() == 1
        scenario.erroredInThisPipeline
    }

    def 'a cross-build scenario is not gated by the error check'() {
        given:
        // Cross-build has no version-comparison model; its verdict comes from the recorded status, as before.
        def failed = new PerformanceTestExecutionResult(scenarioName: 'x', scenarioClass: 'org.example.C', testProject: 'p', status: 'FAILURE')

        when:
        def scenario = new PerformanceReportScenario(
            [failed], [], [new UnmeasuredExecution('build-1', COMMIT)], true, ['build-1'] as Set, COMMIT)

        then:
        !scenario.erroredInThisPipeline
    }

    private PerformanceReportScenarioHistoryExecution regressedExecution(String teamCityBuildId, String commitId) {
        // current markedly slower than baseline (1s -> 2s, +100%): fails the test-failure criterion outright
        return new PerformanceReportScenarioHistoryExecution(new Date().getTime(), teamCityBuildId, commitId, measuredOperationList([1, 1, 1]), measuredOperationList([2, 2, 2]))
    }

    private PerformanceReportScenarioHistoryExecution improvedExecution(String teamCityBuildId, String commitId) {
        // current markedly faster than baseline (2s -> 1s, -50%): the opposite verdict, e.g. a passing retry
        return new PerformanceReportScenarioHistoryExecution(new Date().getTime(), teamCityBuildId, commitId, measuredOperationList([2, 2, 2]), measuredOperationList([1, 1, 1]))
    }

    private MeasuredOperationList millisOperationList(List<Integer> millis) {
        MeasuredOperationList ret = new MeasuredOperationList()
        ret.addAll(millis.collect { new MeasuredOperation(totalTime: Duration.millis(it)) })
        return ret
    }
}
