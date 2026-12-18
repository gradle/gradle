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

package org.gradle.buildinit.tasks;

import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.TaskParameters;
import org.gradle.buildinit.InsecureProtocolOption;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of an {@link InitBuild} task.
 *
 * <p>The lists of available values, such as {@link InitBuild#getAvailableBuildTypes()}, are computed by the task and have no member here.</p>
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface InitBuildParameters extends TaskParameters {

    /**
     * The type of project to generate. Holds only a value that was set.
     * When it has no value, {@link InitBuild#getType()} detects the type.
     *
     * @see InitBuild#getType()
     * @since 10.0.0
     */
    Property<String> getType();

    /**
     * The DSL of the build scripts to create. Holds only a value that was set.
     * When it has no value, {@link InitBuild#getDsl()} returns {@code kotlin}.
     *
     * @see InitBuild#getDsl()
     * @since 10.0.0
     */
    Property<String> getDsl();

    /**
     * The test framework to use in the generated project.
     *
     * @see InitBuild#getTestFramework()
     * @since 10.0.0
     */
    Property<String> getTestFramework();

    /**
     * The name of the generated project. Holds only a value that was set.
     * When it has no value, {@link InitBuild#getProjectName()} returns the name of the project directory.
     *
     * @see InitBuild#getProjectName()
     * @since 10.0.0
     */
    Property<String> getProjectName();

    /**
     * The package to use for generated source. Holds only a value that was set.
     * When it has no value, {@link InitBuild#getPackageName()} returns an empty string.
     *
     * @see InitBuild#getPackageName()
     * @since 10.0.0
     */
    Property<String> getPackageName();

    /**
     * Whether to use default values for options that are not configured.
     *
     * @see InitBuild#getUseDefaults()
     * @since 10.0.0
     */
    Property<Boolean> getUseDefaults();

    /**
     * Whether existing files in the project directory may be overwritten.
     *
     * @see InitBuild#getAllowFileOverwrite()
     * @since 10.0.0
     */
    Property<Boolean> getAllowFileOverwrite();

    /**
     * Whether the build is split into multiple subprojects.
     *
     * @see InitBuild#getSplitProject()
     * @since 10.0.0
     */
    Property<Boolean> getSplitProject();

    /**
     * Whether the generated build may use new features and APIs.
     *
     * @see InitBuild#getUseIncubating()
     * @since 10.0.0
     */
    Property<Boolean> getUseIncubating();

    /**
     * The Java version to use in the generated project.
     *
     * @see InitBuild#getJavaVersion()
     * @since 10.0.0
     */
    Property<String> getJavaVersion();

    /**
     * The directory to generate the project in.
     *
     * @see InitBuild#getProjectDirectory()
     * @since 10.0.0
     */
    DirectoryProperty getProjectDirectory();

    /**
     * How to handle insecure URLs of Maven repositories.
     *
     * @see InitBuild#getInsecureProtocol()
     * @since 10.0.0
     */
    Property<InsecureProtocolOption> getInsecureProtocol();

    /**
     * Whether the generated files contain clarifying comments.
     *
     * @see InitBuild#getComments()
     * @since 10.0.0
     */
    Property<Boolean> getComments();
}
