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
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.resources.TextResource;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;

/**
 * The lazy form of the configurable state of a {@link Checkstyle} task.
 *
 * @since 10.0.0
 */
@Incubating
@ManagedType
public interface CheckstyleParameters extends AbstractCodeQualityTaskParameters {

    /**
     * The class path containing the Checkstyle library to be used.
     *
     * @see Checkstyle#getCheckstyleClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getCheckstyleClasspath();

    /**
     * The class path containing the compiled classes for the source files to be analyzed.
     *
     * @see Checkstyle#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * The Checkstyle configuration to use.
     *
     * <p>{@link Checkstyle#getConfigFile()} and {@link Checkstyle#setConfigFile(java.io.File)} read and write this value as a file.</p>
     *
     * @see Checkstyle#getConfig()
     * @since 10.0.0
     */
    Property<TextResource> getConfig();

    /**
     * The properties available for use in the configuration file.
     *
     * @see Checkstyle#getConfigProperties()
     * @since 10.0.0
     */
    MapProperty<String, Object> getConfigProperties();

    /**
     * Path to other Checkstyle configuration files.
     *
     * <p>The same object as {@link Checkstyle#getConfigDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getConfigDirectory();

    /**
     * The maximum number of errors that are tolerated before breaking the build.
     *
     * @see Checkstyle#getMaxErrors()
     * @since 10.0.0
     */
    Property<Integer> getMaxErrors();

    /**
     * The maximum number of warnings that are tolerated before breaking the build.
     *
     * @see Checkstyle#getMaxWarnings()
     * @since 10.0.0
     */
    Property<Integer> getMaxWarnings();

    /**
     * Whether rule violations are to be displayed on the console.
     *
     * @see Checkstyle#isShowViolations()
     * @since 10.0.0
     */
    Property<Boolean> getShowViolations();

    /**
     * Whether external DTD files may be loaded in configuration files.
     *
     * <p>The same object as {@link Checkstyle#getEnableExternalDtdLoad()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getEnableExternalDtdLoad();

    /**
     * The reports that the task produces.
     *
     * <p>The same object as {@link Checkstyle#getReports()}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    CheckstyleReports getReports();

    /**
     * Configures the reports that the task produces.
     *
     * @since 10.0.0
     */
    default void reports(Action<? super CheckstyleReports> action) {
        action.execute(getReports());
    }
}
