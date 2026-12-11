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

package org.gradle.api.tasks.testing;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.api.tasks.testing.logging.TestLoggingContainerParameters;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of an {@link AbstractTestTask}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface AbstractTestTaskParameters extends TaskParameters {

    /**
     * Whether the build continues when a test fails.
     *
     * @see AbstractTestTask#getIgnoreFailures()
     * @since 10.0.0
     */
    Property<Boolean> getIgnoreFailures();

    /**
     * Whether the task stops after the first failed test.
     *
     * @see Test#getFailFast()
     * @since 10.0.0
     */
    Property<Boolean> getFailFast();

    /**
     * The root directory for the test results in internal binary format.
     *
     * <p>The same object as {@link AbstractTestTask#getBinaryResultsDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getBinaryResultsDirectory();

    /**
     * Whether the task fails if test sources are present, but no tests are discovered.
     *
     * <p>The same object as {@link AbstractTestTask#getFailOnNoDiscoveredTests()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getFailOnNoDiscoveredTests();

    /**
     * The lazy form of the test filter.
     *
     * @see AbstractTestTask#getFilter()
     * @since 10.0.0
     */
    TestFilterParameters getFilter();

    /**
     * Configures the test filter.
     *
     * @since 10.0.0
     */
    default void filter(Action<? super TestFilterParameters> action) {
        action.execute(getFilter());
    }

    /**
     * The lazy form of the test logging.
     *
     * @see AbstractTestTask#getTestLogging()
     * @since 10.0.0
     */
    TestLoggingContainerParameters getTestLogging();

    /**
     * Configures the test logging.
     *
     * @since 10.0.0
     */
    default void testLogging(Action<? super TestLoggingContainerParameters> action) {
        action.execute(getTestLogging());
    }

    /**
     * The reports that the task produces.
     *
     * <p>The same object as {@link AbstractTestTask#getReports()}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    TestTaskReports getReports();

    /**
     * Configures the reports that the task produces.
     *
     * @since 10.0.0
     */
    default void reports(Action<? super TestTaskReports> action) {
        action.execute(getReports());
    }
}
