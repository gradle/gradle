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

package org.gradle.api.internal.tasks.testing;

import com.google.common.base.Joiner;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.internal.exceptions.MarkedVerificationException;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.internal.tasks.testing.junit.result.JUnitXmlResultOptions;
import org.gradle.api.internal.tasks.testing.junit.result.TestEventReporterAsListener;
import org.gradle.api.internal.tasks.testing.logging.FullExceptionFormatter;
import org.gradle.api.internal.tasks.testing.logging.ShortExceptionFormatter;
import org.gradle.api.internal.tasks.testing.logging.TestCountLogger;
import org.gradle.api.internal.tasks.testing.logging.TestEventLogger;
import org.gradle.api.internal.tasks.testing.logging.TestExceptionFormatter;
import org.gradle.api.internal.tasks.testing.logging.TestLoggingAdapter;
import org.gradle.api.internal.tasks.testing.logging.TestWorkerProgressListener;
import org.gradle.api.internal.tasks.testing.report.TestReporter;
import org.gradle.api.internal.tasks.testing.report.generic.CustomEntryProblems;
import org.gradle.api.internal.tasks.testing.report.generic.DefaultCustomHtmlReportEntries;
import org.gradle.api.internal.tasks.testing.report.generic.GenericHtmlTestReportGenerator;
import org.gradle.api.internal.tasks.testing.report.generic.IsolatedCustomEntry;
import org.gradle.api.internal.tasks.testing.report.generic.JunitXmlTestReportGenerator;
import org.gradle.api.internal.tasks.testing.report.generic.TestTreeModelResultsProvider;
import org.gradle.api.internal.tasks.testing.results.StateTrackingTestResultProcessor;
import org.gradle.api.internal.tasks.testing.results.SynchronizedTestListenerInternal;
import org.gradle.api.internal.tasks.testing.results.TestListenerAdapter;
import org.gradle.api.internal.tasks.testing.results.TestListenerInternal;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResultStore;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.problems.Problems;
import org.gradle.api.provider.Provider;
import org.gradle.api.reporting.DirectoryReport;
import org.gradle.api.tasks.testing.AbstractTestTask;
import org.gradle.api.tasks.testing.TestEventReporterFactory;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.api.tasks.testing.logging.v2.TestLoggingContainer;
import org.gradle.api.tasks.testing.reports.v2.JUnitXmlReport;
import org.gradle.api.tasks.testing.reports.v2.TestTaskReports;
import org.gradle.internal.Cast;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.event.ListenerBroadcast;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.logging.progress.ProgressLogger;
import org.gradle.internal.logging.progress.ProgressLoggerFactory;
import org.gradle.internal.logging.text.StyledTextOutputFactory;
import org.gradle.internal.service.ServiceRegistry;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the tests of a test task. The task types with eager and with lazy properties both run their tests with this class.
 */
@NullMarked
public class TestTaskWork {

    /**
     * The parts of the test run that a task type can replace.
     */
    public interface Hooks {
        TestExecuter<? extends TestExecutionSpec> createTestExecuter();

        TestExecutionSpec createTestExecutionSpec();

        int getReportEntrySkipLevels();

        List<String> getNoMatchingTestErrorReasons();

        boolean testsAreNotFiltered();
    }

    private final Task task;
    private final ServiceRegistry services;
    private final TestTaskSharedState state;
    private final TestLoggingContainer testLogging;
    private final TestTaskReports reports;
    private final Provider<Directory> binaryResultsDirectory;
    private final DefaultTestFilter filter;
    private final boolean failFast;
    private final boolean ignoreFailures;
    private final boolean failOnNoDiscoveredTests;
    private final Hooks hooks;

    public TestTaskWork(
        Task task,
        ServiceRegistry services,
        TestTaskSharedState state,
        TestLoggingContainer testLogging,
        TestTaskReports reports,
        Provider<Directory> binaryResultsDirectory,
        DefaultTestFilter filter,
        boolean failFast,
        boolean ignoreFailures,
        boolean failOnNoDiscoveredTests,
        Hooks hooks
    ) {
        this.task = task;
        this.services = services;
        this.state = state;
        this.testLogging = testLogging;
        this.reports = reports;
        this.binaryResultsDirectory = binaryResultsDirectory;
        this.filter = filter;
        this.failFast = failFast;
        this.ignoreFailures = ignoreFailures;
        this.failOnNoDiscoveredTests = failOnNoDiscoveredTests;
        this.hooks = hooks;
    }

    public void execute() {
        LogLevel currentLevel = determineCurrentLogLevel();
        // The loggers read the lazy options of the level through an eager view
        TestLogging levelLogging = new TestLoggingAdapter(testLogging.get(currentLevel));
        TestExceptionFormatter exceptionFormatter = getExceptionFormatter(levelLogging);
        TestEventLogger eventLogger = new TestEventLogger(services.get(StyledTextOutputFactory.class), currentLevel, levelLogging, exceptionFormatter);
        state.getTestListeners().addListener(eventLogger);
        state.getTestOutputListeners().addListener(eventLogger);

        TestExecutionSpec executionSpec = hooks.createTestExecutionSpec();

        final File binaryResultsDir = binaryResultsDirectory.get().getAsFile();
        FileSystemOperations fs = services.get(FileSystemOperations.class);
        fs.delete(spec -> spec.delete(binaryResultsDir));

        try {
            Files.createDirectories(binaryResultsDir.toPath());
        } catch (IOException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }

        ProgressLoggerFactory progressLoggerFactory = services.get(ProgressLoggerFactory.class);
        ListenerManager listenerManager = services.get(ListenerManager.class);

        // Log number of completed, skipped, and failed tests to console, and update live as count changes
        TestCountLogger testCountLogger = new TestCountLogger(progressLoggerFactory);
        state.getTestListeners().addListener(testCountLogger);

        // Adapt all listeners registered with addTestListener() and addTestOutputListener() to TestListenerInternal
        ListenerBroadcast<@NonNull TestListenerInternal> testListenerInternalBroadcaster = listenerManager.createAnonymousBroadcaster(TestListenerInternal.class);
        testListenerInternalBroadcaster.add(new TestListenerAdapter(
            state.getTestListeners().get(listenerManager).getSource(),
            state.getTestOutputListeners().get(listenerManager).getSource(),
            state.getTestMetadataListeners().get(listenerManager).getSource()
        ));

        // Log to the console which tests are currently executing, and update live as current tests change
        ProgressLogger parentProgressLogger = progressLoggerFactory.newOperation(AbstractTestTask.class);
        parentProgressLogger.setDescription("Test Execution");
        parentProgressLogger.started();
        TestWorkerProgressListener testWorkerProgressListener = new TestWorkerProgressListener(progressLoggerFactory, parentProgressLogger);
        testListenerInternalBroadcaster.add(testWorkerProgressListener);

        TestReportGenerator reportGenerator = createReportGenerator();
        try (TestEventReporterAsListener reporterAsListener = new TestEventReporterAsListener(descriptor -> ((TestEventReporterFactoryInternal) services.get(TestEventReporterFactory.class)).createInternalTestEventReporter(
            ignored -> descriptor,
            binaryResultsDirectory.get(),
            reportGenerator,
            testListenerInternalBroadcaster,
            hooks.getReportEntrySkipLevels(),
            false
        ))) {
            TestExecuter<TestExecutionSpec> testExecuter = Cast.uncheckedNonnullCast(hooks.createTestExecuter());
            // Note: We don't have concurrency that requires a synchronized listener, but plugins that replace the test executer may.
            // KGP is known to be one such plugin, see their `TCServiceMessagesClient`.
            // This wrapper does not guarantee correctness from other parts of the system, but it restores previous behavior.
            // It is recommended that plugins handle synchronization themselves and migrate to the new TestEventReporter APIs.
            TestListenerInternal resultProcessorDelegate = new SynchronizedTestListenerInternal(reporterAsListener);
            if (failFast) {
                resultProcessorDelegate = new FailFastTestListenerInternal(testExecuter, resultProcessorDelegate);
            }

            TestResultProcessor resultProcessor = new StateTrackingTestResultProcessor(resultProcessorDelegate);

            try {
                testExecuter.execute(executionSpec, resultProcessor);
            } finally {
                parentProgressLogger.completed();
                testWorkerProgressListener.completeAll();
                state.getTestListeners().removeAllListeners();
                state.getTestOutputListeners().removeAllListeners();
                testListenerInternalBroadcaster.removeAll();
            }

            maybeEmitFailureFromResults(testCountLogger);
        }
    }

    // only way I know of to determine current log level
    private LogLevel determineCurrentLogLevel() {
        for (LogLevel level : LogLevel.values()) {
            if (task.getLogger().isEnabled(level)) {
                return level;
            }
        }
        throw new AssertionError("could not determine current log level");
    }

    private static TestExceptionFormatter getExceptionFormatter(TestLogging testLogging) {
        switch (testLogging.getExceptionFormat()) {
            case SHORT:
                return new ShortExceptionFormatter(testLogging);
            case FULL:
                return new FullExceptionFormatter(testLogging);
            default:
                throw new AssertionError();
        }
    }

    @Nullable
    private TestReportGenerator createReportGenerator() {
        List<TestReportGenerator> reportGenerators = new ArrayList<>();
        ObjectFactory objectFactory = services.get(ObjectFactory.class);

        DirectoryReport html = reports.getHtml();
        File outputLocation = html.getOutputLocation().get().getAsFile();
        if (html.getRequired().get()) {
            DefaultCustomHtmlReportEntries entries = (DefaultCustomHtmlReportEntries) reports.getCustomHtmlReportEntries();
            TestReporter testReporter = state.getTestReporter();
            if (testReporter != null) {
                if (!entries.isEmpty()) {
                    IllegalStateException failure = new IllegalStateException(
                        "Cannot add custom entries to the HTML test report of " + task + ", as it uses a custom TestReporter."
                    );
                    throw CustomEntryProblems.createFailure(
                        services.get(Problems.class),
                        failure,
                        CustomEntryProblems.CUSTOM_TEST_REPORTER,
                        failure.getMessage(),
                        ImmutableList.of("Remove the custom TestReporter.", "Remove the custom entries of the HTML report.")
                    );
                }
                // Map results for legacy reporting interface
                reportGenerators.add(new CustomTestReportingGenerator(
                    outputLocation,
                    testReporter,
                    services.get(SerializableTestResult.Codec.class)
                ));
            } else {
                List<IsolatedCustomEntry> customEntries = entries.isolate();
                reportGenerators.add(objectFactory.newInstance(GenericHtmlTestReportGenerator.class, outputLocation.toPath(), customEntries));
            }
        } else {
            task.getLogger().info("Test report disabled, omitting generation of the HTML test report.");
        }

        JUnitXmlReport junitXml = reports.getJunitXml();
        if (junitXml.getRequired().get()) {
            JUnitXmlResultOptions xmlResultOptions = new JUnitXmlResultOptions(
                junitXml.getOutputPerTestCase().get(),
                junitXml.getMergeReruns().get(),
                junitXml.getIncludeSystemOutLog().get(),
                junitXml.getIncludeSystemErrLog().get()
            );
            reportGenerators.add(objectFactory.newInstance(JunitXmlTestReportGenerator.class, junitXml.getOutputLocation().get().getAsFile().toPath(), xmlResultOptions));
        }

        if (reportGenerators.isEmpty()) {
            return null;
        } else if (reportGenerators.size() == 1) {
            return reportGenerators.get(0);
        } else {
            // Using get(0) prefers the HTML report if present
            return new MultiTestReportGenerator(reportGenerators.get(0), ImmutableSet.copyOf(reportGenerators.subList(1, reportGenerators.size())));
        }
    }

    /**
     * Emit failures computed from the collected test results. May throw an exception or log warnings.
     * <p>
     * Note that this may print warnings or throw exceptions even if no test fails, e.g. if no tests were discovered.
     * The task should still fail in that case.
     * </p>
     */
    private void maybeEmitFailureFromResults(TestCountLogger testCountLogger) {
        TestWorkerFailureException workerFailure = testCountLogger.getWorkerFailure();
        if (workerFailure != null) {
            throw workerFailure;
        }

        if (testCountLogger.hadFailures()) {
            if (ignoreFailures) {
                return;
            }
            throw new MarkedVerificationException("There were failing tests.");
        }

        if (testCountLogger.getTotalTests() == 0) {
            // No tests were executed, the following rules apply:
            // - If there are no filters, and no tests or test suites were discovered, fail
            // - If there are filters and the task is configured to fail when no tests match the filters, throw an exception
            // - Otherwise, this is fine - the task should succeed with no warnings or errors
            if (hooks.testsAreNotFiltered()) {
                if (testCountLogger.getTotalDiscoveredItems() == 0 && failOnNoDiscoveredTests) {
                    throw new GradleException("There are test sources present and no filters are applied, but the test task did not discover any tests to execute. This is likely due to a misconfiguration. Please check your test configuration. If this is not a misconfiguration, this error can be disabled by setting the 'failOnNoDiscoveredTests' property to false.");
                }
            } else if (patternFiltersSpecified(filter) && filter.isFailOnNoMatchingTests()) {
                throw new GradleException("No tests found for given includes: " + Joiner.on(' ').join(hooks.getNoMatchingTestErrorReasons()));
            }
        }
    }

    public static boolean patternFiltersSpecified(DefaultTestFilter filter) {
        return !filter.getIncludePatterns().isEmpty()
            || !filter.getCommandLineIncludePatterns().isEmpty()
            || !filter.getExcludePatterns().isEmpty();
    }

    public static List<String> filterErrorReasons(DefaultTestFilter filter) {
        List<String> reasons = new ArrayList<>();
        if (!filter.getIncludePatterns().isEmpty()) {
            reasons.add(filter.getIncludePatterns() + "(filter.includeTestsMatching)");
        }
        if (!filter.getCommandLineIncludePatterns().isEmpty()) {
            reasons.add(filter.getCommandLineIncludePatterns() + "(--tests filter)");
        }
        return reasons;
    }

    /**
     * Internal {@link TestReportGenerator} implementation that wires results to the provided {@link TestReporter}.
     */
    private static final class CustomTestReportingGenerator implements TestReportGenerator {
        private final File outputDir;
        private final TestReporter testReporter;
        private final SerializableTestResult.Codec resultCodec;

        private CustomTestReportingGenerator(File outputDir, TestReporter testReporter, SerializableTestResult.Codec resultCodec) {
            this.outputDir = outputDir;
            this.testReporter = testReporter;
            this.resultCodec = resultCodec;
        }

        @Override
        public GeneratedTestReport generate(List<Path> resultsDirectories) {
            if (resultsDirectories.size() > 1) {
                throw new IllegalArgumentException("CustomTestReportingGenerator can only generate a report from a single results directory. Found: " + resultsDirectories);
            }
            TestTreeModelResultsProvider.useResultsFrom(
                new SerializableTestResultStore(resultsDirectories.get(0), resultCodec),
                resultsProvider -> testReporter.generateReport(resultsProvider, outputDir)
            );
            return new GeneratedTestReport(GeneratedTestReport.Kind.HTML, outputDir.toPath().resolve("index.html"));
        }
    }
}
