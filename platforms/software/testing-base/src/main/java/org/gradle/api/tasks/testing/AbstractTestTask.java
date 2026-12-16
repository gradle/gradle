/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.api.tasks.testing;

import com.google.common.base.Joiner;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.internal.ConventionTask;
import org.gradle.api.internal.exceptions.MarkedVerificationException;
import org.gradle.api.internal.tasks.testing.DefaultTestTaskReports;
import org.gradle.api.internal.tasks.testing.FailFastTestListenerInternal;
import org.gradle.api.internal.tasks.testing.GeneratedTestReport;
import org.gradle.api.internal.tasks.testing.MultiTestReportGenerator;
import org.gradle.api.internal.tasks.testing.TestEventReporterFactoryInternal;
import org.gradle.api.internal.tasks.testing.TestExecuter;
import org.gradle.api.internal.tasks.testing.TestExecutionSpec;
import org.gradle.api.internal.tasks.testing.TestReportGenerator;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.TestWorkerFailureException;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.internal.tasks.testing.junit.result.JUnitXmlResultOptions;
import org.gradle.api.internal.tasks.testing.junit.result.TestEventReporterAsListener;
import org.gradle.api.internal.tasks.testing.logging.DefaultTestLoggingContainer;
import org.gradle.api.internal.tasks.testing.logging.FullExceptionFormatter;
import org.gradle.api.internal.tasks.testing.logging.ShortExceptionFormatter;
import org.gradle.api.internal.tasks.testing.logging.TestCountLogger;
import org.gradle.api.internal.tasks.testing.logging.TestEventLogger;
import org.gradle.api.internal.tasks.testing.logging.TestExceptionFormatter;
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
import org.gradle.api.invocation.Gradle;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.problems.Problems;
import org.gradle.api.provider.Property;
import org.gradle.api.reporting.DirectoryReport;
import org.gradle.api.reporting.Reporting;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.VerificationTask;
import org.gradle.api.tasks.options.Option;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.api.tasks.testing.logging.TestLoggingContainer;
import org.gradle.internal.Cast;
import org.gradle.internal.Describables;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.dispatch.Dispatch;
import org.gradle.internal.dispatch.MethodInvocation;
import org.gradle.internal.event.ListenerBroadcast;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.logging.progress.ProgressLogger;
import org.gradle.internal.logging.progress.ProgressLoggerFactory;
import org.gradle.internal.logging.text.StyledTextOutputFactory;
import org.gradle.internal.nativeintegration.network.HostnameLookup;
import org.gradle.internal.operations.BuildOperationExecutor;
import org.gradle.internal.operations.BuildOperationRunner;
import org.gradle.internal.reflect.Instantiator;
import org.gradle.listener.ClosureBackedMethodInvocationDispatch;
import org.gradle.util.internal.ClosureBackedAction;
import org.gradle.util.internal.ConfigureUtil;
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Abstract class for all test tasks.
 *
 * <ul>
 *     <li>Support for test listeners</li>
 *     <li>Support for reporting</li>
 *     <li>Support for report linking in the console output</li>
 * </ul>
 *
 * <p><b>Note:</b> This abstract class is not intended for implementation by build script or plugin authors.
 *
 * @since 4.4
 */
@DisableCachingByDefault(because = "Abstract super-class, not to be instantiated directly")
public abstract class AbstractTestTask extends ConventionTask implements VerificationTask, Reporting<TestTaskReports> {
    private static final int MAX_SUITE_NAMES_IN_WARNING = 5;

    /**
     * Wraps a list of listeners to subscribe, and lazily configures an anonymous broadcaster with those listeners when requested.
     * Instances of this class are suitable for serialization (as long as listeners are serializable as well).
     */
    private class BroadcastSubscriptions<T> {
        private final Class<T> listenerClass;
        private final List<Object> subscribedListeners = new LinkedList<Object>();
        private transient ListenerBroadcast<T> broadcaster;

        private BroadcastSubscriptions(Class<T> listenerClass) {
            this.listenerClass = listenerClass;
        }

        @SuppressWarnings("unchecked")
        ListenerBroadcast<T> get() {
            if (broadcaster == null) {
                broadcaster = getListenerManager().createAnonymousBroadcaster(listenerClass);
                for (Object listener : subscribedListeners) {
                    if (listenerClass.isInstance(listener)) {
                        broadcaster.add((T) listener);
                    } else {
                        broadcaster.add((Dispatch<MethodInvocation>) listener);
                    }
                }
            }
            return broadcaster;
        }

        void addListener(T listener) {
            subscribedListeners.add(listener);
            if (broadcaster != null) {
                broadcaster.add(listener);
            }
        }

        void addListener(Dispatch<MethodInvocation> listener) {
            subscribedListeners.add(listener);
            if (broadcaster != null) {
                broadcaster.add(listener);
            }
        }

        void removeListener(Object listener) {
            subscribedListeners.remove(listener);
            if (broadcaster != null) {
                broadcaster.remove(listener);
            }
        }

        void removeAllListeners() {
            subscribedListeners.clear();
            if (broadcaster != null) {
                broadcaster.removeAll();
            }
        }
    }

    private final DefaultTestFilter filter;
    private final TestTaskReports reports;
    private final BroadcastSubscriptions<TestListener> testListenerSubscriptions;
    private final BroadcastSubscriptions<TestOutputListener> testOutputListenerSubscriptions;
    private final BroadcastSubscriptions<TestMetadataListener> testMetadataListenerSubscriptions;
    private final TestLoggingContainer testLogging;
    private TestReporter testReporter;
    private boolean ignoreFailures;
    private boolean failFast;

    /**
     * Creates a new {@code AbstractTestTask}.
     *
     * @since 4.4
     */
    @SuppressWarnings("this-escape")
    public AbstractTestTask() {
        ObjectFactory objectFactory = getObjectFactory();
        testLogging = objectFactory.newInstance(DefaultTestLoggingContainer.class);
        testListenerSubscriptions = new BroadcastSubscriptions<>(TestListener.class);
        testOutputListenerSubscriptions = new BroadcastSubscriptions<>(TestOutputListener.class);
        testMetadataListenerSubscriptions = new BroadcastSubscriptions<>(TestMetadataListener.class);

        reports = getObjectFactory().newInstance(DefaultTestTaskReports.class, Describables.quoted("Task", getIdentityPath()));
        reports.getJunitXml().getRequired().set(true);
        reports.getHtml().getRequired().set(true);

        filter = objectFactory.newInstance(DefaultTestFilter.class);
        getFailOnNoDiscoveredTests().convention(true);
    }

    @Inject
    protected abstract ProgressLoggerFactory getProgressLoggerFactory();

    @Inject
    protected abstract StyledTextOutputFactory getTextOutputFactory();

    // Method kept for binary compatibility.
    @SuppressWarnings("unused")
    @Inject
    protected abstract HostnameLookup getHostnameLookup();

    // Method kept for binary compatibility.
    @SuppressWarnings("unused")
    @Inject
    protected abstract BuildOperationRunner getBuildOperationRunner();

    // Method kept for binary compatibility.
    @SuppressWarnings("unused")
    @Inject
    protected abstract BuildOperationExecutor getBuildOperationExecutor();

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    // Method kept for binary compatibility.
    @SuppressWarnings("unused")
    @Inject
    protected abstract Instantiator getInstantiator();

    @Inject
    protected abstract ListenerManager getListenerManager();

    @Inject
    protected abstract FileSystemOperations getFileSystemOperations();

    @Inject
    protected abstract TestEventReporterFactory getTestEventReporterFactory();

    /**
     * Creates test executer. For internal use only.
     *
     * @since 4.4
     */
    protected abstract TestExecuter<? extends TestExecutionSpec> createTestExecuter();

    /**
     * Creates test execution specification. For internal use only.
     *
     * @since 4.4
     */
    protected abstract TestExecutionSpec createTestExecutionSpec();

    /**
     * Returns the number of top level entries to skip in reports. For internal use only.
     *
     * @since 9.3.0
     */
    @Internal
    protected int getReportEntrySkipLevels() {
        return 0;
    }

    /**
     * Sets the test reporter to use for generating reports.
     *
     * @deprecated Only present for compatibility with cashapp/paparazzi. No direct replacement, but custom entries may cover your use case.
     */
    @Deprecated
    void setTestReporter(TestReporter testReporter) {
        this.testReporter = testReporter;
    }

    // only way I know of to determine current log level
    private LogLevel determineCurrentLogLevel() {
        for (LogLevel level : LogLevel.values()) {
            if (getLogger().isEnabled(level)) {
                return level;
            }
        }
        throw new AssertionError("could not determine current log level");
    }

    /**
     * Returns the root directory property for the test results in internal binary format.
     *
     * @since 4.4
     */
    @OutputDirectory
    public abstract DirectoryProperty getBinaryResultsDirectory();

    /**
     * Registers a test listener with this task. Consider also the following handy methods for quicker hooking into test execution: {@link #beforeTest(Closure)}, {@link
     * #afterTest(Closure)}, {@link #beforeSuite(Closure)}, {@link #afterSuite(Closure)} <p> This listener will NOT be notified of tests executed by other tasks. To
     * get that behavior, use {@link Gradle#addListener(Object)}.
     *
     * @param listener The listener to add.
     * @since 4.4
     */
    public void addTestListener(TestListener listener) {
        testListenerSubscriptions.addListener(listener);
    }

    private void addDispatchAsTestListener(String methodName, Closure closure) {
        testListenerSubscriptions.addListener(new ClosureBackedMethodInvocationDispatch(methodName, closure));
    }

    /**
     * Registers a output listener with this task. Quicker way of hooking into output events is using the {@link #onOutput(Closure)} method.
     *
     * @param listener The listener to add.
     * @since 4.4
     */
    public void addTestOutputListener(TestOutputListener listener) {
        testOutputListenerSubscriptions.addListener(listener);
    }

    private void addDispatchAsTestOutputListener(String methodName, Closure closure) {
        testOutputListenerSubscriptions.addListener(new ClosureBackedMethodInvocationDispatch(methodName, closure));
    }

    /**
     * Registers a metadata listener with this task.
     *
     * @param listener The listener to add.
     * @since 9.4.0
     */
    @Incubating
    public void addTestMetadataListener(TestMetadataListener listener) {
        testMetadataListenerSubscriptions.addListener(listener);
    }

    /**
     * Unregisters a test listener with this task.  This method will only remove listeners that were added by calling {@link #addTestListener(TestListener)} on this task. If the listener was
     * registered with Gradle using {@link Gradle#addListener(Object)} this method will not do anything. Instead, use {@link
     * Gradle#removeListener(Object)}.
     *
     * @param listener The listener to remove.
     * @since 4.4
     */
    public void removeTestListener(TestListener listener) {
        testListenerSubscriptions.removeListener(listener);
    }

    /**
     * Unregisters a test output listener with this task.  This method will only remove listeners that were added by calling {@link #addTestOutputListener(TestOutputListener)} on this task.  If the
     * listener was registered with Gradle using {@link Gradle#addListener(Object)} this method will not do anything. Instead, use {@link
     * Gradle#removeListener(Object)}.
     *
     * @param listener The listener to remove.
     * @since 4.4
     */
    public void removeTestOutputListener(TestOutputListener listener) {
        testOutputListenerSubscriptions.removeListener(listener);
    }

    /**
     * Unregisters a test metadata listener with this task.  This method will only remove listeners that were added by calling {@link #addTestMetadataListener(TestMetadataListener)} on this task.  If the
     * listener was registered with Gradle using {@link Gradle#addListener(Object)} this method will not do anything. Instead, use {@link
     * Gradle#removeListener(Object)}.
     *
     * @param listener The listener to remove.
     * @since 9.4.0
     */
    @Incubating
    public void removeTestMetadataListener(TestMetadataListener listener) {
        testMetadataListenerSubscriptions.removeListener(listener);
    }

    /**
     * {@inheritDoc}
     */
    @Internal
    @Override
    @ToBeReplacedByLazyProperty
    public boolean getIgnoreFailures() {
        return ignoreFailures;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setIgnoreFailures(boolean ignoreFailures) {
        this.ignoreFailures = ignoreFailures;
    }

    private TestExceptionFormatter getExceptionFormatter(TestLogging testLogging) {
        switch (testLogging.getExceptionFormat()) {
            case SHORT:
                return new ShortExceptionFormatter(testLogging);
            case FULL:
                return new FullExceptionFormatter(testLogging);
            default:
                throw new AssertionError();
        }
    }

    /**
     * Adds a closure to be notified when output from the test received. A {@link TestDescriptor} and {@link TestOutputEvent} instance are
     * passed to the closure as a parameter.
     *
     * <pre class='autoTestedWithDeprecations'>
     * apply plugin: 'java'
     *
     * test {
     *    onOutput { descriptor, event -&gt;
     *        if (event.destination == TestOutputEvent.Destination.StdErr) {
     *            logger.error("Test: " + descriptor + ", error: " + event.message)
     *        }
     *    }
     * }
     * </pre>
     *
     * @param closure The closure to call.
     * @deprecated Replace with {@link #addTestOutputListener(TestOutputListener)} and a {@link TestOutputListener}.
     * @since 4.4
     */
    @Deprecated
    public void onOutput(Closure closure) {
        DeprecationLogger.deprecateMethod(AbstractTestTask.class, "onOutput(Closure)").replaceWith("addTestOutputListener(TestOutputListener)")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "deprecated_test_methods")
            .nagUser();
        addDispatchAsTestOutputListener("onOutput", closure);
    }

    /**
     * <p>Adds a closure to be notified before a test suite is executed. A {@link TestDescriptor} instance is passed to the closure as a parameter.</p>
     *
     * <p>This method is also called before any test suites are executed. The provided descriptor will have a null parent suite.</p>
     *
     * @param closure The closure to call.
     * @deprecated Replace with {@link #addTestListener(TestListener)} and a {@link TestListener}.
     * @since 4.4
     */
    @Deprecated
    public void beforeSuite(Closure closure) {
        DeprecationLogger.deprecateMethod(AbstractTestTask.class, "beforeSuite(Closure)").replaceWith("addTestListener(TestListener)")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "deprecated_test_methods")
            .nagUser();
        addDispatchAsTestListener("beforeSuite", closure);
    }

    /**
     * <p>Adds a closure to be notified after a test suite has executed. A {@link TestDescriptor} and {@link TestResult} instance are passed to the closure as a
     * parameter.</p>
     *
     * <p>This method is also called after all test suites are executed. The provided descriptor will have a null parent suite.</p>
     *
     * @param closure The closure to call.
     * @deprecated Replace with {@link #addTestListener(TestListener)} and a {@link TestListener}.
     * @since 4.4
     */
    @Deprecated
    public void afterSuite(Closure closure) {
        DeprecationLogger.deprecateMethod(AbstractTestTask.class, "afterSuite(Closure)").replaceWith("addTestListener(TestListener)")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "deprecated_test_methods")
            .nagUser();
        addDispatchAsTestListener("afterSuite", closure);
    }

    /**
     * Adds a closure to be notified before a test is executed. A {@link TestDescriptor} instance is passed to the closure as a parameter.
     *
     * @param closure The closure to call.
     * @deprecated Replace with {@link #addTestListener(TestListener)} and a {@link TestListener}.
     * @since 4.4
     */
    @Deprecated
    public void beforeTest(Closure closure) {
        DeprecationLogger.deprecateMethod(AbstractTestTask.class, "beforeTest(Closure)").replaceWith("addTestListener(TestListener)")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "deprecated_test_methods")
            .nagUser();
        addDispatchAsTestListener("beforeTest", closure);
    }

    /**
     * Adds a closure to be notified after a test has executed. A {@link TestDescriptor} and {@link TestResult} instance are passed to the closure as a parameter.
     *
     * @param closure The closure to call.
     * @deprecated Replace with {@link #addTestListener(TestListener)} and a {@link TestListener}.
     * @since 4.4
     */
    @Deprecated
    public void afterTest(Closure closure) {
        DeprecationLogger.deprecateMethod(AbstractTestTask.class, "afterTest(Closure)").replaceWith("addTestListener(TestListener)")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "deprecated_test_methods")
            .nagUser();
        addDispatchAsTestListener("afterTest", closure);
    }

    /**
     * Allows to set options related to which test events are logged to the console, and on which detail level. For example, to show more information about exceptions use:
     *
     * <pre class='autoTested'>
     * apply plugin: 'java'
     *
     * test.testLogging {
     *     exceptionFormat = "full"
     * }
     * </pre>
     *
     * For further information see {@link TestLoggingContainer}.
     *
     * @return this
     * @since 4.4
     */
    @Nested
    public TestLoggingContainer getTestLogging() {
        return testLogging;
    }

    /**
     * Allows configuring the logging of the test execution, for example log eagerly the standard output, etc.
     *
     * <pre class='autoTested'>
     * apply plugin: 'java'
     *
     * // makes the standard streams (err and out) visible at console when running tests
     * test.testLogging {
     *    showStandardStreams = true
     * }
     * </pre>
     *
     * @param closure configure closure
     * @since 4.4
     */
    public void testLogging(@DelegatesTo(TestLoggingContainer.class) Closure closure) {
        ConfigureUtil.configure(closure, testLogging);
    }

    /**
     * Allows configuring the logging of the test execution, for example log eagerly the standard output, etc.
     *
     * <pre class='autoTested'>
     * apply plugin: 'java'
     *
     * // makes the standard streams (err and out) visible at console when running tests
     * test.testLogging {
     *    showStandardStreams = true
     * }
     * </pre>
     *
     * @param action configure action
     * @since 4.4
     */
    public void testLogging(Action<? super TestLoggingContainer> action) {
        action.execute(testLogging);
    }

    /**
     * Execute tests.
     *
     * @since 4.4
     */
    @TaskAction
    public void executeTests() {
        LogLevel currentLevel = determineCurrentLogLevel();
        TestLogging levelLogging = getTestLogging().get(currentLevel);
        TestExceptionFormatter exceptionFormatter = getExceptionFormatter(levelLogging);
        TestEventLogger eventLogger = new TestEventLogger(getTextOutputFactory(), currentLevel, levelLogging, exceptionFormatter);
        addTestListener(eventLogger);
        addTestOutputListener(eventLogger);

        TestExecutionSpec executionSpec = createTestExecutionSpec();

        final File binaryResultsDir = getBinaryResultsDirectory().getAsFile().get();
        FileSystemOperations fs = getFileSystemOperations();
        fs.delete(spec -> spec.delete(binaryResultsDir));

        try {
            Files.createDirectories(binaryResultsDir.toPath());
        } catch (IOException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }

        // Log number of completed, skipped, and failed tests to console, and update live as count changes
        TestCountLogger testCountLogger = new TestCountLogger(getProgressLoggerFactory());
        addTestListener(testCountLogger);

        // Adapt all listeners registered with addTestListener() and addTestOutputListener() to TestListenerInternal
        ListenerBroadcast<@NonNull TestListenerInternal> testListenerInternalBroadcaster = getListenerManager().createAnonymousBroadcaster(TestListenerInternal.class);
        testListenerInternalBroadcaster.add(new TestListenerAdapter(testListenerSubscriptions.get().getSource(), testOutputListenerSubscriptions.get().getSource(), testMetadataListenerSubscriptions.get().getSource()));

        // Log to the console which tests are currently executing, and update live as current tests change
        ProgressLogger parentProgressLogger = getProgressLoggerFactory().newOperation(AbstractTestTask.class);
        parentProgressLogger.setDescription("Test Execution");
        parentProgressLogger.started();
        TestWorkerProgressListener testWorkerProgressListener = new TestWorkerProgressListener(getProgressLoggerFactory(), parentProgressLogger);
        testListenerInternalBroadcaster.add(testWorkerProgressListener);

        TestReportGenerator reportGenerator = createReportGenerator();
        try (TestEventReporterAsListener reporterAsListener = new TestEventReporterAsListener(descriptor -> ((TestEventReporterFactoryInternal) getTestEventReporterFactory()).createInternalTestEventReporter(
            ignored -> descriptor,
            getBinaryResultsDirectory().get(),
            reportGenerator,
            testListenerInternalBroadcaster,
            getReportEntrySkipLevels(),
            false
        ))) {
            TestExecuter<TestExecutionSpec> testExecuter = Cast.uncheckedNonnullCast(createTestExecuter());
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
                testListenerSubscriptions.removeAllListeners();
                testOutputListenerSubscriptions.removeAllListeners();
                testListenerInternalBroadcaster.removeAll();
            }

            maybeEmitFailureFromResults(testCountLogger);
        }
    }

    @Nullable
    private TestReportGenerator createReportGenerator() {
        List<TestReportGenerator> reportGenerators = new ArrayList<>();

        DirectoryReport html = reports.getHtml();
        File outputLocation = html.getOutputLocation().get().getAsFile();
        if (html.getRequired().get()) {
            DefaultCustomHtmlReportEntries entries = (DefaultCustomHtmlReportEntries) reports.getCustomHtmlReportEntries();
            if (testReporter != null) {
                if (!entries.isEmpty()) {
                    IllegalStateException failure = new IllegalStateException(
                        "Cannot add custom entries to the HTML test report of " + this + ", as it uses a custom TestReporter."
                    );
                    throw CustomEntryProblems.createFailure(
                        getServices().get(Problems.class),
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
                    getServices().get(SerializableTestResult.Codec.class)
                ));
            } else {
                List<IsolatedCustomEntry> customEntries = entries.isolate();
                reportGenerators.add(getObjectFactory().newInstance(GenericHtmlTestReportGenerator.class, outputLocation.toPath(), customEntries));
            }
        } else {
            getLogger().info("Test report disabled, omitting generation of the HTML test report.");
        }

        JUnitXmlReport junitXml = reports.getJunitXml();
        if (junitXml.getRequired().get()) {
            JUnitXmlResultOptions xmlResultOptions = new JUnitXmlResultOptions(
                junitXml.isOutputPerTestCase(),
                junitXml.getMergeReruns().get(),
                junitXml.getIncludeSystemOutLog().get(),
                junitXml.getIncludeSystemErrLog().get()
            );
            reportGenerators.add(getObjectFactory().newInstance(JunitXmlTestReportGenerator.class, junitXml.getOutputLocation().get().getAsFile().toPath(), xmlResultOptions));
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
     *
     * @param testCountLogger the collected test result counts
     */
    private void maybeEmitFailureFromResults(TestCountLogger testCountLogger) {
        TestWorkerFailureException workerFailure = testCountLogger.getWorkerFailure();
        if (workerFailure != null) {
            throw workerFailure;
        }

        if (testCountLogger.hadFailures()) {
            if (getIgnoreFailures()) {
                return;
            }
            throw new MarkedVerificationException("There were failing tests.");
        }

        if (testCountLogger.getTotalTests() == 0) {
            // No tests were executed, the following rules apply:
            // - If there are no filters, and no tests or test suites were discovered, fail
            // - If there are no filters, and test suites were discovered but none of them ran a test, warn
            // - If there are filters and the task is configured to fail when no tests match the filters, throw an exception
            // - Otherwise, this is fine - the task should succeed with no warnings or errors
            if (testsAreNotFiltered()) {
                if (getFailOnNoDiscoveredTests().get()) {
                    if (testCountLogger.getTotalDiscoveredItems() == 0) {
                        throw new GradleException("There are test sources present and no filters are applied, but the test task did not discover any tests to execute. This is likely due to a misconfiguration. Please check your test configuration. If this is not a misconfiguration, this error can be disabled by setting the 'failOnNoDiscoveredTests' property to false.");
                    } else {
                        getLogger().warn(createNoExecutedTestsWarningMessage(testCountLogger.getDiscoveredSuiteNames()));
                    }
                }
            } else if (shouldFailOnNoMatchingTests()) {
                throw new GradleException(createNoMatchingTestErrorMessage());
            }
        }
    }

    private String createNoExecutedTestsWarningMessage(Set<String> suiteNames) {
        int suiteCount = suiteNames.size();
        String listedNames = suiteNames.stream().sorted().limit(MAX_SUITE_NAMES_IN_WARNING).collect(Collectors.joining(", "));
        if (suiteCount > MAX_SUITE_NAMES_IN_WARNING) {
            listedNames += ", ...";
        }
        return "Test task '" + getPath() + "' discovered " + suiteCount + (suiteCount == 1 ? " test suite" : " test suites")
            + " (" + listedNames + ") but executed no tests. This may indicate a misconfiguration. "
            + "If this is expected, this warning can be disabled by setting the 'failOnNoDiscoveredTests' property to false.";
    }

    private boolean shouldFailOnNoMatchingTests() {
        return patternFiltersSpecified() && filter.isFailOnNoMatchingTests();
    }

    boolean testsAreNotFiltered() {
        return !patternFiltersSpecified();
    }

    private boolean patternFiltersSpecified() {
        return !filter.getIncludePatterns().isEmpty()
            || !filter.getCommandLineIncludePatterns().isEmpty()
            || !filter.getExcludePatterns().isEmpty();
    }

    private String createNoMatchingTestErrorMessage() {
        return "No tests found for given includes: "
            + Joiner.on(' ').join(getNoMatchingTestErrorReasons());
    }

    /**
     * Returns the reasons for no matching test error.
     *
     * @since 4.5
     */
    @Internal
    protected List<String> getNoMatchingTestErrorReasons() {
        List<String> reasons = new ArrayList<String>();
        if (!getFilter().getIncludePatterns().isEmpty()) {
            reasons.add(getFilter().getIncludePatterns() + "(filter.includeTestsMatching)");
        }
        if (!filter.getCommandLineIncludePatterns().isEmpty()) {
            reasons.add(filter.getCommandLineIncludePatterns() + "(--tests filter)");
        }
        return reasons;
    }

    /**
     * Sets the test name patterns to be included in execution.
     * Classes or method names are supported, wildcard '*' is supported.
     * For more information see the user guide chapter on testing.
     *
     * For more information on supported patterns see {@link TestFilter}
     * @since 4.5
     */
    @Option(option = "tests", description = "Sets test class or method name to be included (in addition to the test task filters), '*' is supported.")
    public AbstractTestTask setTestNameIncludePatterns(List<String> testNamePattern) {
        filter.setCommandLineIncludePatterns(testNamePattern);
        return this;
    }

    @Internal
    boolean getFailFast() {
        return failFast;
    }

    void setFailFast(boolean failFast) {
        this.failFast = failFast;
    }

    /**
     * The reports that this task potentially produces.
     *
     * @return The reports that this task potentially produces
     */
    @Override
    @Nested
    public TestTaskReports getReports() {
        return reports;
    }

    /**
     * Configures the reports that this task potentially produces.
     *
     * @param closure The configuration
     * @return The reports that this task potentially produces
     */
    @Override
    public TestTaskReports reports(Closure closure) {
        return reports(new ClosureBackedAction<TestTaskReports>(closure));
    }

    /**
     * Configures the reports that this task potentially produces.
     *
     * @param configureAction The configuration
     * @return The reports that this task potentially produces
     */
    @Override
    public TestTaskReports reports(Action<? super TestTaskReports> configureAction) {
        configureAction.execute(reports);
        return reports;
    }

    /**
     * Allows filtering tests for execution.
     *
     * @return filter object
     * @since 4.5
     */
    @Nested
    public TestFilter getFilter() {
        return filter;
    }

    /**
     * Whether the task should fail if test sources are present, but no tests are discovered during test execution.  Defaults to true.
     * <p>
     * When true, the task also logs a warning if test suites are discovered, but none of them execute a test.
     * This can happen when every discovered suite registers its tests dynamically and registers none,
     * for example a JUnit Jupiter {@code @TestFactory} that returns an empty stream.
     * Setting this property to false disables both the failure and the warning.
     *
     * @since 9.0.0
     */
    @Input
    abstract public Property<Boolean> getFailOnNoDiscoveredTests();

    /**
     * Internal {@link TestReportGenerator} implementation that wires results to the provided {@link TestReporter}.
     */
    @NullMarked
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
