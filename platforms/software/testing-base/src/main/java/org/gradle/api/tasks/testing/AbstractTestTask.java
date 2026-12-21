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

import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.internal.ConventionTask;
import org.gradle.api.internal.tasks.testing.DefaultLazyTestTaskReports;
import org.gradle.api.internal.tasks.testing.TestExecuter;
import org.gradle.api.internal.tasks.testing.TestExecutionSpec;
import org.gradle.api.internal.tasks.testing.TestTaskReportsAdapter;
import org.gradle.api.internal.tasks.testing.TestTaskSharedState;
import org.gradle.api.internal.tasks.testing.TestTaskWork;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.internal.tasks.testing.logging.DefaultLazyTestLoggingContainer;
import org.gradle.api.internal.tasks.testing.logging.TestLoggingContainerAdapter;
import org.gradle.api.internal.tasks.testing.report.TestReporter;
import org.gradle.api.invocation.Gradle;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.reporting.Reporting;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.VerificationTask;
import org.gradle.api.tasks.options.Option;
import org.gradle.api.tasks.testing.logging.TestLoggingContainer;
import org.gradle.internal.Describables;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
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
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.util.List;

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

    private final DefaultTestFilter filter;
    private org.gradle.api.tasks.testing.reports.v2.@Nullable TestTaskReports lazyReports;
    private transient @Nullable TestTaskReports reports;
    private org.gradle.api.tasks.testing.logging.v2.@Nullable TestLoggingContainer lazyTestLogging;
    private transient @Nullable TestLoggingContainer testLogging;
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
        sharedState().setTestReporter(testReporter);
    }

    private TestTaskSharedState sharedState() {
        return getOrCreateSharedState(TestTaskSharedState.class, TestTaskSharedState::new);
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
        sharedState().getTestListeners().addListener(listener);
    }

    private void addDispatchAsTestListener(String methodName, Closure closure) {
        sharedState().getTestListeners().addListener(new ClosureBackedMethodInvocationDispatch(methodName, closure));
    }

    /**
     * Registers a output listener with this task. Quicker way of hooking into output events is using the {@link #onOutput(Closure)} method.
     *
     * @param listener The listener to add.
     * @since 4.4
     */
    public void addTestOutputListener(TestOutputListener listener) {
        sharedState().getTestOutputListeners().addListener(listener);
    }

    private void addDispatchAsTestOutputListener(String methodName, Closure closure) {
        sharedState().getTestOutputListeners().addListener(new ClosureBackedMethodInvocationDispatch(methodName, closure));
    }

    /**
     * Registers a metadata listener with this task.
     *
     * @param listener The listener to add.
     * @since 9.4.0
     */
    @Incubating
    public void addTestMetadataListener(TestMetadataListener listener) {
        sharedState().getTestMetadataListeners().addListener(listener);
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
        sharedState().getTestListeners().removeListener(listener);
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
        sharedState().getTestOutputListeners().removeListener(listener);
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
        sharedState().getTestMetadataListeners().removeListener(listener);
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
        if (testLogging == null) {
            if (lazyTestLogging == null) {
                lazyTestLogging = getObjectFactory().newInstance(DefaultLazyTestLoggingContainer.class);
            }
            testLogging = getObjectFactory().newInstance(TestLoggingContainerAdapter.class, lazyTestLogging);
        }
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
        ConfigureUtil.configure(closure, getTestLogging());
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
        action.execute(getTestLogging());
    }

    /**
     * Execute tests.
     *
     * @since 4.4
     */
    @TaskAction
    public void executeTests() {
        new TestTaskWork(
            this,
            getServices(),
            sharedState(),
            ((TestLoggingContainerAdapter) getTestLogging()).lazy(),
            ((TestTaskReportsAdapter) getReports()).lazy(),
            getBinaryResultsDirectory(),
            (DefaultTestFilter) getFilter(),
            getFailFast(),
            getIgnoreFailures(),
            getFailOnNoDiscoveredTests().get(),
            new TestTaskWork.Hooks() {
                @Override
                public TestExecuter<? extends TestExecutionSpec> createTestExecuter() {
                    return AbstractTestTask.this.createTestExecuter();
                }

                @Override
                public TestExecutionSpec createTestExecutionSpec() {
                    return AbstractTestTask.this.createTestExecutionSpec();
                }

                @Override
                public int getReportEntrySkipLevels() {
                    return AbstractTestTask.this.getReportEntrySkipLevels();
                }

                @Override
                public List<String> getNoMatchingTestErrorReasons() {
                    return AbstractTestTask.this.getNoMatchingTestErrorReasons();
                }

                @Override
                public boolean testsAreNotFiltered() {
                    return AbstractTestTask.this.testsAreNotFiltered();
                }
            }
        ).execute();
    }

    boolean testsAreNotFiltered() {
        return !TestTaskWork.patternFiltersSpecified((DefaultTestFilter) getFilter());
    }

    /**
     * Returns the reasons for no matching test error.
     *
     * @since 4.5
     */
    @Internal
    protected List<String> getNoMatchingTestErrorReasons() {
        return TestTaskWork.filterErrorReasons((DefaultTestFilter) getFilter());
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
        ((DefaultTestFilter) getFilter()).setCommandLineIncludePatterns(testNamePattern);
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
        if (reports == null) {
            if (lazyReports == null) {
                lazyReports = getObjectFactory().newInstance(DefaultLazyTestTaskReports.class, Describables.quoted("Task", getIdentityPath()));
                lazyReports.getJunitXml().getRequired().set(true);
                lazyReports.getHtml().getRequired().set(true);
            }
            reports = getObjectFactory().newInstance(TestTaskReportsAdapter.class, lazyReports);
        }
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
        TestTaskReports reports = getReports();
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
     *
     * @since 9.0.0
     */
    @Input
    abstract public Property<Boolean> getFailOnNoDiscoveredTests();
}
