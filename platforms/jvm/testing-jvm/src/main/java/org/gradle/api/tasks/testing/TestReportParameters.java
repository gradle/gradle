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
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.tasks.TaskParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link TestReport} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface TestReportParameters extends TaskParameters {

    /**
     * The directory to write the HTML report to.
     *
     * <p>The same object as {@link TestReport#getDestinationDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getDestinationDirectory();

    /**
     * The binary test results to include in the report.
     *
     * <p>The same object as {@link TestReport#getTestResults()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getTestResults();

    /**
     * The custom entries of the HTML report.
     *
     * <p>The same object as {@link TestReport#getCustomHtmlReportEntries()}.</p>
     *
     * @since 10.0.0
     */
    CustomHtmlReportEntries getCustomHtmlReportEntries();

    /**
     * Configures the custom entries of the HTML report.
     *
     * @since 10.0.0
     */
    default void customHtmlReportEntries(Action<? super CustomHtmlReportEntries> action) {
        action.execute(getCustomHtmlReportEntries());
    }
}
