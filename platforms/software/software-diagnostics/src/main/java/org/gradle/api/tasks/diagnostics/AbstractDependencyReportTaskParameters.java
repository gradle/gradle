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
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.SetProperty;
import org.gradle.internal.instrumentation.api.annotations.TransientParameter;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of an {@link AbstractDependencyReportTask}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface AbstractDependencyReportTaskParameters extends ConventionReportTaskParameters {

    /**
     * The configurations to generate the report for. Without a value, the report shows
     * every configuration of the project that can declare dependencies.
     *
     * <p>{@link AbstractDependencyReportTask#setConfiguration(String)} and the command-line option
     * {@code --configuration} set this property to the configuration with the given name.</p>
     *
     * <p>The configuration cache does not store this value. A task loaded from the configuration cache sees no value.</p>
     *
     * @see AbstractDependencyReportTask#getConfigurations()
     * @since 10.0.0
     */
    @TransientParameter
    SetProperty<Configuration> getConfigurations();
}
