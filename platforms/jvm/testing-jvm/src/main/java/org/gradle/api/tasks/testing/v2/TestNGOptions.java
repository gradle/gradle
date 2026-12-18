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

import groovy.xml.MarkupBuilder;
import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.internal.tasks.testing.testng.TestNGOptionsAdapter;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.testing.TestFrameworkOptions;

import javax.inject.Inject;
import java.io.File;
import java.io.StringWriter;

/**
 * The options of TestNG.
 *
 * @since 10.0.0
 */
@Incubating
public abstract class TestNGOptions extends TestFrameworkOptions {

    /**
     * Creates the options with their default values.
     *
     * @since 10.0.0
     */
    @SuppressWarnings("this-escape")
    public TestNGOptions() {
        getConfigFailurePolicy().convention("skip");
        getThreadCount().convention(-1);
        getSuiteThreadPoolSize().convention(1);
        getUseDefaultListeners().convention(false);
        getSuiteName().convention("Gradle suite");
        getTestName().convention("Gradle test");
        getPreserveOrder().convention(false);
        getGroupByInstances().convention(false);
    }

    /**
     * The directory of the output of TestNG. Defaults to the directory of the HTML report of the test task.
     *
     * @since 10.0.0
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * The groups of the tests to run.
     *
     * @since 10.0.0
     */
    @Input
    public abstract SetProperty<String> getIncludeGroups();

    /**
     * The groups of the tests not to run.
     *
     * @since 10.0.0
     */
    @Input
    public abstract SetProperty<String> getExcludeGroups();

    /**
     * What to do with the other tests that use a configuration step when that step fails: {@code skip} or {@code continue}. Defaults to {@code skip}.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getConfigFailurePolicy();

    /**
     * The fully qualified names of the TestNG listener classes.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract SetProperty<String> getListeners();

    /**
     * The parallel mode: {@code methods}, {@code tests}, {@code classes} or {@code instances}. The tests do not run in parallel when there is no value.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getParallel();

    /**
     * The number of threads, when {@link #getParallel()} has a value. Defaults to -1.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Integer> getThreadCount();

    /**
     * The number of XML suites that run in parallel. Defaults to 1.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Integer> getSuiteThreadPoolSize();

    /**
     * Whether the default listeners and reporters of TestNG are used. Defaults to false.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Boolean> getUseDefaultListeners();

    /**
     * The fully qualified name of the executor factory class of TestNG. Requires TestNG 7.0 or later.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getThreadPoolFactoryClass();

    /**
     * The name of the suite, when no suite XML file or the source code gives one. Defaults to {@code Gradle suite}.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getSuiteName();

    /**
     * The name of the test, when no suite XML file or the source code gives one. Defaults to {@code Gradle test}.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getTestName();

    /**
     * The suite XML files to run.
     *
     * @since 10.0.0
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    public abstract ListProperty<File> getSuiteXmlFiles();

    /**
     * The XML of a suite to run, in addition to {@link #getSuiteXmlFiles()}.
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<String> getSuiteXml();

    /**
     * Whether a test runs completely, with its configuration methods, before the next test starts. Defaults to false.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Boolean> getPreserveOrder();

    /**
     * Whether the dependencies of test methods are resolved for each instance. Defaults to false.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Boolean> getGroupByInstances();

    /**
     * Adds groups of the tests to run.
     *
     * @since 10.0.0
     */
    public void includeGroups(String... groups) {
        getIncludeGroups().addAll(groups);
    }

    /**
     * Adds groups of the tests not to run.
     *
     * @since 10.0.0
     */
    public void excludeGroups(String... groups) {
        getExcludeGroups().addAll(groups);
    }

    /**
     * Adds suite files. Each path is relative to the project directory.
     *
     * @since 10.0.0
     */
    public void suites(String... suiteFiles) {
        File projectDir = getProjectLayout().getProjectDirectory().getAsFile();
        for (String suiteFile : suiteFiles) {
            getSuiteXmlFiles().add(new File(projectDir, suiteFile));
        }
    }

    /**
     * Adds suite files.
     *
     * @since 10.0.0
     */
    public void suites(File... suiteFiles) {
        getSuiteXmlFiles().addAll(suiteFiles);
    }

    /**
     * Returns a builder for a suite XML. What the builder writes becomes the value of {@link #getSuiteXml()}, also when it is written after this call.
     *
     * @since 10.0.0
     */
    public MarkupBuilder suiteXmlBuilder() {
        StringWriter writer = new StringWriter();
        TestNGOptionsAdapter.readSuiteXmlFrom(writer, getSuiteXml(), getProviderFactory());
        return new MarkupBuilder(writer);
    }

    /**
     * Uses the default listeners of TestNG.
     *
     * @since 10.0.0
     */
    public TestNGOptions useDefaultListeners() {
        return useDefaultListeners(true);
    }

    /**
     * Sets whether the default listeners of TestNG are used.
     *
     * @since 10.0.0
     */
    public TestNGOptions useDefaultListeners(boolean useDefaultListeners) {
        getUseDefaultListeners().set(useDefaultListeners);
        return this;
    }

    /**
     * Injected service.
     *
     * @since 10.0.0
     */
    @Inject
    protected abstract ProjectLayout getProjectLayout();

    /**
     * Injected service.
     *
     * @since 10.0.0
     */
    @Inject
    protected abstract ProviderFactory getProviderFactory();
}
