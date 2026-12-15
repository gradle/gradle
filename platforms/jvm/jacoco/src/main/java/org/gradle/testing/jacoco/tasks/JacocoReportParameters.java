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

package org.gradle.testing.jacoco.tasks;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link JacocoReport} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JacocoReportParameters extends JacocoReportBaseParameters {

    /**
     * The reported project name. The task sets it and does not allow changes.
     *
     * <p>The same object as {@link JacocoReport#getReportProjectName()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getReportProjectName();

    /**
     * The reports that the task produces.
     *
     * <p>The same object as {@link JacocoReport#getReports()}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    JacocoReportsContainer getReports();

    /**
     * Configures the reports that the task produces.
     *
     * @since 10.0.0
     */
    default void reports(Action<? super JacocoReportsContainer> action) {
        action.execute(getReports());
    }
}
