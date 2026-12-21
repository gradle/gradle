/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.tasks.testing.testng;

import groovy.lang.MissingMethodException;
import groovy.lang.MissingPropertyException;
import groovy.xml.MarkupBuilder;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.internal.provider.CollectionPropertyInternal;
import org.gradle.api.internal.provider.views.ConfigurableFileCollectionListView;
import org.gradle.api.internal.tasks.testing.testng.TestNGTestRunner;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.internal.ErroringAction;
import org.gradle.internal.IoActions;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty.BinaryCompatibility;
import org.gradle.internal.serialization.Cached;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.BufferedWriter;
import java.io.File;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

import static org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor.AccessorType.GETTER;

/**
 * The TestNG specific test options.
 * @since 0.7
 */
public abstract class TestNGOptions extends TestFrameworkOptions {
    /**
     * The default config failure policy.
     *
     * @since 2.3
     */
    public static final String DEFAULT_CONFIG_FAILURE_POLICY = TestNGTestRunner.DEFAULT_CONFIG_FAILURE_POLICY;
    private static final int DEFAULT_THREAD_COUNT = -1;
    private static final int DEFAULT_SUITE_THREAD_POOL_SIZE_DEFAULT = 1;

    private transient StringWriter suiteXmlWriter;

    private transient MarkupBuilder suiteXmlBuilder;

    private final Cached<String> cachedSuiteXml = Cached.of(new Callable<String>() {
        @Override
        public String call() {
            return suiteXmlWriter != null ? suiteXmlWriter.toString() : null;
        }
    });

    private final File projectDir;

    @SuppressWarnings("this-escape")
    @Inject
    public TestNGOptions(ProjectLayout projectLayout) {
        this.projectDir = projectLayout.getProjectDirectory().getAsFile();
        this.getSuiteThreadPoolSize().convention(DEFAULT_SUITE_THREAD_POOL_SIZE_DEFAULT);
        getIncludeGroups().convention(Collections.emptySet());
        getExcludeGroups().convention(Collections.emptySet());
        getConfigFailurePolicy().convention(DEFAULT_CONFIG_FAILURE_POLICY);
        getListeners().convention(Collections.emptySet());
        getThreadCount().convention(DEFAULT_THREAD_COUNT);
        getUseDefaultListeners().convention(false);
        getSuiteName().convention("Gradle suite");
        getTestName().convention("Gradle test");
        getPreserveOrder().convention(false);
        getGroupByInstances().convention(false);
    }

    /**
     * Copies the options from the source options into the current one.
     * @since 8.0
     */
    public void copyFrom(TestNGOptions other) {
        getOutputDirectory().set(other.getOutputDirectory().getOrNull());
        getIncludeGroups().set(other.getIncludeGroups().get());
        getExcludeGroups().set(other.getExcludeGroups().get());
        getConfigFailurePolicy().set(other.getConfigFailurePolicy().getOrNull());
        getListeners().set(other.getListeners().get());
        getParallel().set(other.getParallel().getOrNull());
        getThreadCount().set(other.getThreadCount().get());
        this.getSuiteThreadPoolSize().set(other.getSuiteThreadPoolSize());
        getUseDefaultListeners().set(other.getUseDefaultListeners().get());
        getThreadPoolFactoryClass().set(other.getThreadPoolFactoryClass().getOrNull());
        getSuiteName().set(other.getSuiteName().getOrNull());
        getTestName().set(other.getTestName().getOrNull());
        getSuiteXmlFiles().setFrom(other.getSuiteXmlFiles().getFrom());
        getPreserveOrder().set(other.getPreserveOrder().get());
        getGroupByInstances().set(other.getGroupByInstances().get());
        // not copying suiteXmlWriter as it is transient
        // not copying suiteXmlBuilder as it is transient
    }

    /**
     * Suite xml builder.
     *
     * @since 0.7
     */
    public MarkupBuilder suiteXmlBuilder() {
        suiteXmlWriter = new StringWriter();
        suiteXmlBuilder = new MarkupBuilder(suiteXmlWriter);
        return suiteXmlBuilder;
    }

    /**
     * Add suite files by Strings. Each suiteFile String should be a path relative to the project root.
     * @since 0.7
     */
    public void suites(String... suiteFiles) {
        for (String suiteFile : suiteFiles) {
            getSuiteXmlFiles().from(new File(TestNGOptions.this.getProjectDir(), suiteFile));
        }
    }

    /**
     * Returns the project dir.
     *
     * @since 1.12
     */
    @Internal
    protected File getProjectDir() {
        return projectDir;
    }

    /**
     * Add suite files by File objects.
     * @since 0.7
     */
    public void suites(File... suiteFiles) {
        getSuiteXmlFiles().from((Object[]) suiteFiles);
    }

    /**
     * Returns the suites.
     *
     * @since 0.7
     */
    @NotToBeReplacedByLazyProperty(because = "Not a property: takes a parameter and writes the suite file")
    public List<File> getSuites(File testSuitesDir) {
        List<File> suites = new ArrayList<File>();

        suites.addAll(getSuiteXmlFiles().getFiles());

        String suiteXmlMarkup = getSuiteXml();
        if (suiteXmlMarkup != null) {
            File buildSuiteXml = new File(testSuitesDir.getAbsolutePath(), "build-suite.xml");

            if (buildSuiteXml.exists()) {
                if (!buildSuiteXml.delete()) {
                    throw new RuntimeException("failed to remove already existing build-suite.xml file");
                }
            }

            IoActions.writeTextFile(buildSuiteXml, new ErroringAction<BufferedWriter>() {
                @Override
                protected void doExecute(BufferedWriter writer) throws Exception {
                    writer.write("<!DOCTYPE suite SYSTEM \"http://testng.org/testng-1.0.dtd\">");
                    writer.newLine();
                    writer.write(suiteXmlMarkup);
                }
            });

            suites.add(buildSuiteXml);
        }

        return suites;
    }

    /**
     * Include groups.
     *
     * @since 0.7
     */
    public TestNGOptions includeGroups(String... includeGroups) {
        appendAll(getIncludeGroups(), includeGroups);
        return this;
    }

    /**
     * Exclude groups.
     *
     * @since 0.7
     */
    public TestNGOptions excludeGroups(String... excludeGroups) {
        appendAll(getExcludeGroups(), excludeGroups);
        return this;
    }

    /**
     * Use default listeners.
     *
     * @since 0.8
     */
    public TestNGOptions useDefaultListeners() {
        getUseDefaultListeners().set(true);
        return this;
    }

    /**
     * Use default listeners.
     *
     * @since 0.8
     */
    public TestNGOptions useDefaultListeners(boolean useDefaultListeners) {
        getUseDefaultListeners().set(useDefaultListeners);
        return this;
    }

    /**
     * Property missing.
     *
     * @since 0.7
     */
    public Object propertyMissing(final String name) {
        if (suiteXmlBuilder != null) {
            return suiteXmlBuilder.getMetaClass().getProperty(suiteXmlBuilder, name);
        }

        throw new MissingPropertyException(name, getClass());
    }

    /**
     * Method missing.
     *
     * @since 0.7
     */
    public Object methodMissing(String name, Object args) {
        if (suiteXmlBuilder != null) {
            return suiteXmlBuilder.getMetaClass().invokeMethod(suiteXmlBuilder, name, args);
        }

        throw new MissingMethodException(name, getClass(), (Object[]) args);
    }

    /**
     * The location to write TestNG's output. <p> Defaults to the owning test task's location for writing the HTML report.
     *
     * @since 1.11
     */
    @OutputDirectory
    @ReplacesEagerProperty
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * Sets the output directory.
     *
     * @since 1.11
     */
    public void setOutputDirectory(File outputDirectory) {
        getOutputDirectory().fileValue(outputDirectory);
    }

    /**
     * The set of groups to run.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getIncludeGroups();

    /**
     * Sets the include groups.
     *
     * @since 0.9
     */
    public void setIncludeGroups(Set<String> includeGroups) {
        getIncludeGroups().set(includeGroups);
    }

    /**
     * The set of groups to exclude.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getExcludeGroups();

    /**
     * Sets the exclude groups.
     *
     * @since 0.9
     */
    public void setExcludeGroups(Set<String> excludeGroups) {
        getExcludeGroups().set(excludeGroups);
    }

    /**
     * Option for what to do for other tests that use a configuration step when that step fails. Can be "skip" or "continue", defaults to "skip".
     * @since 2.3
     */
    @Internal
    @ReplacesEagerProperty
    public abstract Property<String> getConfigFailurePolicy();

    /**
     * Sets the config failure policy.
     *
     * @since 2.3
     */
    public void setConfigFailurePolicy(String configFailurePolicy) {
        getConfigFailurePolicy().set(configFailurePolicy);
    }

    /**
     * Fully qualified classes that are TestNG listeners (instances of org.testng.ITestListener or org.testng.IReporter). By default, the listeners set is empty.
     *
     * Configuring extra listener:
     * <pre class='autoTested'>
     * plugins {
     *     id 'java'
     * }
     *
     * test {
     *     useTestNG() {
     *         // creates emailable HTML file
     *         // this reporter typically ships with TestNG library
     *         listeners &lt;&lt; 'org.testng.reporters.EmailableReporter'
     *     }
     * }
     * </pre>
     * @since 0.7
     */
    @Internal
    @ReplacesEagerProperty
    public abstract SetProperty<String> getListeners();

    /**
     * Sets the listeners.
     *
     * @since 0.9
     */
    public void setListeners(Set<String> listeners) {
        getListeners().set(listeners);
    }

    /**
     * The parallel mode to use for running the tests - one of the following modes: methods, tests, classes or instances.
     *
     * Not required.
     *
     * If not present, parallel mode will not be selected
     * @since 0.7
     */
    @Internal
    @ReplacesEagerProperty
    public abstract Property<String> getParallel();

    /**
     * Sets the parallel.
     *
     * @since 0.7
     */
    public void setParallel(@Nullable String parallel) {
        getParallel().set(parallel);
    }

    /**
     * The number of threads to use for this run. Ignored unless the parallel mode is also specified
     * @since 0.7
     */
    @Internal
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getThreadCount();

    /**
     * Sets the thread count.
     *
     * @since 0.7
     */
    public void setThreadCount(int threadCount) {
        getThreadCount().set(threadCount);
    }

    /**
     * The number of XML suites will run parallel
     * @since 8.9
     */
    @Internal
    @Incubating
    public abstract Property<Integer> getSuiteThreadPoolSize();

    /**
     * ThreadPoolExecutorFactory class used by TestNG
     * @since 8.7
     */
    @Internal
    @Incubating
    // Marked as ACCESSORS_KEPT since incubating methods are not reported as removed
    @ReplacesEagerProperty(binaryCompatibility = BinaryCompatibility.ACCESSORS_KEPT)
    public abstract Property<String> getThreadPoolFactoryClass();

    /**
     * Whether the default listeners and reporters should be used. Since Gradle 1.4 it defaults to 'false' so that Gradle can own the reports generation and provide various improvements. This option
     * might be useful for advanced TestNG users who prefer the reports generated by the TestNG library. If you cannot live without some specific TestNG reporter please use {@link #getListeners()}
     * property. If you really want to use all default TestNG reporters (e.g. generate the old reports):
     *
     * <pre class='autoTested'>
     * plugins {
     *     id 'java'
     * }
     *
     * test {
     *     useTestNG() {
     *         // report generation delegated to TestNG library:
     *         useDefaultListeners = true
     *     }
     *
     *     // turn off Gradle's HTML report to avoid replacing the
     *     // reports generated by TestNG library:
     *     reports.html.required = false
     * }
     * </pre>
     *
     * Please refer to the documentation of your version of TestNG what are the default listeners. At the moment of writing this documentation, the default listeners are a set of reporters that
     * generate: TestNG variant of HTML results, TestNG variant of XML results in JUnit format, emailable HTML test report, XML results in TestNG format.
     * @since 0.8
     */
    @Internal
    @ReplacesEagerProperty(replacedAccessors = {
        @ReplacedAccessor(value = GETTER, name = "getUseDefaultListeners", originalType = boolean.class),
        @ReplacedAccessor(value = GETTER, name = "isUseDefaultListeners", originalType = boolean.class)
    })
    public abstract Property<Boolean> getUseDefaultListeners();

    /**
     * Same as {@link #getUseDefaultListeners()}. Kept so that Kotlin {@code isUseDefaultListeners = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsUseDefaultListeners() {
        return getUseDefaultListeners();
    }

    /**
     * Sets the use default listeners.
     *
     * @since 0.8
     */
    public void setUseDefaultListeners(boolean useDefaultListeners) {
        getUseDefaultListeners().set(useDefaultListeners);
    }

    /**
     * Sets a custom threadPoolExecutorFactory class.
     * This should be a fully qualified class name of a class with a public no-arg constructor.
     * For TestNG 7.10 and above, the class should implement {@code org.testng.IExecutorServiceFactory}.
     * For TestNG 7.0 through 7.9, the class should implement {@code org.testng.thread.IExecutorFactory}.
     * More details in <a href="https://github.com/testng-team/testng/pull/2042">testng#2042</a>
     * and <a href="https://github.com/testng-team/testng/pull/3095">testng#3095</a>.
     * Requires TestNG 7.0 or higher.
     * @since 8.7
     */
    @Incubating
    public void setThreadPoolFactoryClass(String threadPoolFactoryClass) {
        getThreadPoolFactoryClass().set(threadPoolFactoryClass);
    }

    /**
     * Sets the default name of the test suite, if one is not specified in a suite XML file or in the source code.
     * @since 0.7
     */
    @Internal
    @ReplacesEagerProperty
    public abstract Property<String> getSuiteName();

    /**
     * Sets the suite name.
     *
     * @since 0.7
     */
    public void setSuiteName(String suiteName) {
        getSuiteName().set(suiteName);
    }

    /**
     * Sets the default name of the test, if one is not specified in a suite XML file or in the source code.
     * @since 0.7
     */
    @Internal
    @ReplacesEagerProperty
    public abstract Property<String> getTestName();

    /**
     * Sets the test name.
     *
     * @since 0.7
     */
    public void setTestName(String testName) {
        getTestName().set(testName);
    }

    /**
     * The suiteXmlFiles to use for running TestNG.
     *
     * Note: The suiteXmlFiles can be used in conjunction with the suiteXmlBuilder.
     * @since 0.7
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    @ReplacesEagerProperty(adapter = TestNGOptions.SuiteXmlFilesAdapter.class)
    public abstract ConfigurableFileCollection getSuiteXmlFiles();

    /**
     * Sets the suite xml files.
     *
     * @since 0.7
     */
    public void setSuiteXmlFiles(List<File> suiteXmlFiles) {
        getSuiteXmlFiles().setFrom(suiteXmlFiles);
    }

    /**
     * Indicates whether the tests should be run in deterministic order. Preserving the order guarantees that the complete test
     * (including @BeforeXXX and @AfterXXX) is run in a test thread before the next test is run.
     *
     * Not required.
     *
     * If not present, the order will not be preserved.
     * @since 2.11
     */
    @Internal
    @ReplacesEagerProperty(replacedAccessors = {
        @ReplacedAccessor(value = GETTER, name = "getPreserveOrder", originalType = boolean.class),
        @ReplacedAccessor(value = GETTER, name = "isPreserveOrder", originalType = boolean.class)
    })
    public abstract Property<Boolean> getPreserveOrder();

    /**
     * Same as {@link #getPreserveOrder()}. Kept so that Kotlin {@code isPreserveOrder = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsPreserveOrder() {
        return getPreserveOrder();
    }

    /**
     * Sets the preserve order.
     *
     * @since 2.11
     */
    public void setPreserveOrder(boolean preserveOrder) {
        getPreserveOrder().set(preserveOrder);
    }

    /**
     * Indicates whether the tests should be grouped by instances. Grouping by instances will result in resolving test method dependencies for each instance instead of running the dependees of all
     * instances before running the dependants.
     *
     * Not required.
     *
     * If not present, the tests will not be grouped by instances.
     * @since 2.11
     */
    @Internal
    @ReplacesEagerProperty(replacedAccessors = {
        @ReplacedAccessor(value = GETTER, name = "getGroupByInstances", originalType = boolean.class),
        @ReplacedAccessor(value = GETTER, name = "isGroupByInstances", originalType = boolean.class)
    })
    public abstract Property<Boolean> getGroupByInstances();

    /**
     * Same as {@link #getGroupByInstances()}. Kept so that Kotlin {@code isGroupByInstances = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsGroupByInstances() {
        return getGroupByInstances();
    }

    /**
     * Sets the group by instances.
     *
     * @since 2.11
     */
    public void setGroupByInstances(boolean groupByInstances) {
        getGroupByInstances().set(groupByInstances);
    }

    /**
     * Returns the XML generated using {@link #suiteXmlBuilder()}, if any.
     *
     * <p>This property is read-only and exists merely for up-to-date checking.
     * @since 6.0
     */
    @Input
    @Optional
    protected String getSuiteXml() {
        return cachedSuiteXml.get();
    }

    /**
     * Returns the suite xml writer.
     *
     * @since 0.7
     */
    @Internal
    @NotToBeReplacedByLazyProperty(because = "Holds the transient XML markup written by the suite XML builder")
    public StringWriter getSuiteXmlWriter() {
        return suiteXmlWriter;
    }

    /**
     * Sets the suite xml writer.
     *
     * @since 0.7
     */
    public void setSuiteXmlWriter(StringWriter suiteXmlWriter) {
        this.suiteXmlWriter = suiteXmlWriter;
    }

    /**
     * Returns the suite xml builder.
     *
     * @since 0.7
     */
    @Internal
    @NotToBeReplacedByLazyProperty(because = "Groovy markup builder object")
    public MarkupBuilder getSuiteXmlBuilder() {
        return suiteXmlBuilder;
    }

    /**
     * Sets the suite xml builder.
     *
     * @since 0.7
     */
    public void setSuiteXmlBuilder(MarkupBuilder suiteXmlBuilder) {
        this.suiteXmlBuilder = suiteXmlBuilder;
    }


    @SuppressWarnings("unchecked")
    private static void appendAll(SetProperty<String> property, String... values) {
        ((CollectionPropertyInternal<String, ?>) property).appendAll(Arrays.asList(values));
    }

    @NullMarked
    static class SuiteXmlFilesAdapter {
        @BytecodeUpgrade
        static List<File> getSuiteXmlFiles(TestNGOptions self) {
            return new ConfigurableFileCollectionListView(self.getSuiteXmlFiles());
        }
    }
}
