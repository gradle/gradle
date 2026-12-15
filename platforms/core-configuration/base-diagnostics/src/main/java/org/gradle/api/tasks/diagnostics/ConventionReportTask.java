/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.api.tasks.diagnostics;

import org.gradle.api.Incubating;
import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFile;
import org.gradle.api.internal.ConventionTask;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.diagnostics.internal.ReportGenerator;
import org.gradle.api.tasks.diagnostics.internal.ReportRenderer;
import org.gradle.initialization.BuildClientMetaData;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.logging.ConsoleRenderer;
import org.gradle.internal.logging.text.StyledTextOutputFactory;
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.Set;

import static java.util.Collections.singleton;

/**
 * The base class for all project based report tasks with custom task actions.
 *
 * @since 6.9
 */
@SuppressWarnings("this-escape")
@DisableCachingByDefault(because = "Abstract super-class, not to be instantiated directly")
public abstract class ConventionReportTask extends ConventionTask {

    /**
     * Returns the project report directory.
     * <p>
     * The {@code project-report} plugin sets the default value for all tasks of this type to {@code buildDir/project}.
     * <p>
     * Note, that if the {@code project-report} plugin is not applied then this property is ignored.
     *
     * @return the directory to store project reports
     * @since 7.1
     */
    @Internal
    public DirectoryProperty getProjectReportDirectory() {
        return getParameters().getProjectReportDirectory();
    }

    /**
     * Creates a new {@code ConventionReportTask}.
     *
     * @since 6.9
     */
    @SuppressWarnings("this-escape")
    protected ConventionReportTask() {
        doNotTrackState("Uses the whole project state as an input");
        getParameters().getProjects().convention(singleton(getProject()));
    }

    /**
     * The configurable state of this task, in its lazy form.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public abstract ConventionReportTaskParameters getParameters();

    /**
     * Returns the renderer.
     *
     * @since 6.9
     */
    @Internal
    protected abstract ReportRenderer getRenderer();

    /**
     * Returns the file which the report will be written to. When set to {@code null}, the report is written to {@code System.out}.
     * Defaults to {@code null}.
     *
     * @return The output file. May be null.
     * @since 6.9
     */
    @Nullable
    @Optional
    @OutputFile
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.outputFile")
    public File getOutputFile() {
        RegularFile outputFile = getParameters().getOutputFile().getOrNull();
        return outputFile == null ? null : outputFile.getAsFile();
    }

    /**
     * Sets the file which the report will be written to. Set this to {@code null} to write the report to {@code System.out}.
     *
     * @param outputFile The output file. May be null.
     * @since 6.9
     */
    public void setOutputFile(@Nullable File outputFile) {
        if (outputFile == null) {
            EagerPropertySupport.setEager(getParameters().getOutputFile(), null);
        } else {
            getParameters().getOutputFile().set(outputFile);
        }
    }

    /**
     * Returns the set of project to generate this report for. By default, the report is generated for the task's
     * containing project.
     *
     * @return The set of files.
     * @since 6.9
     */
    @Internal
    // TODO:LPTR Have the paths of the projects serve as @Input maybe?
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.projects")
    public Set<Project> getProjects() {
        return EagerPropertySupport.conventionKeepingView(getParameters().getProjects());
    }

    /**
     * Specifies the set of projects to generate this report for.
     *
     * @param projects The set of projects. Must not be null.
     * @since 6.9
     */
    public void setProjects(Set<Project> projects) {
        EagerPropertySupport.setEager(getParameters().getProjects(), projects);
    }

    ReportGenerator reportGenerator() {
        return new ReportGenerator(
            getRenderer(),
            getOutputFile(),
            getTextOutputFactory()
        );
    }

    void logClickableOutputFileUrl() {
        if (shouldCreateReportFile()) {
            getLogger().lifecycle("See the report at: {}", clickableOutputFileUrl());
        }
    }

    String clickableOutputFileUrl() {
        return new ConsoleRenderer().asClickableFileUrl(getOutputFile());
    }

    boolean shouldCreateReportFile() {
        return getOutputFile() != null;
    }

    @Inject
    protected abstract BuildClientMetaData getClientMetaData();

    @Inject
    protected abstract StyledTextOutputFactory getTextOutputFactory();
}
