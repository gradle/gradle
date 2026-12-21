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

import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link JacocoReportBase} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JacocoReportBaseParameters extends JacocoBaseParameters {

    /**
     * The execution data files to analyze.
     *
     * <p>The same object as {@link JacocoReportBase#getExecutionData()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getExecutionData();

    /**
     * The source directories that coverage is reported for.
     *
     * <p>The same object as {@link JacocoReportBase#getSourceDirectories()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getSourceDirectories();

    /**
     * The class directories that coverage is reported for.
     *
     * <p>The same object as {@link JacocoReportBase#getClassDirectories()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getClassDirectories();

    /**
     * Additional class directories that coverage is reported for.
     *
     * <p>The same object as {@link JacocoReportBase#getAdditionalClassDirs()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getAdditionalClassDirs();

    /**
     * Additional source directories for the classes that coverage is reported for.
     *
     * <p>The same object as {@link JacocoReportBase#getAdditionalSourceDirs()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getAdditionalSourceDirs();

    /**
     * The character encoding of the source files.
     *
     * <p>The same object as {@link JacocoReportBase#getSourceEncoding()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getSourceEncoding();
}
