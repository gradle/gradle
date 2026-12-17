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

package org.gradle.api.tasks.testing.v2;

import org.gradle.api.Action;
import org.gradle.api.DefaultTask;
import org.gradle.api.Incubating;
import org.gradle.api.JavaVersion;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.internal.tasks.EagerTaskType;
import org.gradle.api.internal.tasks.testing.JvmTestTaskWork;
import org.gradle.api.internal.tasks.testing.TestExecuter;
import org.gradle.api.internal.tasks.testing.TestExecutionSpec;
import org.gradle.api.internal.tasks.testing.TestFramework;
import org.gradle.api.internal.tasks.testing.TestTaskSharedState;
import org.gradle.api.internal.tasks.testing.TestTaskWork;
import org.gradle.api.internal.tasks.testing.filter.DefaultLazyTestFilter;
import org.gradle.api.internal.tasks.testing.filter.TestFilterAdapter;
import org.gradle.api.internal.tasks.testing.junit.JUnitTestFramework;
import org.gradle.api.internal.tasks.testing.junitplatform.JUnitPlatformTestFramework;
import org.gradle.api.internal.tasks.testing.logging.DefaultTestLoggingContainer;
import org.gradle.api.internal.tasks.testing.testng.TestNGTestFramework;
import org.gradle.api.internal.tasks.testing.DefaultTestTaskReports;
import org.gradle.api.internal.tasks.testing.TestForkOptionsAdapter;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;
import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.api.tasks.testing.TestListener;
import org.gradle.api.tasks.testing.TestMetadataListener;
import org.gradle.api.tasks.testing.TestOutputListener;
import org.gradle.api.tasks.testing.TestTaskReports;
import org.gradle.api.tasks.testing.junit.JUnitOptions;
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions;
import org.gradle.api.tasks.testing.logging.TestLoggingContainer;
import org.gradle.api.tasks.testing.testng.TestNGOptions;
import org.gradle.api.tasks.util.PatternFilterable;
import org.gradle.api.tasks.util.PatternSet;
import org.gradle.api.tasks.util.internal.PatternSetFactory;
import org.gradle.internal.Describables;
import org.gradle.internal.concurrent.CompositeStoppable;
import org.gradle.internal.jvm.DefaultModularitySpec;
import org.gradle.internal.jvm.Jvm;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.JavaDebugOptions;
import org.gradle.process.internal.DefaultJavaDebugOptions;
import org.gradle.process.internal.JavaForkOptionsFactory;
import org.gradle.process.internal.JavaForkOptionsInternal;

import java.nio.charset.Charset;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Executes JUnit (4.x or 5.x) or TestNG tests in one or more separate JVMs.
 *
 * @since 10.0.0
 */
@Incubating
@CacheableTask
@EagerTaskType(org.gradle.api.tasks.testing.Test.class)
public abstract class Test extends DefaultTask {

    private final DefaultLazyTestFilter filter;
    private final TestFilterAdapter eagerFilter;
    private final TestTaskReports reports;
    private final TestLoggingContainer testLogging;
    private final ModularitySpec modularity;
    private final JavaDebugOptions debugOptions;
    private final PatternSet specPatterns;
    private final ConfigurableFileCollection stableClasspath;

    /**
     * Creates a new {@code Test}.
     *
     * @since 10.0.0
     */
    @SuppressWarnings("this-escape")
    public Test() {
        ObjectFactory objects = getServices().get(ObjectFactory.class);
        filter = objects.newInstance(DefaultLazyTestFilter.class);
        eagerFilter = objects.newInstance(TestFilterAdapter.class, filter);
        reports = objects.newInstance(DefaultTestTaskReports.class, Describables.quoted("Task", getIdentityPath()));
        reports.getJunitXml().getRequired().set(true);
        reports.getHtml().getRequired().set(true);
        testLogging = objects.newInstance(DefaultTestLoggingContainer.class);
        modularity = objects.newInstance(DefaultModularitySpec.class);
        debugOptions = objects.newInstance(DefaultJavaDebugOptions.class, objects);
        specPatterns = getServices().get(PatternSetFactory.class).createPatternSet();
        stableClasspath = objects.fileCollection().from((Callable<Object>) this::getClasspath);

        getIgnoreFailures().convention(false);
        getFailFast().convention(false);
        getFailOnNoDiscoveredTests().convention(true);
        getDryRun().convention(false);
        getScanForTestClasses().convention(true);
        getForkEvery().convention(0L);
        getMaxParallelForks().convention(1);
        getEnableAssertions().convention(true);
        getDefaultCharacterEncoding().convention(Charset.defaultCharset().name());
        getEnvironment().convention(getServices().get(ProviderFactory.class).provider(() -> Jvm.getInheritableEnvironmentVariables(System.getenv())));
        getWorkingDirectory().convention(getProject().getLayout().getProjectDirectory());
        getTestFramework().convention(objects.newInstance(JUnitTestFramework.class, eagerFilter, getTemporaryDirFactory(), getDryRun()));

        JavaToolchainService toolchains = getServices().get(JavaToolchainService.class);
        PropertyFactory propertyFactory = getServices().get(PropertyFactory.class);
        getJavaLauncher().convention(getExecutable()
            .map(executable -> TestForkOptionsAdapter.toolchainSpecOf(executable, propertyFactory))
            .flatMap(toolchains::launcherFor)
            .orElse(toolchains.launcherFor(spec -> {})));
        getJavaLauncher().finalizeValueOnRead();
    }

    // Test task state

    /**
     * The directory of the results of the test task, in the internal binary format.
     *
     * @since 10.0.0
     */
    @OutputDirectory
    public abstract DirectoryProperty getBinaryResultsDirectory();

    /**
     * The reports that this task produces.
     *
     * @since 10.0.0
     */
    @Nested
    public TestTaskReports getReports() {
        return reports;
    }

    /**
     * Configures the reports that this task produces.
     *
     * @since 10.0.0
     */
    public void reports(Action<? super TestTaskReports> action) {
        action.execute(reports);
    }

    /**
     * Which test events are logged to the console, and in how much detail.
     *
     * @since 10.0.0
     */
    @Nested
    public TestLoggingContainer getTestLogging() {
        return testLogging;
    }

    /**
     * Configures which test events are logged to the console.
     *
     * @since 10.0.0
     */
    public void testLogging(Action<? super TestLoggingContainer> action) {
        action.execute(testLogging);
    }

    /**
     * Selects the tests to run by their names.
     *
     * @since 10.0.0
     */
    @Nested
    public TestFilter getFilter() {
        return filter;
    }

    /**
     * Configures the selection of the tests to run.
     *
     * @since 10.0.0
     */
    public void filter(Action<? super TestFilter> action) {
        action.execute(filter);
    }

    /**
     * Adds test name patterns to run, in addition to the patterns of the filter.
     *
     * @since 10.0.0
     */
    @Option(option = "tests", description = "Sets test class or method name to be included (in addition to the test task filters), '*' is supported.")
    public void setTestNameIncludePatterns(List<String> testNamePatterns) {
        eagerFilter.setCommandLineIncludePatterns(testNamePatterns);
    }

    /**
     * Whether the build continues when tests fail. Defaults to false.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Boolean> getIgnoreFailures();

    /**
     * Whether the task stops at the first failed test. Defaults to false.
     *
     * @since 10.0.0
     */
    @Internal
    @Option(option = "fail-fast", description = "Stops test execution after the first failed test.")
    public abstract Property<Boolean> getFailFast();

    /**
     * Whether the task fails when there are test sources but no tests. Defaults to true.
     *
     * @since 10.0.0
     */
    @Input
    public abstract Property<Boolean> getFailOnNoDiscoveredTests();

    /**
     * Whether the task skips the tests and reports them as skipped (JUnit) or passed (TestNG). Defaults to false.
     *
     * @since 10.0.0
     */
    @Input
    @Option(option = "test-dry-run", description = "Simulate test execution.")
    public abstract Property<Boolean> getDryRun();

    /**
     * Adds a listener of the test events of this task.
     *
     * @since 10.0.0
     */
    public void addTestListener(TestListener listener) {
        sharedState().getTestListeners().addListener(listener);
    }

    /**
     * Removes a listener that {@link #addTestListener} added.
     *
     * @since 10.0.0
     */
    public void removeTestListener(TestListener listener) {
        sharedState().getTestListeners().removeListener(listener);
    }

    /**
     * Adds a listener of the output of the tests of this task.
     *
     * @since 10.0.0
     */
    public void addTestOutputListener(TestOutputListener listener) {
        sharedState().getTestOutputListeners().addListener(listener);
    }

    /**
     * Removes a listener that {@link #addTestOutputListener} added.
     *
     * @since 10.0.0
     */
    public void removeTestOutputListener(TestOutputListener listener) {
        sharedState().getTestOutputListeners().removeListener(listener);
    }

    /**
     * Adds a listener of the metadata of the tests of this task.
     *
     * @since 10.0.0
     */
    public void addTestMetadataListener(TestMetadataListener listener) {
        sharedState().getTestMetadataListeners().addListener(listener);
    }

    /**
     * Removes a listener that {@link #addTestMetadataListener} added.
     *
     * @since 10.0.0
     */
    public void removeTestMetadataListener(TestMetadataListener listener) {
        sharedState().getTestMetadataListeners().removeListener(listener);
    }

    // JVM test state

    /**
     * The directories of the compiled test classes.
     *
     * @since 10.0.0
     */
    @Internal("tracked via candidateClassFiles")
    public abstract ConfigurableFileCollection getTestClassesDirs();

    /**
     * The directories with test definition files of frameworks that do not use classes.
     *
     * @since 10.0.0
     */
    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getTestDefinitionDirs();

    /**
     * The classpath to run the tests with.
     *
     * @since 10.0.0
     */
    @Internal("tracked via stableClasspath")
    public abstract ConfigurableFileCollection getClasspath();

    /**
     * The ANT style patterns of the class files to include. All files are included when there are no includes.
     *
     * @since 10.0.0
     */
    @Internal("tracked via candidateClassFiles")
    public abstract SetProperty<String> getIncludes();

    /**
     * The ANT style patterns of the class files to exclude.
     *
     * @since 10.0.0
     */
    @Internal("tracked via candidateClassFiles")
    public abstract SetProperty<String> getExcludes();

    /**
     * Adds ANT style patterns to {@link #getIncludes()}.
     *
     * @since 10.0.0
     */
    public void include(String... patterns) {
        getIncludes().addAll(patterns);
    }

    /**
     * Adds a condition for the class files to include.
     *
     * @since 10.0.0
     */
    public void include(Spec<FileTreeElement> spec) {
        specPatterns.include(spec);
    }

    /**
     * Adds ANT style patterns to {@link #getExcludes()}.
     *
     * @since 10.0.0
     */
    public void exclude(String... patterns) {
        getExcludes().addAll(patterns);
    }

    /**
     * Adds a condition for the class files to exclude.
     *
     * @since 10.0.0
     */
    public void exclude(Spec<FileTreeElement> spec) {
        specPatterns.exclude(spec);
    }

    /**
     * The class files that match the includes and excludes, to scan for test classes.
     *
     * @since 10.0.0
     */
    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public FileTree getCandidateClassFiles() {
        return getTestClassesDirs().getAsFileTree().matching(getPatterns());
    }

    private PatternFilterable getPatterns() {
        PatternSet patterns = getServices().get(PatternSetFactory.class).createPatternSet();
        patterns.copyFrom(specPatterns);
        patterns.include(getIncludes().get());
        patterns.exclude(getExcludes().get());
        return patterns;
    }

    /**
     * Whether the class files are scanned for test classes. When false, all candidate class files are run. Defaults to true.
     *
     * @since 10.0.0
     */
    @Input
    public abstract Property<Boolean> getScanForTestClasses();

    /**
     * The maximum number of test classes to run in one test process, 0 for no maximum. Defaults to 0.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Long> getForkEvery();

    /**
     * The maximum number of test processes that run in parallel. Defaults to 1.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Integer> getMaxParallelForks();

    /**
     * The test framework. Set it with {@link #useJUnit()}, {@link #useJUnitPlatform()} or {@link #useTestNG()}.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract Property<TestFramework> getTestFramework();

    /**
     * The options of the test framework.
     *
     * @since 10.0.0
     */
    @Nested
    public TestFrameworkOptions getOptions() {
        return getTestFramework().get().getOptions();
    }

    /**
     * Runs the tests with JUnit 4.
     *
     * @since 10.0.0
     */
    public void useJUnit() {
        useTestFramework(getServices().get(ObjectFactory.class).newInstance(JUnitTestFramework.class, eagerFilter, getTemporaryDirFactory(), getDryRun()));
    }

    /**
     * Runs the tests with JUnit 4 and configures its options.
     *
     * @since 10.0.0
     */
    public void useJUnit(Action<? super JUnitOptions> action) {
        useJUnit();
        action.execute((JUnitOptions) getOptions());
    }

    /**
     * Runs the tests with the JUnit Platform.
     *
     * @since 10.0.0
     */
    public void useJUnitPlatform() {
        useTestFramework(getServices().get(ObjectFactory.class).newInstance(JUnitPlatformTestFramework.class, eagerFilter, getDryRun()));
    }

    /**
     * Runs the tests with the JUnit Platform and configures its options.
     *
     * @since 10.0.0
     */
    public void useJUnitPlatform(Action<? super JUnitPlatformOptions> action) {
        useJUnitPlatform();
        action.execute((JUnitPlatformOptions) getOptions());
    }

    /**
     * Runs the tests with TestNG.
     *
     * @since 10.0.0
     */
    public void useTestNG() {
        useTestFramework(getServices().get(ObjectFactory.class).newInstance(TestNGTestFramework.class, eagerFilter, getTemporaryDirFactory(), getDryRun(), reports.getHtml()));
    }

    /**
     * Runs the tests with TestNG and configures its options.
     *
     * @since 10.0.0
     */
    public void useTestNG(Action<? super TestNGOptions> action) {
        useTestNG();
        action.execute((TestNGOptions) getOptions());
    }

    // Keeps the options when the framework does not change
    private void useTestFramework(TestFramework testFramework) {
        if (getTestFramework().get().getClass() != testFramework.getClass()) {
            getTestFramework().set(testFramework);
        }
    }

    /**
     * The module path handling of this task.
     *
     * @since 10.0.0
     */
    @Nested
    public ModularitySpec getModularity() {
        return modularity;
    }

    /**
     * The Java launcher that runs the tests.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract Property<JavaLauncher> getJavaLauncher();

    // JVM process options

    /**
     * The working directory of the test processes. Defaults to the project directory.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract DirectoryProperty getWorkingDirectory();

    /**
     * The Java executable. Prefer {@link #getJavaLauncher()}.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getExecutable();

    /**
     * The environment variables of the test processes. Defaults to the environment of the Gradle process.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract MapProperty<String, Object> getEnvironment();

    /**
     * The system properties of the test processes.
     *
     * @since 10.0.0
     */
    @Input
    public abstract MapProperty<String, Object> getSystemProperties();

    /**
     * The default character encoding of the test processes. Defaults to the default encoding of the Gradle process.
     *
     * @since 10.0.0
     */
    @Optional
    @Input
    public abstract Property<String> getDefaultCharacterEncoding();

    /**
     * The minimum heap size of the test processes.
     *
     * @since 10.0.0
     */
    @Optional
    @Input
    public abstract Property<String> getMinHeapSize();

    /**
     * The maximum heap size of the test processes.
     *
     * @since 10.0.0
     */
    @Optional
    @Input
    public abstract Property<String> getMaxHeapSize();

    /**
     * Extra JVM arguments of the test processes.
     *
     * @since 10.0.0
     */
    @Optional
    @Input
    public abstract ListProperty<String> getJvmArgs();

    /**
     * Providers of extra JVM arguments of the test processes.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract ListProperty<CommandLineArgumentProvider> getJvmArgumentProviders();

    /**
     * The bootstrap classpath of the test processes.
     *
     * @since 10.0.0
     */
    @Classpath
    public abstract ConfigurableFileCollection getBootstrapClasspath();

    /**
     * Whether assertions are enabled in the test processes. Defaults to true.
     *
     * @since 10.0.0
     */
    @Input
    public abstract Property<Boolean> getEnableAssertions();

    /**
     * Whether the test process is started for debugging. Same as {@code debugOptions.enabled}.
     *
     * @since 10.0.0
     */
    @Input
    @Option(option = "debug-jvm", description = "Enable debugging for the test process. The process is started suspended and listening on port 5005.")
    public Property<Boolean> getDebug() {
        return debugOptions.getEnabled();
    }

    /**
     * The debug options of the test processes.
     *
     * @since 10.0.0
     */
    @Nested
    public JavaDebugOptions getDebugOptions() {
        return debugOptions;
    }

    // Execution

    @Classpath
    FileCollection getStableClasspath() {
        return stableClasspath;
    }

    @Input
    JavaVersion getJavaVersion() {
        return JavaVersion.toVersion(getJavaLauncher().get().getMetadata().getLanguageVersion().asInt());
    }

    private TestTaskSharedState sharedState() {
        return getOrCreateSharedState(TestTaskSharedState.class, TestTaskSharedState::new);
    }

    /**
     * Runs the tests.
     *
     * @since 10.0.0
     */
    @TaskAction
    public void executeTests() {
        JvmTestTaskWork.checkJavaVersion(getJavaVersion());
        if (getDebug().get()) {
            getLogger().info("Running tests for remote debugging.");
        }
        boolean debug = getDebug().get();
        TestFramework testFramework = getTestFramework().get();
        JvmTestTaskWork jvmWork = new JvmTestTaskWork(
            this,
            getServices(),
            testFramework,
            getStableClasspath(),
            getTestClassesDirs(),
            getCandidateClassFiles(),
            getTestDefinitionDirs(),
            getIncludes().get(),
            getExcludes().get(),
            getScanForTestClasses().get(),
            debug ? 0 : getForkEvery().get(),
            debug ? 1 : getMaxParallelForks().get(),
            modularity,
            getBinaryResultsDirectory()
        );
        TestTaskSharedState state = sharedState();
        try {
            new TestTaskWork(
                this,
                getServices(),
                state,
                testLogging,
                reports,
                getBinaryResultsDirectory(),
                eagerFilter,
                getFailFast().get(),
                getIgnoreFailures().get(),
                getFailOnNoDiscoveredTests().get(),
                new TestTaskWork.Hooks() {
                    @Override
                    public TestExecuter<? extends TestExecutionSpec> createTestExecuter() {
                        TestExecuter<?> custom = state.getTestExecuter();
                        return custom != null ? custom : JvmTestTaskWork.createDefaultTestExecuter(getServices(), eagerFilter);
                    }

                    @Override
                    public TestExecutionSpec createTestExecutionSpec() {
                        JvmTestTaskWork.validateExecutableMatchesToolchain(getJavaLauncher().get(), getExecutable().getOrNull());
                        JavaForkOptionsInternal forkOptions = getServices().get(JavaForkOptionsFactory.class).newJavaForkOptions();
                        TestForkOptionsAdapter.copyTo(Test.this, forkOptions);
                        forkOptions.setExecutable(getJavaLauncher().get().getExecutablePath().toString());
                        return jvmWork.createSpec(forkOptions);
                    }

                    @Override
                    public int getReportEntrySkipLevels() {
                        // Add 1 for the workers, plus any additional levels required by the test framework
                        return 1 + testFramework.getAdditionalReportEntrySkipLevels();
                    }

                    @Override
                    public List<String> getNoMatchingTestErrorReasons() {
                        return JvmTestTaskWork.noMatchingTestErrorReasons(getIncludes().get(), getExcludes().get(), eagerFilter);
                    }

                    @Override
                    public boolean testsAreNotFiltered() {
                        return !TestTaskWork.patternFiltersSpecified(eagerFilter) && JvmTestTaskWork.noCategoryOrTagOrGroupSpecified(testFramework.getOptions());
                    }
                }
            ).execute();
        } finally {
            CompositeStoppable.stoppable(testFramework).stop();
        }
    }
}
