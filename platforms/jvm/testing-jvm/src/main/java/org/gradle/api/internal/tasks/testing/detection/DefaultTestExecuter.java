/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.detection;

import org.gradle.api.file.FileTree;
import org.gradle.api.internal.classpath.ModuleRegistry;
import org.gradle.api.internal.tasks.testing.JvmTestExecutionSpec;
import org.gradle.api.internal.tasks.testing.TestDefinition;
import org.gradle.api.internal.tasks.testing.TestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.TestExecuter;
import org.gradle.api.internal.tasks.testing.TestFramework;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.WorkerTestDefinitionProcessorFactory;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.internal.tasks.testing.processors.MaxNParallelTestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.processors.PatternMatchTestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.processors.RestartEveryNTestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.processors.RunPreviousFailedFirstTestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.processors.TestMainAction;
import org.gradle.api.internal.tasks.testing.results.TestRetryShieldingTestResultProcessor;
import org.gradle.api.internal.tasks.testing.retry.RetryTestResultProcessor;
import org.gradle.api.internal.tasks.testing.retry.TestRetrySelection;
import org.gradle.api.internal.tasks.testing.retry.TestRetrySelector;
import org.gradle.api.internal.tasks.testing.retry.TestRetryClassCriteria;
import org.gradle.api.internal.tasks.testing.worker.ForkedTestClasspath;
import org.gradle.api.internal.tasks.testing.worker.ForkingTestDefinitionProcessor;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.testretry.TestRetryTaskExtension;
import org.gradle.internal.Cast;
import org.gradle.internal.Factory;
import org.gradle.internal.actor.ActorFactory;
import org.gradle.internal.time.Clock;
import org.gradle.internal.work.WorkerLeaseService;
import org.gradle.process.internal.worker.WorkerProcessFactory;
import org.gradle.util.internal.IncubationLogger;

import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The default test class scanner factory.
 */
public class DefaultTestExecuter implements TestExecuter<JvmTestExecutionSpec> {

    private static final Logger LOGGER = Logging.getLogger(DefaultTestExecuter.class);

    private final WorkerProcessFactory workerFactory;
    private final ActorFactory actorFactory;
    private final ForkedTestClasspathFactory testClasspathFactory;
    private final WorkerLeaseService workerLeaseService;
    private final int maxWorkerCount;
    private final Clock clock;
    private final DefaultTestFilter testFilter;
    private final TestRetryTaskExtension retry;
    private TestDefinitionProcessor<TestDefinition> processor;

    public DefaultTestExecuter(
        WorkerProcessFactory workerFactory, ActorFactory actorFactory, ModuleRegistry moduleRegistry,
        WorkerLeaseService workerLeaseService, int maxWorkerCount,
        Clock clock, DefaultTestFilter testFilter, TestRetryTaskExtension retry
    ) {
        this.workerFactory = workerFactory;
        this.actorFactory = actorFactory;
        this.testClasspathFactory = new ForkedTestClasspathFactory(moduleRegistry);
        this.workerLeaseService = workerLeaseService;
        this.maxWorkerCount = maxWorkerCount;
        this.clock = clock;
        this.testFilter = testFilter;
        this.retry = retry;
    }

    @Override
    public void execute(final JvmTestExecutionSpec testExecutionSpec, TestResultProcessor testResultProcessor) {
        final int maxRetries;
        final TestResultProcessor resultProcessor;
        if (isRetryProcessorOfPlugin(testResultProcessor)) {
            // The retry executer of a plugin, such as the one of the Develocity plugin, runs this executer for each of its rounds.
            // That executer retries the failed tests, so this executer does not.
            maxRetries = 0;
            // In some versions of the Gradle retry plugin, it would retry any test that had any kind of failure associated with it.
            // We attempt to capture assumption violations as failures for skipped tests.
            //
            // This would cause any test that had been skipped to be executed multiple times. This could sometimes cause real failures.
            // To work around this, we shield the test retry result processor from seeing test assumption failures.
            resultProcessor = new TestRetryShieldingTestResultProcessor(testResultProcessor);
        } else {
            maxRetries = retry.getMaxRetries().getOrElse(0);
            resultProcessor = testResultProcessor;
        }

        // All rounds are reported as one test run. When the failed tests pass in a later round, the test run is reported as successful.
        boolean failuresResolved = TestMainAction.runAsRootSuite(
            resultProcessor, clock, testExecutionSpec.getPath(), "Gradle Test Run " + testExecutionSpec.getIdentityPath(),
            rootResultProcessor -> executeRounds(testExecutionSpec, rootResultProcessor, maxRetries)
        );
        if (failuresResolved) {
            LOGGER.warn("There were failing tests in {} that passed when they were retried.", testExecutionSpec.getIdentityPath());
        }
    }

    private static boolean isRetryProcessorOfPlugin(@Nullable TestResultProcessor testResultProcessor) {
        if (testResultProcessor == null) {
            return false;
        }
        // KMP calls this code with a delegating test result processor that does not return sensible Class objects
        String canonicalName = testResultProcessor.getClass().getCanonicalName();
        return canonicalName != null && canonicalName.endsWith("org.gradle.testretry.internal.executer.RetryTestResultProcessor");
    }

    /**
     * Runs the tests, and runs the tests that failed again until no test fails or the maximum number of retries is reached.
     *
     * @return whether all tests that failed passed when they ran again, so that their failures do not fail the test run
     */
    private boolean executeRounds(JvmTestExecutionSpec testExecutionSpec, TestResultProcessor resultProcessor, int maxRetries) {
        if (maxRetries <= 0) {
            executeRound(testExecutionSpec, resultProcessor, TestRetryClassCriteria.none(), null);
            return false;
        }
        // The test workers decide how the tests of a class are retried, since they have the test classes loaded
        TestRetryClassCriteria classCriteria = new TestRetryClassCriteria(
            retry.getFilter().getIncludeClasses().get(),
            retry.getFilter().getIncludeAnnotationClasses().get(),
            retry.getFilter().getExcludeClasses().get(),
            retry.getFilter().getExcludeAnnotationClasses().get(),
            retry.getClassRetry().getIncludeClasses().get(),
            retry.getClassRetry().getIncludeAnnotationClasses().get()
        );
        int maxFailures = retry.getMaxFailures().getOrElse(0);
        boolean failOnSkippedAfterRetry = retry.getFailOnSkippedAfterRetry().getOrElse(true);

        boolean hasNonRetryableFailures = false;
        Map<RetryTestResultProcessor.FailedTest, TestRetrySelector> failedTests = Collections.emptyMap();
        // The first round runs the tests that the test task selects
        List<TestDefinition> retryDefinitions = null;
        for (int round = 0; ; round++) {
            RetryTestResultProcessor roundProcessor = new RetryTestResultProcessor(resultProcessor, failedTests, failOnSkippedAfterRetry, round > 0);
            executeRound(testExecutionSpec, roundProcessor, classCriteria, retryDefinitions);
            hasNonRetryableFailures |= roundProcessor.hasNonRetryableFailures();
            failedTests = roundProcessor.getFailedTests();
            if (failedTests.isEmpty()) {
                return round > 0 && !hasNonRetryableFailures && !retry.getFailOnPassedAfterRetry().getOrElse(false);
            }
            if (round == maxRetries || (maxFailures > 0 && failedTests.size() >= maxFailures)) {
                return false;
            }
            // The next round runs the tests that the selectors of the failed tests select
            retryDefinitions = TestRetrySelection.testDefinitionsFor(failedTests.values(), testExecutionSpec.getCandidateTestDefinitionDirs());
        }
    }

    private static WorkerTestDefinitionProcessorFactory<TestDefinition> processorFactoryOf(TestFramework testFramework) {
        // Cast away from ? so we don't need to propagate the wildcard everywhere
        // This is safe because the frameworks that don't accept all TestDefinitions will have the dir selection filtered out earlier
        // If a TestFramework begins to reject ClassTestDefinitions, this needs rethinking.
        return Cast.uncheckedNonnullCast(testFramework.getProcessorFactory());
    }

    private void executeRound(final JvmTestExecutionSpec testExecutionSpec, TestResultProcessor testResultProcessor, final TestRetryClassCriteria retryClassCriteria, @Nullable final List<TestDefinition> retryDefinitions) {
        final TestFramework testFramework = testExecutionSpec.getTestFramework();
        final WorkerTestDefinitionProcessorFactory<TestDefinition> testInstanceFactory = processorFactoryOf(testFramework);

        ForkedTestClasspath classpath = testClasspathFactory.create(
            testExecutionSpec.getClasspath(),
            testExecutionSpec.getModulePath()
        );

        final Factory<TestDefinitionProcessor<TestDefinition>> forkingProcessorFactory = () -> new ForkingTestDefinitionProcessor<>(workerLeaseService, workerFactory, testInstanceFactory, retryClassCriteria, testExecutionSpec.getJavaForkOptions(), classpath, testFramework.getWorkerConfigurationAction());
        final Factory<TestDefinitionProcessor<TestDefinition>> reforkingProcessorFactory = () -> new RestartEveryNTestDefinitionProcessor<>(forkingProcessorFactory, testExecutionSpec.getForkEvery());
        processor =
            new PatternMatchTestDefinitionProcessor<>(testFilter,
                new RunPreviousFailedFirstTestDefinitionProcessor<>(testExecutionSpec.getPreviousFailedTestClasses(), Collections.emptySet(),
                    new MaxNParallelTestDefinitionProcessor<>(getMaxParallelForks(testExecutionSpec), reforkingProcessorFactory, actorFactory)));

        final FileTree testClassFiles = testExecutionSpec.getCandidateClassFiles();
        final Set<File> testDefinitionDirs = testExecutionSpec.getCandidateTestDefinitionDirs();

        // When scanForTestClasses is false, the contract is that classes matching the include/exclude patterns
        // are executed as test classes without inspecting their bytecode. Suppress the framework detector so
        // that DefaultTestScanner falls back to a filename-only scan.
        TestFrameworkDetector frameworkDetector = testExecutionSpec.isScanForTestClasses() ? testFramework.getDetector() : null;
        if (frameworkDetector != null) {
            frameworkDetector.setTestClasses(new ArrayList<>(testExecutionSpec.getTestClassesDirs().getFiles()));
            frameworkDetector.setTestClasspath(classpath.getApplicationClasspath());
        }

        /*
         * We're possibly running non-class-based tests and there is a filter present.
         *
         * @see org.gradle.api.internal.tasks.testing.filter.FileTestSelectionMatcher
         */
        if (!testDefinitionDirs.isEmpty() && testFilter.hasPatterns()) {
            IncubationLogger.incubatingFeatureUsed("Filtering non-class-based tests");
        }

        final TestDefinitionProcessor<TestDefinition> definitionProcessor = processor;
        TestDetector detector = retryDefinitions == null
            ? new DefaultTestScanner(testClassFiles, testDefinitionDirs, frameworkDetector, processor)
            // The test definitions of the failed tests say what to run, so the test classes are not scanned again
            : () -> retryDefinitions.forEach(definitionProcessor::processTestDefinition);

        TestMainAction.processTests(detector, processor, testResultProcessor, workerLeaseService);
    }

    @Override
    public void stopNow() {
        if (processor != null) {
            processor.stopNow();
        }
    }

    private int getMaxParallelForks(JvmTestExecutionSpec testExecutionSpec) {
        int maxParallelForks = testExecutionSpec.getMaxParallelForks();
        if (maxParallelForks > maxWorkerCount) {
            LOGGER.info("{}.maxParallelForks ({}) is larger than max-workers ({}), forcing it to {}", testExecutionSpec.getPath(), maxParallelForks, maxWorkerCount, maxWorkerCount);
            maxParallelForks = maxWorkerCount;
        }
        return maxParallelForks;
    }
}
