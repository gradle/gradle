/*
 * Copyright 2016 the original author or authors.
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
package org.gradle.api.plugins.quality;

import groovy.lang.Closure;
import org.gradle.api.Action;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.internal.file.UnsetAwareFileCollection;
import org.gradle.api.plugins.quality.internal.CodeNarcActionParameters;
import org.gradle.api.plugins.quality.internal.CodeNarcInvoker;
import org.gradle.api.plugins.quality.internal.CodeNarcReportsImpl;
import org.gradle.api.provider.Property;
import org.gradle.api.reporting.Reporting;
import org.gradle.api.resources.TextResource;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.internal.Describables;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.util.internal.ClosureBackedAction;
import org.gradle.workers.WorkQueue;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.stream.Collectors;

/**
 * Runs CodeNarc against some source files.
 * @since 0.8
 */
@CacheableTask
public abstract class CodeNarc extends AbstractCodeQualityTask implements Reporting<CodeNarcReports> {

    private TextResource config;

    private final CodeNarcReports reports;

    /**
     * Creates a new {@code CodeNarc}.
     *
     * @since 0.8
     */
    @SuppressWarnings("this-escape")
    public CodeNarc() {
        super();
        reports = getObjectFactory().newInstance(CodeNarcReportsImpl.class, Describables.quoted("Task", getIdentityPath()));
        getMaxPriority1Violations().convention(0);
        getMaxPriority2Violations().convention(0);
        getMaxPriority3Violations().convention(0);
        // Set default JavaLauncher to current JVM in case
        // CodeNarcPlugin that sets Java launcher convention is not applied
    }

    /**
     * The CodeNarc configuration file to use.
     * @since 0.8
     */
    @Internal
    @NotToBeReplacedByLazyProperty(because = "View of the config TextResource")
    public File getConfigFile() {
        return getConfig() == null ? null : getConfig().asFile();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @PathSensitive(PathSensitivity.RELATIVE)
    @NotToBeReplacedByLazyProperty(because = "Read-only FileTree view of the source")
    public FileTree getSource() {
        return super.getSource();
    }

    /**
     * The CodeNarc configuration file to use.
     * @since 0.8
     */
    public void setConfigFile(File configFile) {
        setConfig(getProject().getResources().getText().fromFile(configFile));
    }

    /**
     * Run.
     *
     * @since 1.0
     */
    @TaskAction
    public void run() {
        WorkQueue workQueue = getWorkerExecutor().processIsolation(spec -> configureForkOptions(spec.getForkOptions()));
        workQueue.submit(CodeNarcInvoker.class, this::setupParameters);
    }

    private void setupParameters(CodeNarcActionParameters parameters) {
        parameters.getAntLibraryClasspath().setFrom(getCodenarcClasspath());
        parameters.getCompilationClasspath().setFrom(getCompilationClasspath());
        parameters.getConfig().set(getConfigFile());
        parameters.getMaxPriority1Violations().set(getMaxPriority1Violations());
        parameters.getMaxPriority2Violations().set(getMaxPriority2Violations());
        parameters.getMaxPriority3Violations().set(getMaxPriority3Violations());
        parameters.getEnabledReports().set(getReports().getEnabled().stream().map(report -> {
            CodeNarcActionParameters.EnabledReport newReport = getObjectFactory().newInstance(CodeNarcActionParameters.EnabledReport.class);
            newReport.getName().set(report.getName());
            newReport.getOutputLocation().set(report.getOutputLocation());
            return newReport;
        }).collect(Collectors.toList()));
        parameters.getIgnoreFailures().set(getIgnoreFailures());
        parameters.getSource().setFrom(getSource());
    }

    /**
     * Configures the reports to be generated by this task.
     */
    @Override
    public CodeNarcReports reports(@SuppressWarnings("rawtypes") Closure closure) {
        return reports(new ClosureBackedAction<CodeNarcReports>(closure));
    }

    /**
     * Configures the reports to be generated by this task.
     */
    @Override
    public CodeNarcReports reports(Action<? super CodeNarcReports> configureAction) {
        configureAction.execute(reports);
        return reports;
    }

    /**
     * The class path containing the CodeNarc library to be used.
     * @since 1.0
     */
    @Classpath
    @ReplacesEagerProperty(adapter = CodenarcClasspathAdapter.class)
    public abstract ConfigurableFileCollection getCodenarcClasspath();

    static class CodenarcClasspathAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getCodenarcClasspath(CodeNarc self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getCodenarcClasspath());
        }
    }

    /**
     * The class path containing the CodeNarc library to be used.
     * @since 1.0
     */
    public void setCodenarcClasspath(FileCollection codenarcClasspath) {
        if (codenarcClasspath == null) {
            getCodenarcClasspath().setFrom();
        } else {
            getCodenarcClasspath().setFrom(codenarcClasspath);
        }
    }

    /**
     * The class path to be used by CodeNarc when compiling classes during analysis.
     *
     * @since 4.2
     */
    @Classpath
    @ReplacesEagerProperty
    public abstract ConfigurableFileCollection getCompilationClasspath();

    /**
     * The class path to be used by CodeNarc when compiling classes during analysis.
     *
     * @since 4.2
     */
    public void setCompilationClasspath(FileCollection compilationClasspath) {
        if (compilationClasspath == null) {
            getCompilationClasspath().setFrom();
        } else {
            getCompilationClasspath().setFrom(compilationClasspath);
        }
    }

    /**
     * The CodeNarc configuration to use. Replaces the {@code configFile} property.
     *
     * @since 2.2
     */
    @Nested
    public TextResource getConfig() {
        return config;
    }

    /**
     * The CodeNarc configuration to use. Replaces the {@code configFile} property.
     *
     * @since 2.2
     */
    public void setConfig(TextResource config) {
        this.config = config;
    }

    /**
     * The maximum number of priority 1 violations allowed before failing the build.
     * @since 1.7
     */
    @Input
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getMaxPriority1Violations();

    /**
     * The maximum number of priority 1 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority1Violations(int maxPriority1Violations) {
        getMaxPriority1Violations().set(maxPriority1Violations);
    }

    /**
     * The maximum number of priority 2 violations allowed before failing the build.
     * @since 1.7
     */
    @Input
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getMaxPriority2Violations();

    /**
     * The maximum number of priority 2 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority2Violations(int maxPriority2Violations) {
        getMaxPriority2Violations().set(maxPriority2Violations);
    }

    /**
     * The maximum number of priority 3 violations allowed before failing the build.
     * @since 1.7
     */
    @Input
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getMaxPriority3Violations();

    /**
     * The maximum number of priority 3 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority3Violations(int maxPriority3Violations) {
        getMaxPriority3Violations().set(maxPriority3Violations);
    }

    /**
     * The reports to be generated by this task.
     */
    @Override
    @Nested
    public CodeNarcReports getReports() {
        return reports;
    }

}
