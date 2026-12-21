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

package org.gradle.api.plugins.quality;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.resources.TextResource;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;

/**
 * The lazy form of the configurable state of a {@link CodeNarc} task.
 *
 * @since 10.0.0
 */
@Incubating
@ManagedType
public interface CodeNarcParameters extends AbstractCodeQualityTaskParameters {

    /**
     * The class path containing the CodeNarc library to be used.
     *
     * @see CodeNarc#getCodenarcClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getCodenarcClasspath();

    /**
     * The class path to be used by CodeNarc when compiling classes during analysis.
     *
     * @see CodeNarc#getCompilationClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getCompilationClasspath();

    /**
     * The CodeNarc configuration to use.
     *
     * <p>{@link CodeNarc#getConfigFile()} and {@link CodeNarc#setConfigFile(java.io.File)} read and write this value as a file.</p>
     *
     * @see CodeNarc#getConfig()
     * @since 10.0.0
     */
    Property<TextResource> getConfig();

    /**
     * The maximum number of priority 1 violations allowed before failing the build.
     *
     * @see CodeNarc#getMaxPriority1Violations()
     * @since 10.0.0
     */
    Property<Integer> getMaxPriority1Violations();

    /**
     * The maximum number of priority 2 violations allowed before failing the build.
     *
     * @see CodeNarc#getMaxPriority2Violations()
     * @since 10.0.0
     */
    Property<Integer> getMaxPriority2Violations();

    /**
     * The maximum number of priority 3 violations allowed before failing the build.
     *
     * @see CodeNarc#getMaxPriority3Violations()
     * @since 10.0.0
     */
    Property<Integer> getMaxPriority3Violations();

    /**
     * The reports that the task produces.
     *
     * <p>The same object as {@link CodeNarc#getReports()}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    CodeNarcReports getReports();

    /**
     * Configures the reports that the task produces.
     *
     * @since 10.0.0
     */
    default void reports(Action<? super CodeNarcReports> action) {
        action.execute(getReports());
    }
}
