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
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.resources.TextResource;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;

/**
 * The lazy form of the configurable state of a {@link Pmd} task.
 *
 * @since 10.0.0
 */
@Incubating
@ManagedType
public interface PmdParameters extends AbstractCodeQualityTaskParameters {

    /**
     * The class path containing the PMD library to be used.
     *
     * @see Pmd#getPmdClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getPmdClasspath();

    /**
     * The built-in rule sets to be used.
     *
     * @see Pmd#getRuleSets()
     * @since 10.0.0
     */
    ListProperty<String> getRuleSets();

    /**
     * The custom rule set to be used, if any.
     *
     * @see Pmd#getRuleSetConfig()
     * @since 10.0.0
     */
    Property<TextResource> getRuleSetConfig();

    /**
     * The custom rule set files to be used.
     *
     * @see Pmd#getRuleSetFiles()
     * @since 10.0.0
     */
    ConfigurableFileCollection getRuleSetFiles();

    /**
     * Whether to write the results to the console.
     *
     * @see Pmd#isConsoleOutput()
     * @since 10.0.0
     */
    Property<Boolean> getConsoleOutput();

    /**
     * Compile class path for the classes to be analyzed.
     *
     * @see Pmd#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * The maximum number of failures to allow before stopping the build.
     *
     * <p>The same object as {@link Pmd#getMaxFailures()}.</p>
     *
     * @since 10.0.0
     */
    Property<Integer> getMaxFailures();

    /**
     * The rule priority threshold.
     *
     * <p>The same object as {@link Pmd#getRulesMinimumPriority()}.</p>
     *
     * @since 10.0.0
     */
    Property<Integer> getRulesMinimumPriority();

    /**
     * Whether incremental analysis is used.
     *
     * <p>The same object as {@link Pmd#getIncrementalAnalysis()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getIncrementalAnalysis();

    /**
     * The number of threads used by PMD.
     *
     * <p>The same object as {@link Pmd#getThreads()}.</p>
     *
     * @since 10.0.0
     */
    Property<Integer> getThreads();

    /**
     * The reports that the task produces.
     *
     * <p>The same object as {@link Pmd#getReports()}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    PmdReports getReports();

    /**
     * Configures the reports that the task produces.
     *
     * @since 10.0.0
     */
    default void reports(Action<? super PmdReports> action) {
        action.execute(getReports());
    }
}
