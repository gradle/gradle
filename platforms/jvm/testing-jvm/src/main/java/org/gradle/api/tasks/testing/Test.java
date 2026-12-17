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

package org.gradle.api.tasks.testing;

import org.gradle.api.internal.tasks.LazyTaskType;
import org.gradle.api.internal.tasks.TaskViews;
import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.internal.file.FileResolver;
import org.gradle.api.internal.tasks.testing.JvmTestTaskWork;
import org.gradle.api.internal.tasks.testing.TestForkOptionsAdapter;
import org.gradle.api.internal.tasks.testing.TestTaskReportsAdapter;
import org.gradle.api.internal.tasks.testing.TestTaskSharedState;
import org.gradle.api.internal.tasks.testing.logging.TestLoggingContainerAdapter;
import org.gradle.api.internal.tasks.testing.filter.DefaultLazyTestFilter;
import org.gradle.api.internal.tasks.testing.filter.TestFilterAdapter;
import org.gradle.api.specs.Specs;
import org.gradle.api.tasks.testing.logging.TestLoggingContainer;
import org.gradle.process.internal.DefaultJavaForkOptions;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Lists;
import java.util.Arrays;
import java.util.LinkedHashMap;
import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.JavaVersion;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.internal.classpath.ModuleRegistry;
import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.internal.tasks.testing.JvmTestExecutionSpec;
import org.gradle.api.internal.tasks.testing.TestExecuter;
import org.gradle.api.internal.tasks.testing.TestFramework;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;
import org.gradle.api.tasks.testing.junit.JUnitOptions;
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions;
import org.gradle.api.tasks.testing.testng.TestNGOptions;
import org.gradle.api.tasks.util.PatternFilterable;
import org.gradle.api.tasks.util.internal.PatternSetFactory;
import org.gradle.internal.Actions;
import org.gradle.internal.Cast;
import org.gradle.internal.actor.ActorFactory;
import org.gradle.internal.concurrent.CompositeStoppable;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.jvm.JavaModuleDetector;
import org.gradle.internal.scan.UsedByScanPlugin;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.JavaDebugOptions;
import org.gradle.process.JavaForkOptions;
import org.gradle.process.ProcessForkOptions;
import org.gradle.process.internal.JavaForkOptionsFactory;
import org.gradle.process.internal.worker.WorkerProcessFactory;
import org.gradle.util.internal.ConfigureUtil;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import static org.gradle.util.internal.ConfigureUtil.configureUsing;

/**
 * Executes JUnit (3.8.x, 4.x or 5.x) or TestNG tests. Test are always run in (one or more) separate JVMs.
 *
 * <p>
 * The sample below shows various configuration options.
 *
 * <pre class='autoTested'>
 * plugins {
 *     id("java-library") // adds 'test' task
 * }
 *
 * test {
 *   // discover and execute JUnit4-based tests
 *   useJUnit()
 *
 *   // discover and execute TestNG-based tests
 *   useTestNG()
 *
 *   // discover and execute JUnit Platform-based tests
 *   useJUnitPlatform()
 *
 *   // set a system property for the test JVM(s)
 *   systemProperty 'some.prop', 'value'
 *
 *   // explicitly include or exclude tests
 *   include 'org/foo/**'
 *   exclude 'org/boo/**'
 *
 *   // show standard out and standard error of the test JVM(s) on the console
 *   testLogging.showStandardStreams = true
 *
 *   // set heap size for the test JVM(s)
 *   minHeapSize = "128m"
 *   maxHeapSize = "512m"
 *
 *   // set JVM arguments for the test JVM(s)
 *   jvmArgs('-XX:MaxPermSize=256m')
 *
 *   // listen to events in the test execution lifecycle
 *   addTestListener(new TestListener() {
 *      void beforeTest(TestDescriptor descriptor) {
 *          logger.lifecycle("Running test: " + descriptor)
 *      }
 *   })
 *
 *   // fail the 'test' task on the first test failure
 *   failFast = true
 *
 *   // skip an actual test execution
 *   dryRun = true
 *
 *   // listen to standard out and standard error of the test JVM(s)
 *   addTestOutputListener { descriptor, event -&gt;
 *      logger.lifecycle("Test: " + descriptor + " produced standard out/err: " + event.message )
 *   }
 * }
 * </pre>
 * <p>
 * The test process can be started in debug mode (see {@link #getDebug()}) in an ad-hoc manner by supplying the `--debug-jvm` switch when invoking the build.
 * <pre>
 * gradle someTestTask --debug-jvm
 * </pre>
 * @since 0.7
 */
@NullMarked
@CacheableTask
@LazyTaskType(org.gradle.api.tasks.testing.v2.Test.class)
public abstract class Test extends AbstractTestTask implements JavaForkOptions, PatternFilterable {
    private transient org.gradle.api.tasks.testing.v2.@Nullable Test lazyTask;
    private transient @Nullable TestFilterAdapter filterAdapter;
    private transient @Nullable FileCollection stableClasspath;
    private transient @Nullable TestTaskReports reportsAdapter;
    private transient @Nullable TestLoggingContainer testLoggingAdapter;

    /**
     * Creates a new {@code Test}.
     *
     * @since 0.8
     */
    @SuppressWarnings("this-escape")
    public Test() {
        lazyTask();
    }

    private org.gradle.api.tasks.testing.v2.Test lazyTask() {
        if (lazyTask == null) {
            lazyTask = TaskViews.viewAs(this, org.gradle.api.tasks.testing.v2.Test.class);
        }
        return lazyTask;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Internal
    public DirectoryProperty getWorkingDirectory() {
        return lazyTask().getWorkingDirectory();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Internal
    @NotToBeReplacedByLazyProperty(because = "Bridge for backward compatibility, use getWorkingDirectory() instead", willBeDeprecated = true)
    public File getWorkingDir() {
        return lazyTask().getWorkingDirectory().getAsFile().get();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setWorkingDir(File dir) {
        TestForkOptionsAdapter.workingDir(lazyTask(), dir, getFileResolver());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setWorkingDir(Object dir) {
        TestForkOptionsAdapter.workingDir(lazyTask(), dir, getFileResolver());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test workingDir(Object dir) {
        TestForkOptionsAdapter.workingDir(lazyTask(), dir, getFileResolver());
        return this;
    }

    /**
     * Returns the version of Java used to run the tests based on the {@link JavaLauncher} specified by {@link #getJavaLauncher()},
     * or the executable specified by {@link #getExecutable()} if the {@code JavaLauncher} is not present.
     *
     * @since 3.3
     */
    @Input
    @ToBeReplacedByLazyProperty
    public JavaVersion getJavaVersion() {
        return JavaVersion.toVersion(getJavaLauncher().get().getMetadata().getLanguageVersion().asInt());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Internal
    @ToBeReplacedByLazyProperty
    public String getExecutable() {
        return lazyTask().getExecutable().getOrNull();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test executable(Object executable) {
        TestForkOptionsAdapter.executable(lazyTask(), executable);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setExecutable(String executable) {
        TestForkOptionsAdapter.executable(lazyTask(), executable);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setExecutable(Object executable) {
        TestForkOptionsAdapter.executable(lazyTask(), executable);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    public Map<String, @Nullable Object> getSystemProperties() {
        return EagerViews.get(lazyTask().getSystemProperties());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setSystemProperties(Map<String, ? extends @Nullable Object> properties) {
        Map<String, ?> copy = new LinkedHashMap<>(properties);
        lazyTask().getSystemProperties().empty();
        TestForkOptionsAdapter.systemProperties(lazyTask(), copy);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test systemProperties(Map<String, ? extends @Nullable Object> properties) {
        TestForkOptionsAdapter.systemProperties(lazyTask(), properties);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test systemProperty(String name, @Nullable Object value) {
        TestForkOptionsAdapter.systemProperty(lazyTask(), name, value);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    public FileCollection getBootstrapClasspath() {
        return lazyTask().getBootstrapClasspath();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setBootstrapClasspath(FileCollection classpath) {
        lazyTask().getBootstrapClasspath().setFrom(classpath);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test bootstrapClasspath(@Nullable Object... classpath) {
        lazyTask().getBootstrapClasspath().from(classpath);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    @Nullable
    public String getMinHeapSize() {
        return lazyTask().getMinHeapSize().getOrNull();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    @Nullable
    public String getDefaultCharacterEncoding() {
        return lazyTask().getDefaultCharacterEncoding().getOrNull();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setDefaultCharacterEncoding(@Nullable String defaultCharacterEncoding) {
        lazyTask().getDefaultCharacterEncoding().set(defaultCharacterEncoding);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setMinHeapSize(@Nullable String heapSize) {
        lazyTask().getMinHeapSize().set(heapSize);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    @Nullable
    public String getMaxHeapSize() {
        return lazyTask().getMaxHeapSize().getOrNull();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setMaxHeapSize(@Nullable String heapSize) {
        lazyTask().getMaxHeapSize().set(heapSize);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    public List<String> getJvmArgs() {
        return EagerViews.get(lazyTask().getJvmArgs());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    public List<CommandLineArgumentProvider> getJvmArgumentProviders() {
        return EagerViews.get(lazyTask().getJvmArgumentProviders());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setJvmArgs(List<String> arguments) {
        TestForkOptionsAdapter.setJvmArgs(lazyTask(), arguments == null ? null : new ArrayList<>(arguments));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setJvmArgs(Iterable<?> arguments) {
        TestForkOptionsAdapter.setJvmArgs(lazyTask(), arguments == null ? null : Lists.newArrayList(arguments));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test jvmArgs(Iterable<?> arguments) {
        TestForkOptionsAdapter.jvmArgs(lazyTask(), Lists.newArrayList(arguments));
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test jvmArgs(Object... arguments) {
        TestForkOptionsAdapter.jvmArgs(lazyTask(), Arrays.asList(arguments));
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    public boolean getEnableAssertions() {
        return lazyTask().getEnableAssertions().get();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setEnableAssertions(boolean enabled) {
        lazyTask().getEnableAssertions().set(enabled);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    public boolean getDebug() {
        return lazyTask().getDebug().get();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Option(option = "debug-jvm", description = "Enable debugging for the test process. The process is started suspended and listening on port 5005.")
    public void setDebug(boolean enabled) {
        lazyTask().getDebug().set(enabled);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public JavaDebugOptions getDebugOptions() {
        return lazyTask().getDebugOptions();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void debugOptions(Action<JavaDebugOptions> action) {
        action.execute(lazyTask().getDebugOptions());
    }

    /**
     * Enables fail fast behavior causing the task to fail on the first failed test.
     */
    @Option(option = "fail-fast", description = "Stops test execution after the first failed test.")
    @Override
    public void setFailFast(boolean failFast) {
        lazyTask().getFailFast().set(failFast);
    }

    /**
     * Indicates if this task will fail on the first failed test
     *
     * @return whether this task will fail on the first failed test
     */
    @Override
    @ToBeReplacedByLazyProperty
    public boolean getFailFast() {
        return lazyTask().getFailFast().get();
    }

    /**
     * Indicates if this task will skip individual test execution.
     *
     * <p>
     * For JUnit 4 and 5, this will report tests that would have executed as skipped.
     * For TestNG, this will report tests that would have executed as passed.
     * </p>
     *
     * <p>
     * Only versions of TestNG which support native dry-running are supported, i.e. TestNG 6.14 or later.
     * </p>
     *
     * @return property for whether this task will skip individual test execution
     * @since 8.3
     */
    @Incubating
    @Input
    @Option(option = "test-dry-run", description = "Simulate test execution.")
    public Property<Boolean> getDryRun() {
        return lazyTask().getDryRun();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @ToBeReplacedByLazyProperty
    public List<String> getAllJvmArgs() {
        return TestForkOptionsAdapter.allJvmArgs(lazyTask(), getForkOptionsFactory().newJavaForkOptions());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setAllJvmArgs(List<String> arguments) {
        nagSetAllJvmArgs();
        TestForkOptionsAdapter.setAllJvmArgs(lazyTask(), new ArrayList<>(arguments));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setAllJvmArgs(Iterable<?> arguments) {
        nagSetAllJvmArgs();
        TestForkOptionsAdapter.setAllJvmArgs(lazyTask(), Lists.newArrayList(arguments));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Internal
    @ToBeReplacedByLazyProperty
    public Map<String, Object> getEnvironment() {
        return EagerViews.get(lazyTask().getEnvironment());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test environment(Map<String, ?> environmentVariables) {
        getEnvironment().putAll(environmentVariables);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test environment(String name, Object value) {
        getEnvironment().put(name, value);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setEnvironment(Map<String, ?> environmentVariables) {
        EagerViews.set(lazyTask().getEnvironment(), new LinkedHashMap<String, Object>(environmentVariables));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test copyTo(ProcessForkOptions target) {
        target.setWorkingDir(getWorkingDir());
        target.setEnvironment(getEnvironment());
        copyToolchainAsExecutable(target);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test copyTo(JavaForkOptions target) {
        TestForkOptionsAdapter.copyTo(lazyTask(), target);
        copyToolchainAsExecutable(target);
        return this;
    }

    private void copyToolchainAsExecutable(ProcessForkOptions target) {
        String executable = getJavaLauncher().get().getExecutablePath().toString();
        target.setExecutable(executable);
    }

    /**
     * Returns the module path handling of this test task.
     *
     * @since 6.4
     */
    @Nested
    public ModularitySpec getModularity() {
        return lazyTask().getModularity();
    }

    /**
     * {@inheritDoc}
     *
     * @since 4.4
     */
    @Override
    protected JvmTestExecutionSpec createTestExecutionSpec() {
        JvmTestTaskWork.validateExecutableMatchesToolchain(getJavaLauncher().get(), getExecutable());
        JavaForkOptions javaForkOptions = getForkOptionsFactory().newJavaForkOptions();
        copyTo(javaForkOptions);
        return new JvmTestTaskWork(
            this,
            getServices(),
            getTestFramework(),
            getStableClasspath(),
            getTestClassesDirs(),
            getCandidateClassFiles(),
            getTestDefinitionDirs(),
            getIncludes(),
            getExcludes(),
            isScanForTestClasses(),
            getForkEvery(),
            getMaxParallelForks(),
            getModularity(),
            getBinaryResultsDirectory()
        ).createSpec(javaForkOptions);
    }

    @Override
    @TaskAction
    public void executeTests() {
        JvmTestTaskWork.checkJavaVersion(getJavaVersion());
        if (getDebug()) {
            getLogger().info("Running tests for remote debugging.");
        }

        try {
            super.executeTests();
        } finally {
            CompositeStoppable.stoppable(getTestFramework()).stop();
        }
    }

    @Override
    protected TestExecuter<JvmTestExecutionSpec> createTestExecuter() {
        TestExecuter<?> testExecuter = sharedState().getTestExecuter();
        if (testExecuter == null) {
            return JvmTestTaskWork.createDefaultTestExecuter(getServices(), (DefaultTestFilter) getFilter());
        } else {
            return Cast.uncheckedNonnullCast(testExecuter);
        }
    }

    @Override
    protected List<String> getNoMatchingTestErrorReasons() {
        return JvmTestTaskWork.noMatchingTestErrorReasons(getIncludes(), getExcludes(), (DefaultTestFilter) getFilter());
    }

    @Override
    protected int getReportEntrySkipLevels() {
        // Add 1 for the workers, plus any additional levels required by the test framework
        return super.getReportEntrySkipLevels() + 1 + getTestFramework().getAdditionalReportEntrySkipLevels();
    }

    /**
     * Adds include patterns for the files in the test classes directory (e.g. '**&#47;*Test.class')).
     *
     * @see #setIncludes(Iterable)
     */
    @Override
    public Test include(String... includes) {
        lazyTask().getIncludes().addAll(includes);
        return this;
    }

    /**
     * Adds include patterns for the files in the test classes directory (e.g. '**&#47;*Test.class')).
     *
     * @see #setIncludes(Iterable)
     */
    @Override
    public Test include(Iterable<String> includes) {
        lazyTask().getIncludes().addAll(includes);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test include(Spec<FileTreeElement> includeSpec) {
        lazyTask().include(includeSpec);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test include(Closure includeSpec) {
        lazyTask().include(Specs.<FileTreeElement>convertClosureToSpec(includeSpec));
        return this;
    }

    /**
     * Adds exclude patterns for the files in the test classes directory (e.g. '**&#47;*Test.class')).
     *
     * @see #setExcludes(Iterable)
     */
    @Override
    public Test exclude(String... excludes) {
        lazyTask().getExcludes().addAll(excludes);
        return this;
    }

    /**
     * Adds exclude patterns for the files in the test classes directory (e.g. '**&#47;*Test.class')).
     *
     * @see #setExcludes(Iterable)
     */
    @Override
    public Test exclude(Iterable<String> excludes) {
        lazyTask().getExcludes().addAll(excludes);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test exclude(Spec<FileTreeElement> excludeSpec) {
        lazyTask().exclude(excludeSpec);
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test exclude(Closure excludeSpec) {
        lazyTask().exclude(Specs.<FileTreeElement>convertClosureToSpec(excludeSpec));
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Test setTestNameIncludePatterns(List<String> testNamePattern) {
        super.setTestNameIncludePatterns(testNamePattern);
        return this;
    }

    /**
     * Returns the directories for the compiled test sources.
     *
     * @return All test class directories to be used.
     * @since 4.0
     */
    @Internal
    @ToBeReplacedByLazyProperty
    public FileCollection getTestClassesDirs() {
        return lazyTask().getTestClassesDirs();
    }

    /**
     * Returns directories to scan for non-class-based test definition files.
     *
     * @return The directories holding non-class-based test definition files.
     * @since 9.4.0
     */
    @Incubating
    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public ConfigurableFileCollection getTestDefinitionDirs() {
        return lazyTask().getTestDefinitionDirs();
    }

    /**
     * Sets the directories to scan for compiled test sources.
     *
     * Typically, this would be configured to use the output of a source set:
     * <pre class='autoTested'>
     * plugins {
     *     id 'java'
     * }
     *
     * sourceSets {
     *    integrationTest {
     *       compileClasspath += main.output
     *       runtimeClasspath += main.output
     *    }
     * }
     *
     * task integrationTest(type: Test) {
     *     // Runs tests from src/integrationTest
     *     testClassesDirs = sourceSets.integrationTest.output.classesDirs
     *     classpath = sourceSets.integrationTest.runtimeClasspath
     * }
     * </pre>
     *
     * @param testClassesDirs All test class directories to be used.
     * @since 4.0
     */
    public void setTestClassesDirs(FileCollection testClassesDirs) {
        EagerViews.set(lazyTask().getTestClassesDirs(), testClassesDirs);
    }

    /**
     * Returns the include patterns for test execution.
     *
     * @see #include(String...)
     */
    @Override
    @Internal
    @ToBeReplacedByLazyProperty
    public Set<String> getIncludes() {
        return EagerViews.get(lazyTask().getIncludes());
    }

    /**
     * Sets the include patterns for test execution.
     *
     * @param includes The patterns list
     * @see #include(String...)
     */
    @Override
    public Test setIncludes(Iterable<String> includes) {
        lazyTask().getIncludes().set(ImmutableSet.copyOf(includes));
        return this;
    }

    /**
     * Returns the exclude patterns for test execution.
     *
     * @see #exclude(String...)
     */
    @Override
    @Internal
    @ToBeReplacedByLazyProperty
    public Set<String> getExcludes() {
        return EagerViews.get(lazyTask().getExcludes());
    }

    /**
     * Sets the exclude patterns for test execution.
     *
     * @param excludes The patterns list
     * @see #exclude(String...)
     */
    @Override
    public Test setExcludes(Iterable<String> excludes) {
        lazyTask().getExcludes().set(ImmutableSet.copyOf(excludes));
        return this;
    }

    /**
     * Returns the configured {@link TestFramework}.
     *
     * @since 7.3
     */
    @Nested
    public Property<TestFramework> getTestFrameworkProperty() {
        return lazyTask().getTestFramework();
    }

    /**
     * Returns the test framework.
     *
     * @since 0.7
     */
    @Internal
    @ToBeReplacedByLazyProperty(comment = "This will be removed")
    public TestFramework getTestFramework() {
        // TODO: Deprecate and remove this method
        return getTestFrameworkProperty().get();
    }

    /**
     * Do not call this method.
     * @deprecated This will be removed in Gradle 10
     * @since 0.7
     */
    @Deprecated
    public TestFramework testFramework(@Nullable Closure testFrameworkConfigure) {
        DeprecationLogger.deprecateMethod(Test.class, "testFramework(Closure)")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "deprecated_test_methods")
            .nagUser();
        options(testFrameworkConfigure);
        return getTestFramework();
    }

    /**
     * Returns test framework specific options. Make sure to call {@link #useJUnit()}, {@link #useJUnitPlatform()} or {@link #useTestNG()} before using this method.
     *
     * @return The test framework options.
     * @since 0.7
     */
    @Nested
    public TestFrameworkOptions getOptions() {
        return getTestFramework().getOptions();
    }

    /**
     * Configures test framework specific options.
     * <p>
     * When a {@code Test} task is created outside of Test Suites, you should call {@link #useJUnit()}, {@link #useJUnitPlatform()} or {@link #useTestNG()} before using this method.
     * If no test framework has been set, the task will assume JUnit4.
     *
     * @return The test framework options.
     * @since 0.7
     */
    public TestFrameworkOptions options(@DelegatesTo(TestFrameworkOptions.class) Closure testFrameworkConfigure) {
        return ConfigureUtil.configure(testFrameworkConfigure, getOptions());
    }

    /**
     * Configures test framework specific options.
     * <p>
     * When a {@code Test} task is created outside of Test Suites, you should call {@link #useJUnit()}, {@link #useJUnitPlatform()} or {@link #useTestNG()} before using this method.
     * If no test framework has been set, the task will assume JUnit4.
     *
     * @return The test framework options.
     * @since 3.5
     */
    public TestFrameworkOptions options(Action<? super TestFrameworkOptions> testFrameworkConfigure) {
        return Actions.with(getOptions(), testFrameworkConfigure);
    }

    /**
     * Specifies that JUnit4 should be used to discover and execute the tests.
     *
     * @see #useJUnit(Action) Configure JUnit4 specific options.
     * @since 0.7
     */
    public void useJUnit() {
        lazyTask().useJUnit();
    }

    /**
     * Specifies that JUnit4 should be used to discover and execute the tests with additional configuration.
     * <p>
     * The supplied action configures an instance of {@link JUnitOptions JUnit4 specific options}.
     *
     * @param testFrameworkConfigure A closure used to configure JUnit4 options.
     * @since 0.7
     */
    public void useJUnit(@Nullable @DelegatesTo(JUnitOptions.class) Closure testFrameworkConfigure) {
        useJUnit(configureUsing(testFrameworkConfigure));
    }

    /**
     * Specifies that JUnit4 should be used to discover and execute the tests with additional configuration.
     * <p>
     * The supplied action configures an instance of {@link JUnitOptions JUnit4 specific options}.
     *
     * @param testFrameworkConfigure An action used to configure JUnit4 options.
     * @since 3.5
     */
    public void useJUnit(Action<? super JUnitOptions> testFrameworkConfigure) {
        useJUnit();
        applyOptions(JUnitOptions.class, testFrameworkConfigure);
    }

    /**
     * Specifies that JUnit Platform should be used to discover and execute the tests.
     * <p>
     * Use this option if your tests use JUnit Jupiter/JUnit5.
     * <p>
     * JUnit Platform supports multiple test engines, which allows other testing frameworks to be built on top of it.
     * You may need to use this option even if you are not using JUnit directly.
     *
     * @see #useJUnitPlatform(Action) Configure JUnit Platform specific options.
     * @since 4.6
     */
    public void useJUnitPlatform() {
        lazyTask().useJUnitPlatform();
    }

    /**
     * Specifies that JUnit Platform should be used to discover and execute the tests with additional configuration.
     * <p>
     * Use this option if your tests use JUnit Jupiter/JUnit5.
     * <p>
     * JUnit Platform supports multiple test engines, which allows other testing frameworks to be built on top of it.
     * You may need to use this option even if you are not using JUnit directly.
     * <p>
     * The supplied action configures an instance of {@link JUnitPlatformOptions JUnit Platform specific options}.
     *
     * @param testFrameworkConfigure A closure used to configure JUnit platform options.
     * @since 4.6
     */
    public void useJUnitPlatform(Action<? super JUnitPlatformOptions> testFrameworkConfigure) {
        useJUnitPlatform();
        applyOptions(JUnitPlatformOptions.class, testFrameworkConfigure);
    }

    /**
     * Specifies that TestNG should be used to discover and execute the tests.
     *
     * @see #useTestNG(Action) Configure TestNG specific options.
     * @since 0.7
     */
    public void useTestNG() {
        lazyTask().useTestNG();
    }

    /**
     * Specifies that TestNG should be used to discover and execute the tests with additional configuration.
     * <p>
     * The supplied action configures an instance of {@link TestNGOptions TestNG specific options}.
     *
     * @param testFrameworkConfigure A closure used to configure TestNG options.
     * @since 0.7
     */
    public void useTestNG(@DelegatesTo(TestNGOptions.class) Closure testFrameworkConfigure) {
        useTestNG(configureUsing(testFrameworkConfigure));
    }

    /**
     * Specifies that TestNG should be used to discover and execute the tests with additional configuration.
     * <p>
     * The supplied action configures an instance of {@link TestNGOptions TestNG specific options}.
     *
     * @param testFrameworkConfigure An action used to configure TestNG options.
     * @since 3.5
     */
    public void useTestNG(Action<? super TestNGOptions> testFrameworkConfigure) {
        useTestNG();
        applyOptions(TestNGOptions.class, testFrameworkConfigure);
    }

    /**
     * Set the framework, only if it is being changed to a new value.
     *
     * If we are setting a framework to its existing value, no-op so as not to overwrite existing options here.
     * We need to allow this especially for the default test task, so that existing builds that configure options and
     * then call useJunit() don't clear out their options.
     * @since 0.7
     */
    void useTestFramework(TestFramework testFramework) {
        Property<TestFramework> property = getTestFrameworkProperty();
        if (property.get().getClass() == testFramework.getClass()) {
            return;
        }

        property.set(testFramework);
    }

    private <T extends TestFrameworkOptions> void applyOptions(Class<T> optionsClass, Action<? super T> configuration) {
        Actions.with(Cast.cast(optionsClass, getOptions()), configuration);
    }

    /**
     * Returns the classpath to use to execute the tests.
     *
     * @since 6.6
     */
    @Classpath
    protected FileCollection getStableClasspath() {
        if (stableClasspath == null) {
            // Follows the classpath of this type, which a subclass can override
            stableClasspath = getObjectFactory().fileCollection().from((Callable<Object>) this::getClasspath);
        }
        return stableClasspath;
    }

    /**
     * Returns the classpath to use to execute the tests.
     * @since 0.7
     */
    @Internal("captured by stableClasspath")
    @ToBeReplacedByLazyProperty
    public FileCollection getClasspath() {
        return lazyTask().getClasspath();
    }

    /**
     * Sets the classpath.
     *
     * @since 0.8
     */
    public void setClasspath(FileCollection classpath) {
        EagerViews.set(lazyTask().getClasspath(), classpath);
    }

    /**
     * Specifies whether test classes should be detected. When {@code true} the classes which match the include and exclude patterns are scanned for test classes, and any found are executed. When
     * {@code false} the classes which match the include and exclude patterns are executed.
     * @since 0.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    public boolean isScanForTestClasses() {
        return lazyTask().getScanForTestClasses().get();
    }

    /**
     * Sets the scan for test classes.
     *
     * @since 0.7
     */
    public void setScanForTestClasses(boolean scanForTestClasses) {
        lazyTask().getScanForTestClasses().set(scanForTestClasses);
    }

    /**
     * Returns the maximum number of test classes to execute in a forked test process. The forked test process will be restarted when this limit is reached.
     *
     * <p>
     * By default, Gradle automatically uses a separate JVM when executing tests.
     * <ul>
     *  <li>A value of <code>0</code> (no limit) means to reuse the test process for all test classes. This is the default.</li>
     *  <li>A value of <code>1</code> means that a new test process is started for <b>every</b> test class. <b>This is very expensive.</b></li>
     *  <li>A value of <code>N</code> means that a new test process is started after <code>N</code> test classes.</li>
     * </ul>
     * This property can have a large impact on performance due to the cost of stopping and starting each test process. It is unusual for this property to be changed from the default.
     *
     * @return The maximum number of test classes to execute in a test process. Returns 0 when there is no maximum.
     * @since 0.9
     */
    @Internal
    @ToBeReplacedByLazyProperty
    public long getForkEvery() {
        return getDebug() ? 0 : lazyTask().getForkEvery().get();
    }

    /**
     * Sets the maximum number of test classes to execute in a forked test process.
     * <p>
     * By default, Gradle automatically uses a separate JVM when executing tests, so changing this property is usually not necessary.
     * </p>
     *
     * @param forkEvery The maximum number of test classes. Use 0 to specify no maximum.
     * @since 8.1
     */
    public void setForkEvery(long forkEvery) {
        if (forkEvery < 0) {
            throw new IllegalArgumentException("Cannot set forkEvery to a value less than 0.");
        }
        lazyTask().getForkEvery().set(forkEvery);
    }

    /**
     * Returns the maximum number of test processes to start in parallel.
     *
     * <p>
     * By default, Gradle executes a single test class at a time.
     * <ul>
     * <li>A value of <code>1</code> means to only execute a single test class in a single test process at a time. This is the default.</li>
     * <li>A value of <code>N</code> means that up to <code>N</code> test processes will be started to execute test classes. <b>This can improve test execution time by running multiple test classes in parallel.</b></li>
     * </ul>
     *
     * This property cannot exceed the value of {@literal max-workers} for the current build. Gradle will also limit the number of started test processes across all {@link Test} tasks.
     *
     * @return The maximum number of forked test processes.
     * @since 0.9
     */
    @Internal
    @ToBeReplacedByLazyProperty
    public int getMaxParallelForks() {
        return getDebug() ? 1 : lazyTask().getMaxParallelForks().get();
    }

    /**
     * Sets the maximum number of test processes to start in parallel.
     * <p>
     * By default, Gradle executes a single test class at a time but allows multiple {@link Test} tasks to run in parallel.
     * </p>
     *
     * @param maxParallelForks The maximum number of forked test processes. Use 1 to disable parallel test execution for this task.
     * @since 0.9
     */
    public void setMaxParallelForks(int maxParallelForks) {
        if (maxParallelForks < 1) {
            throw new IllegalArgumentException("Cannot set maxParallelForks to a value less than 1.");
        }
        lazyTask().getMaxParallelForks().set(maxParallelForks);
    }

    /**
     * Returns the classes files to scan for test classes.
     *
     * @return The candidate class files.
     * @since 0.9
     */
    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    @ToBeReplacedByLazyProperty(comment = "Should this be kept as it is?")
    public FileTree getCandidateClassFiles() {
        return lazyTask().getCandidateClassFiles();
    }

    /**
     * Executes the action against the {@link #getFilter()}.
     *
     * @param action configuration of the test filter
     * @since 1.12
     */
    public void filter(Action<TestFilter> action) {
        action.execute(getFilter());
    }

    /**
     * Sets the testExecuter property.
     *
     * @since 4.2
     */
    @UsedByScanPlugin("test-distribution, test-retry")
    void setTestExecuter(TestExecuter<JvmTestExecutionSpec> testExecuter) {
        sharedState().setTestExecuter(testExecuter);
    }

    /**
     * Configures the java executable to be used to run the tests.
     *
     * @since 6.7
     */
    @Nested
    public Property<JavaLauncher> getJavaLauncher() {
        return lazyTask().getJavaLauncher();
    }

    @Override
    boolean testsAreNotFiltered() {
        return super.testsAreNotFiltered()
            && noCategoryOrTagOrGroupSpecified();
    }

    private boolean noCategoryOrTagOrGroupSpecified() {
        return JvmTestTaskWork.noCategoryOrTagOrGroupSpecified(getTestFramework());
    }

    @Override
    public TestFilter getFilter() {
        if (filterAdapter == null) {
            filterAdapter = getObjectFactory().newInstance(TestFilterAdapter.class, (DefaultLazyTestFilter) lazyTask().getFilter());
        }
        return filterAdapter;
    }

    @Override
    public TestTaskReports getReports() {
        if (reportsAdapter == null) {
            reportsAdapter = getObjectFactory().newInstance(TestTaskReportsAdapter.class, lazyTask().getReports());
        }
        return reportsAdapter;
    }

    @Override
    public TestLoggingContainer getTestLogging() {
        if (testLoggingAdapter == null) {
            testLoggingAdapter = getObjectFactory().newInstance(TestLoggingContainerAdapter.class, lazyTask().getTestLogging());
        }
        return testLoggingAdapter;
    }

    @Override
    public boolean getIgnoreFailures() {
        return lazyTask().getIgnoreFailures().get();
    }

    @Override
    public void setIgnoreFailures(boolean ignoreFailures) {
        lazyTask().getIgnoreFailures().set(ignoreFailures);
    }

    @Override
    public DirectoryProperty getBinaryResultsDirectory() {
        return lazyTask().getBinaryResultsDirectory();
    }

    @Override
    public Property<Boolean> getFailOnNoDiscoveredTests() {
        return lazyTask().getFailOnNoDiscoveredTests();
    }

    private TestTaskSharedState sharedState() {
        return getOrCreateSharedState(TestTaskSharedState.class, TestTaskSharedState::new);
    }

    private void nagSetAllJvmArgs() {
        DeprecationLogger.deprecateMethod(DefaultJavaForkOptions.class, "setAllJvmArgs")
            .withAdvice("Use `jvmArgs()`, `setJvmArgs()`, or `getJvmArgumentProviders()` instead to set JVM arguments.")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "set-all-jvm-args")
            .nagUser();
    }

    private FileResolver getFileResolver() {
        return getServices().get(FileResolver.class);
    }

    @Inject
    protected abstract PropertyFactory getPropertyFactory();

    @Inject
    protected abstract JavaToolchainService getJavaToolchainService();

    @Inject
    protected abstract ProviderFactory getProviderFactory();

    @Inject
    protected abstract ActorFactory getActorFactory();

    @Inject
    protected abstract WorkerProcessFactory getProcessBuilderFactory();

    @Inject
    protected abstract PatternSetFactory getPatternSetFactory();

    @Inject
    protected abstract JavaForkOptionsFactory getForkOptionsFactory();

    @Inject
    protected abstract ModuleRegistry getModuleRegistry();

    @Inject
    protected abstract JavaModuleDetector getJavaModuleDetector();
}
