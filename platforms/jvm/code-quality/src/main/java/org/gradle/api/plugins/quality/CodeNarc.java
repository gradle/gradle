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
import org.gradle.api.Incubating;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.OwnerProvidedSupport;
import org.gradle.api.plugins.quality.internal.CodeNarcActionParameters;
import org.gradle.api.plugins.quality.internal.CodeNarcInvoker;
import org.gradle.api.plugins.quality.internal.CodeNarcReportsImpl;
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
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.util.internal.ClosureBackedAction;
import org.gradle.workers.WorkQueue;

import java.io.File;
import java.util.stream.Collectors;

/**
 * Runs CodeNarc against some source files.
 * @since 0.8
 */
@CacheableTask
public abstract class CodeNarc extends AbstractCodeQualityTask implements Reporting<CodeNarcReports> {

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
        OwnerProvidedSupport.handOver(getParameters(), "reports", reports);
        getParameters().getCompilationClasspath().convention(getProject().files());
        getParameters().getMaxPriority1Violations().convention(0);
        getParameters().getMaxPriority2Violations().convention(0);
        getParameters().getMaxPriority3Violations().convention(0);
        // Set default JavaLauncher to current JVM in case
        // CodeNarcPlugin that sets Java launcher convention is not applied
    }

    /**
     * {@inheritDoc}
     *
     * @since 10.0.0
     */
    @Override
    @Incubating
    @Internal
    public abstract CodeNarcParameters getParameters();

    /**
     * The CodeNarc configuration file to use.
     * @since 0.8
     */
    @Internal
    @ToBeReplacedByLazyProperty
    public File getConfigFile() {
        return getConfig() == null ? null : getConfig().asFile();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @PathSensitive(PathSensitivity.RELATIVE)
    @ToBeReplacedByLazyProperty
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
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.codenarcClasspath")
    public FileCollection getCodenarcClasspath() {
        return EagerPropertySupport.getEager(getParameters().getCodenarcClasspath());
    }

    /**
     * The class path containing the CodeNarc library to be used.
     * @since 1.0
     */
    public void setCodenarcClasspath(FileCollection codenarcClasspath) {
        getParameters().getCodenarcClasspath().setFrom(codenarcClasspath);
    }

    /**
     * The class path to be used by CodeNarc when compiling classes during analysis.
     *
     * @since 4.2
     */
    @Classpath
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.compilationClasspath")
    public FileCollection getCompilationClasspath() {
        return EagerPropertySupport.getEager(getParameters().getCompilationClasspath());
    }

    /**
     * The class path to be used by CodeNarc when compiling classes during analysis.
     *
     * @since 4.2
     */
    public void setCompilationClasspath(FileCollection compilationClasspath) {
        getParameters().getCompilationClasspath().setFrom(compilationClasspath);
    }

    /**
     * The CodeNarc configuration to use. Replaces the {@code configFile} property.
     *
     * @since 2.2
     */
    @Nested
    public TextResource getConfig() {
        return getParameters().getConfig().getOrNull();
    }

    /**
     * The CodeNarc configuration to use. Replaces the {@code configFile} property.
     *
     * @since 2.2
     */
    public void setConfig(TextResource config) {
        EagerPropertySupport.setEager(getParameters().getConfig(), config);
    }

    /**
     * The maximum number of priority 1 violations allowed before failing the build.
     * @since 1.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.maxPriority1Violations")
    public int getMaxPriority1Violations() {
        return getParameters().getMaxPriority1Violations().get();
    }

    /**
     * The maximum number of priority 1 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority1Violations(int maxPriority1Violations) {
        getParameters().getMaxPriority1Violations().set(maxPriority1Violations);
    }

    /**
     * The maximum number of priority 2 violations allowed before failing the build.
     * @since 1.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.maxPriority2Violations")
    public int getMaxPriority2Violations() {
        return getParameters().getMaxPriority2Violations().get();
    }

    /**
     * The maximum number of priority 2 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority2Violations(int maxPriority2Violations) {
        getParameters().getMaxPriority2Violations().set(maxPriority2Violations);
    }

    /**
     * The maximum number of priority 3 violations allowed before failing the build.
     * @since 1.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.maxPriority3Violations")
    public int getMaxPriority3Violations() {
        return getParameters().getMaxPriority3Violations().get();
    }

    /**
     * The maximum number of priority 3 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority3Violations(int maxPriority3Violations) {
        getParameters().getMaxPriority3Violations().set(maxPriority3Violations);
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
