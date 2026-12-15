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
import org.gradle.api.artifacts.result.DependencyResult;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.internal.instrumentation.api.annotations.TransientParameter;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link DependencyInsightReportTask}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface DependencyInsightReportTaskParameters extends TaskParameters {

    /**
     * The spec that selects the dependencies to show the report for.
     *
     * <p>{@link DependencyInsightReportTask#setDependencySpec(Object)} and the command-line option
     * {@code --dependency} parse a notation into this spec.</p>
     *
     * @see DependencyInsightReportTask#setDependencySpec(Spec)
     * @since 10.0.0
     */
    Property<Spec<DependencyResult>> getDependencySpec();

    /**
     * The configuration to look for the dependency in.
     *
     * <p>{@link DependencyInsightReportTask#setConfiguration(String)} and the command-line option
     * {@code --configuration} set this property to the configuration with the given name.</p>
     *
     * <p>The configuration cache does not store this value. A task loaded from the configuration cache sees no value.</p>
     *
     * @see DependencyInsightReportTask#getConfiguration()
     * @since 10.0.0
     */
    @TransientParameter
    Property<Configuration> getConfiguration();

    /**
     * Whether the report shows at most one path to each dependency.
     *
     * <p>The command-line option {@code --single-path} sets this property.</p>
     *
     * @see DependencyInsightReportTask#isShowSinglePathToDependency()
     * @since 10.0.0
     */
    Property<Boolean> getShowSinglePathToDependency();

    /**
     * Whether the report shows all variants of each displayed dependency.
     *
     * <p>The same object as {@link DependencyInsightReportTask#getShowingAllVariants()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getShowingAllVariants();
}
