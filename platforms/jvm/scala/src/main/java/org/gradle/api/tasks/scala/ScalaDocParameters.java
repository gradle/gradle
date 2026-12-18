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

package org.gradle.api.tasks.scala;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.SourceTaskParameters;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link ScalaDoc} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface ScalaDocParameters extends SourceTaskParameters {

    /**
     * The directory to generate the API documentation into.
     *
     * <p>The same object as {@link ScalaDoc#getDestinationDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getDestinationDirectory();

    /**
     * The compilation outputs produced by the documented sources.
     *
     * <p>The same object as {@link ScalaDoc#getCompilationOutputs()}.</p>
     *
     * @since 10.0.0
     */
    ConfigurableFileCollection getCompilationOutputs();

    /**
     * The classpath used to locate classes referenced by the documented sources.
     *
     * @see ScalaDoc#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * The classpath used to load the ScalaDoc tool.
     *
     * @see ScalaDoc#getScalaClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getScalaClasspath();

    /**
     * The lazy form of the ScalaDoc generation options.
     *
     * @see ScalaDoc#getScalaDocOptions()
     * @since 10.0.0
     */
    ScalaDocOptionsParameters getScalaDocOptions();

    /**
     * Configures the ScalaDoc generation options.
     *
     * @since 10.0.0
     */
    default void scalaDocOptions(Action<? super ScalaDocOptionsParameters> action) {
        action.execute(getScalaDocOptions());
    }

    /**
     * The documentation title.
     *
     * @see ScalaDoc#getTitle()
     * @since 10.0.0
     */
    Property<String> getTitle();

    /**
     * The amount of memory allocated to the ScalaDoc process.
     *
     * <p>The same object as {@link ScalaDoc#getMaxMemory()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getMaxMemory();

    /**
     * The toolchain {@link JavaLauncher} used to run the ScalaDoc tool.
     *
     * <p>The same object as {@link ScalaDoc#getJavaLauncher()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLauncher> getJavaLauncher();
}
