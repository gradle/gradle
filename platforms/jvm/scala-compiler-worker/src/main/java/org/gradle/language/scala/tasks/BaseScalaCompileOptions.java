/*
 * Copyright 2021 the original author or authors.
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
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Console;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.scala.IncrementalCompileOptions;
import org.gradle.api.tasks.scala.ScalaForkOptions;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Options for Scala platform compilation.
 * @since 2.3
 */
@SuppressWarnings("this-escape")
public abstract class BaseScalaCompileOptions implements Serializable {

    private static final long serialVersionUID = 0;

    private ScalaForkOptions forkOptions = getObjectFactory().newInstance(ScalaForkOptions.class);

    private IncrementalCompileOptions incrementalOptions = getObjectFactory().newInstance(IncrementalCompileOptions.class);

    /**
     * Creates the options with Gradle's defaults.
     *
     * @since 2.3
     */
    public BaseScalaCompileOptions() {
        getFailOnError().convention(true);
        getDeprecation().convention(true);
        getUnchecked().convention(true);
        getOptimize().convention(false);
        getForce().convention(false);
        getAdditionalParameters().convention(Collections.emptyList());
        getListFiles().convention(false);
    }

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    /**
     * Fail the build on compilation errors.
     * @since 2.3
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getFailOnError();

    /**
     * Same as {@link #getFailOnError()}. Kept so that Kotlin {@code isFailOnError = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsFailOnError() {
        return getFailOnError();
    }

    /**
     * Sets the fail on error.
     *
     * @since 2.3
     */
    public void setFailOnError(boolean failOnError) {
        getFailOnError().set(failOnError);
    }

    /**
     * Generate deprecation information.
     * @since 2.3
     */
    @Console
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getDeprecation();

    /**
     * Same as {@link #getDeprecation()}. Kept so that Kotlin {@code isDeprecation = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsDeprecation() {
        return getDeprecation();
    }

    /**
     * Sets the deprecation.
     *
     * @since 2.3
     */
    public void setDeprecation(boolean deprecation) {
        getDeprecation().set(deprecation);
    }

    /**
     * Generate unchecked information.
     * @since 2.3
     */
    @Console
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getUnchecked();

    /**
     * Same as {@link #getUnchecked()}. Kept so that Kotlin {@code isUnchecked = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsUnchecked() {
        return getUnchecked();
    }

    /**
     * Sets the unchecked.
     *
     * @since 2.3
     */
    public void setUnchecked(boolean unchecked) {
        getUnchecked().set(unchecked);
    }

    /**
     * Generate debugging information.
     * Legal values: none, source, line, vars, notailcalls
     * @since 2.3
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract Property<String> getDebugLevel();

    /**
     * Sets the debug level.
     *
     * @since 2.3
     */
    public void setDebugLevel(@Nullable String debugLevel) {
        getDebugLevel().set(debugLevel);
    }

    /**
     * Run optimizations.
     * @since 2.3
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getOptimize();

    /**
     * Same as {@link #getOptimize()}. Kept so that Kotlin {@code isOptimize = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsOptimize() {
        return getOptimize();
    }

    /**
     * Sets the optimize.
     *
     * @since 2.3
     */
    public void setOptimize(boolean optimize) {
        getOptimize().set(optimize);
    }

    /**
     * Encoding of source files.
     * @since 2.3
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract Property<String> getEncoding();

    /**
     * Sets the encoding.
     *
     * @since 2.3
     */
    public void setEncoding(@Nullable String encoding) {
        getEncoding().set(encoding);
    }

    /**
     * Whether to force the compilation of all files.
     * Legal values:
     * - false (only compile modified files)
     * - true (always recompile all files)
     * @since 2.12
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getForce();

    /**
     * Same as {@link #getForce()}. Kept so that Kotlin {@code isForce = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsForce() {
        return getForce();
    }

    /**
     * Sets the force.
     *
     * @since 2.12
     */
    public void setForce(boolean force) {
        getForce().set(force);
    }

    /**
     * Additional parameters passed to the compiler.
     * Each parameter must start with '-'.
     *
     * @return The list of additional parameters.
     * @since 2.3
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract ListProperty<String> getAdditionalParameters();

    /**
     * Sets the additional parameters.
     * <p>
     * Setting this property will clear any previously set additional parameters.
     * @since 2.3
     */
    public void setAdditionalParameters(List<String> additionalParameters) {
        getAdditionalParameters().set(additionalParameters == null ? Collections.emptyList() : new ArrayList<>(additionalParameters));
    }

    /**
     * List files to be compiled.
     * @since 2.3
     */
    @Console
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getListFiles();

    /**
     * Same as {@link #getListFiles()}. Kept so that Kotlin {@code isListFiles = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsListFiles() {
        return getListFiles();
    }

    /**
     * Sets the list files.
     *
     * @since 2.3
     */
    public void setListFiles(boolean listFiles) {
        getListFiles().set(listFiles);
    }

    /**
     * Specifies the amount of logging.
     * Legal values:  none, verbose, debug
     * @since 2.3
     */
    @Console
    @ReplacesEagerProperty
    public abstract Property<String> getLoggingLevel();

    /**
     * Sets the logging level.
     *
     * @since 2.3
     */
    public void setLoggingLevel(String loggingLevel) {
        getLoggingLevel().set(loggingLevel);
    }

    /**
     * Phases of the compiler to log.
     * Legal values: namer, typer, pickler, uncurry, tailcalls, transmatch, explicitouter, erasure,
     * lambdalift, flatten, constructors, mixin, icode, jvm, terminal.
     * @since 2.3
     */
    @Console
    @ReplacesEagerProperty
    public abstract ListProperty<String> getLoggingPhases();

    /**
     * Sets the logging phases.
     *
     * @since 2.3
     */
    public void setLoggingPhases(List<String> loggingPhases) {
        getLoggingPhases().set(loggingPhases);
    }

    /**
     * Options for running the Scala compiler in a separate process.
     * @since 2.3
     */
    @Nested
    public ScalaForkOptions getForkOptions() {
        return forkOptions;
    }

    /**
     * Configure options for running the Scala compiler in a separate process.
     *
     * @since 8.11
     */
    public void forkOptions(Action<? super ScalaForkOptions> action) {
        action.execute(forkOptions);
    }

    /**
     * Options for incremental compilation of Scala code.
     * @since 2.3
     */
    @Nested
    public IncrementalCompileOptions getIncrementalOptions() {
        return incrementalOptions;
    }

    /**
     * Configure options for incremental compilation of Scala code.
     *
     * @since 8.11
     */
    public void incrementalOptions(Action<? super IncrementalCompileOptions> action) {
        action.execute(incrementalOptions);
    }

    /**
     * Keeps Scala compiler daemon alive across builds for faster build times
     *
     * @since 7.6
     */
    @Incubating
    @Input
    public abstract Property<KeepAliveMode> getKeepAliveMode();
}
