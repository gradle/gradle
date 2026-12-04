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

package org.gradle.api.tasks.bundling;

import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFilePermissions;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFile;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of an {@link AbstractArchiveTask}.
 *
 * <p>The copy spec of the task, with its sources, patterns and copy settings, is not part of it.</p>
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface AbstractArchiveTaskParameters extends TaskParameters {

    /**
     * The name of the archive.
     *
     * <p>The same object as {@link AbstractArchiveTask#getArchiveFileName()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getArchiveFileName();

    /**
     * The location of the archive: the destination directory plus the archive name.
     *
     * <p>The same object as {@link AbstractArchiveTask#getArchiveFile()}. It carries the task that creates the archive.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    Provider<RegularFile> getArchiveFile();

    /**
     * The directory where the archive is placed.
     *
     * <p>The same object as {@link AbstractArchiveTask#getDestinationDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getDestinationDirectory();

    /**
     * The base name of the archive.
     *
     * <p>The same object as {@link AbstractArchiveTask#getArchiveBaseName()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getArchiveBaseName();

    /**
     * The appendix part of the archive name.
     *
     * <p>The same object as {@link AbstractArchiveTask#getArchiveAppendix()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getArchiveAppendix();

    /**
     * The version part of the archive name.
     *
     * <p>The same object as {@link AbstractArchiveTask#getArchiveVersion()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getArchiveVersion();

    /**
     * The extension part of the archive name.
     *
     * <p>The same object as {@link AbstractArchiveTask#getArchiveExtension()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getArchiveExtension();

    /**
     * The classifier part of the archive name.
     *
     * <p>The same object as {@link AbstractArchiveTask#getArchiveClassifier()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getArchiveClassifier();

    /**
     * The timestamp of each entry in the archive, in milliseconds from the epoch.
     *
     * <p>The same object as {@link AbstractArchiveTask#getReproducibleFileTimestamp()}.</p>
     *
     * @since 10.0.0
     */
    Property<Long> getReproducibleFileTimestamp();

    /**
     * Whether file timestamps are preserved in the archive.
     *
     * @see AbstractArchiveTask#isPreserveFileTimestamps()
     * @since 10.0.0
     */
    Property<Boolean> getPreserveFileTimestamps();

    /**
     * Whether files are read from directories in a reproducible order.
     *
     * @see AbstractArchiveTask#isReproducibleFileOrder()
     * @since 10.0.0
     */
    Property<Boolean> getReproducibleFileOrder();

    /**
     * The permissions of the files in the archive.
     *
     * <p>The same object as {@link AbstractArchiveTask#getFilePermissions()}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    Property<ConfigurableFilePermissions> getFilePermissions();

    /**
     * The permissions of the directories in the archive.
     *
     * <p>The same object as {@link AbstractArchiveTask#getDirPermissions()}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    Property<ConfigurableFilePermissions> getDirPermissions();
}
