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

package org.gradle.api.tasks.diagnostics;

import org.gradle.api.Incubating;
import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.internal.instrumentation.api.annotations.TransientParameter;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link ConventionReportTask}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface ConventionReportTaskParameters extends TaskParameters {

    /**
     * The file which the report is written to. Without a value, the report is written to the console.
     *
     * @see ConventionReportTask#getOutputFile()
     * @since 10.0.0
     */
    RegularFileProperty getOutputFile();

    /**
     * The projects to generate the report for. The convention is the project of the task.
     *
     * <p>The configuration cache does not store this value. A task loaded from the configuration cache sees no value.</p>
     *
     * @see ConventionReportTask#getProjects()
     * @since 10.0.0
     */
    @TransientParameter
    SetProperty<Project> getProjects();

    /**
     * The project report directory.
     *
     * <p>The same object as {@link ConventionReportTask#getProjectReportDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getProjectReportDirectory();
}
