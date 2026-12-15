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

package org.gradle.language.scala.tasks;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.compile.ProviderAwareCompilerDaemonForkOptionsParameters;
import org.gradle.api.tasks.scala.IncrementalCompileOptions;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of {@link BaseScalaCompileOptions} and of its subclass {@code org.gradle.api.tasks.scala.ScalaCompileOptions},
 * which adds no options of its own.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface BaseScalaCompileOptionsParameters {

    /**
     * Whether to fail the build on compilation errors.
     *
     * @see BaseScalaCompileOptions#isFailOnError()
     * @since 10.0.0
     */
    Property<Boolean> getFailOnError();

    /**
     * Whether to generate deprecation information.
     *
     * @see BaseScalaCompileOptions#isDeprecation()
     * @since 10.0.0
     */
    Property<Boolean> getDeprecation();

    /**
     * Whether to generate unchecked information.
     *
     * @see BaseScalaCompileOptions#isUnchecked()
     * @since 10.0.0
     */
    Property<Boolean> getUnchecked();

    /**
     * The debugging information to generate.
     *
     * @see BaseScalaCompileOptions#getDebugLevel()
     * @since 10.0.0
     */
    Property<String> getDebugLevel();

    /**
     * Whether to run optimizations.
     *
     * @see BaseScalaCompileOptions#isOptimize()
     * @since 10.0.0
     */
    Property<Boolean> getOptimize();

    /**
     * The encoding of source files.
     *
     * @see BaseScalaCompileOptions#getEncoding()
     * @since 10.0.0
     */
    Property<String> getEncoding();

    /**
     * Whether to force the compilation of all files.
     *
     * @see BaseScalaCompileOptions#isForce()
     * @since 10.0.0
     */
    Property<Boolean> getForce();

    /**
     * Additional parameters passed to the compiler.
     *
     * @see BaseScalaCompileOptions#getAdditionalParameters()
     * @since 10.0.0
     */
    ListProperty<String> getAdditionalParameters();

    /**
     * Whether to list the files to be compiled.
     *
     * @see BaseScalaCompileOptions#isListFiles()
     * @since 10.0.0
     */
    Property<Boolean> getListFiles();

    /**
     * The amount of logging.
     *
     * @see BaseScalaCompileOptions#getLoggingLevel()
     * @since 10.0.0
     */
    Property<String> getLoggingLevel();

    /**
     * The phases of the compiler to log.
     *
     * @see BaseScalaCompileOptions#getLoggingPhases()
     * @since 10.0.0
     */
    ListProperty<String> getLoggingPhases();

    /**
     * The lazy form of the options for running the Scala compiler in a separate process.
     *
     * @see BaseScalaCompileOptions#getForkOptions()
     * @since 10.0.0
     */
    ProviderAwareCompilerDaemonForkOptionsParameters getForkOptions();

    /**
     * Configures the options for running the Scala compiler in a separate process.
     *
     * @since 10.0.0
     */
    default void forkOptions(Action<? super ProviderAwareCompilerDaemonForkOptionsParameters> action) {
        action.execute(getForkOptions());
    }

    /**
     * The options for incremental compilation of Scala code.
     *
     * <p>The same object as {@link BaseScalaCompileOptions#getIncrementalOptions()}.</p>
     *
     * @since 10.0.0
     */
    @Nested
    IncrementalCompileOptions getIncrementalOptions();

    /**
     * Configures the options for incremental compilation of Scala code.
     *
     * @since 10.0.0
     */
    default void incrementalOptions(Action<? super IncrementalCompileOptions> action) {
        action.execute(getIncrementalOptions());
    }

    /**
     * Whether to keep the Scala compiler daemon alive across builds.
     *
     * <p>The same object as {@link BaseScalaCompileOptions#getKeepAliveMode()}.</p>
     *
     * @since 10.0.0
     */
    Property<KeepAliveMode> getKeepAliveMode();
}
