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
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.ParametersAttachSupport;
import org.gradle.api.internal.tasks.compile.CompileOptionsAttacher;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Console;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.scala.IncrementalCompileOptions;
import org.gradle.api.tasks.scala.ScalaForkOptions;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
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

    // Called by AbstractScalaCompile, which is in the same package and is loaded by the same class loader
    static void attachToTask(BaseScalaCompileOptions options, BaseScalaCompileOptionsParameters parameters) {
        applyDefaults(parameters);
        options.attach(parameters);
    }

    private ScalaForkOptions forkOptions = getObjectFactory().newInstance(ScalaForkOptions.class);

    // The owner attaches the parameters object of its task. Options that nobody attached create their own on first use.
    @Nullable
    private BaseScalaCompileOptionsParameters optionsParameters;

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    // Read through @BackedByLazyProperty. Not named getParameters(), so it does not read like a sibling of getAdditionalParameters().
    private BaseScalaCompileOptionsParameters getOptionsParameters() {
        BaseScalaCompileOptionsParameters current = optionsParameters;
        if (current == null) {
            current = getObjectFactory().newInstance(BaseScalaCompileOptionsParameters.class);
            applyDefaults(current);
            attach(current);
        }
        return current;
    }

    private static void applyDefaults(BaseScalaCompileOptionsParameters parameters) {
        parameters.getFailOnError().convention(true);
        parameters.getDeprecation().convention(true);
        parameters.getUnchecked().convention(true);
        parameters.getOptimize().convention(false);
        parameters.getForce().convention(false);
        parameters.getAdditionalParameters().convention(Collections.emptyList());
        parameters.getListFiles().convention(false);
        // No value by default, while a convention can still apply
        parameters.getLoggingPhases().set((Iterable<String>) null);
    }

    private void attach(BaseScalaCompileOptionsParameters target) {
        BaseScalaCompileOptionsParameters previous = optionsParameters;
        if (previous != null) {
            ParametersAttachSupport.transferExplicitValues(previous, target, BaseScalaCompileOptionsParameters.class);
        }
        optionsParameters = target;
        CompileOptionsAttacher.attach(forkOptions, target.getForkOptions());
    }

    /**
     * Fail the build on compilation errors.
     * @since 2.3
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.failOnError")
    public boolean isFailOnError() {
        return getOptionsParameters().getFailOnError().get();
    }

    /**
     * Sets the fail on error.
     *
     * @since 2.3
     */
    public void setFailOnError(boolean failOnError) {
        getOptionsParameters().getFailOnError().set(failOnError);
    }

    /**
     * Generate deprecation information.
     * @since 2.3
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.deprecation")
    public boolean isDeprecation() {
        return getOptionsParameters().getDeprecation().get();
    }

    /**
     * Sets the deprecation.
     *
     * @since 2.3
     */
    public void setDeprecation(boolean deprecation) {
        getOptionsParameters().getDeprecation().set(deprecation);
    }

    /**
     * Generate unchecked information.
     * @since 2.3
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.unchecked")
    public boolean isUnchecked() {
        return getOptionsParameters().getUnchecked().get();
    }

    /**
     * Sets the unchecked.
     *
     * @since 2.3
     */
    public void setUnchecked(boolean unchecked) {
        getOptionsParameters().getUnchecked().set(unchecked);
    }

    /**
     * Generate debugging information.
     * Legal values: none, source, line, vars, notailcalls
     * @since 2.3
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.debugLevel")
    public String getDebugLevel() {
        return getOptionsParameters().getDebugLevel().getOrNull();
    }

    /**
     * Sets the debug level.
     *
     * @since 2.3
     */
    public void setDebugLevel(@Nullable String debugLevel) {
        EagerPropertySupport.setEager(getOptionsParameters().getDebugLevel(), debugLevel);
    }

    /**
     * Run optimizations.
     * @since 2.3
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.optimize")
    public boolean isOptimize() {
        return getOptionsParameters().getOptimize().get();
    }

    /**
     * Sets the optimize.
     *
     * @since 2.3
     */
    public void setOptimize(boolean optimize) {
        getOptionsParameters().getOptimize().set(optimize);
    }

    /**
     * Encoding of source files.
     * @since 2.3
     */
    @ToBeReplacedByLazyProperty
    @Nullable
    @Optional
    @Input
    @BackedByLazyProperty("optionsParameters.encoding")
    public String getEncoding() {
        return getOptionsParameters().getEncoding().getOrNull();
    }

    /**
     * Sets the encoding.
     *
     * @since 2.3
     */
    public void setEncoding(@Nullable String encoding) {
        EagerPropertySupport.setEager(getOptionsParameters().getEncoding(), encoding);
    }

    /**
     * Whether to force the compilation of all files.
     * Legal values:
     * - false (only compile modified files)
     * - true (always recompile all files)
     * @since 2.12
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.force")
    public boolean isForce() {
        return getOptionsParameters().getForce().get();
    }

    /**
     * Sets the force.
     *
     * @since 2.12
     */
    public void setForce(boolean force) {
        getOptionsParameters().getForce().set(force);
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
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.additionalParameters")
    public List<String> getAdditionalParameters() {
        return EagerPropertySupport.conventionKeepingView(getOptionsParameters().getAdditionalParameters());
    }

    /**
     * Sets the additional parameters.
     * <p>
     * Setting this property will clear any previously set additional parameters.
     * @since 2.3
     */
    public void setAdditionalParameters(List<String> additionalParameters) {
        EagerPropertySupport.setEager(
            getOptionsParameters().getAdditionalParameters(),
            additionalParameters == null ? Collections.<String>emptyList() : new ArrayList<>(additionalParameters)
        );
    }

    /**
     * List files to be compiled.
     * @since 2.3
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.listFiles")
    public boolean isListFiles() {
        return getOptionsParameters().getListFiles().get();
    }

    /**
     * Sets the list files.
     *
     * @since 2.3
     */
    public void setListFiles(boolean listFiles) {
        getOptionsParameters().getListFiles().set(listFiles);
    }

    /**
     * Specifies the amount of logging.
     * Legal values:  none, verbose, debug
     * @since 2.3
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.loggingLevel")
    public String getLoggingLevel() {
        return getOptionsParameters().getLoggingLevel().getOrNull();
    }

    /**
     * Sets the logging level.
     *
     * @since 2.3
     */
    public void setLoggingLevel(String loggingLevel) {
        EagerPropertySupport.setEager(getOptionsParameters().getLoggingLevel(), loggingLevel);
    }

    /**
     * Phases of the compiler to log.
     * Legal values: namer, typer, pickler, uncurry, tailcalls, transmatch, explicitouter, erasure,
     * lambdalift, flatten, constructors, mixin, icode, jvm, terminal.
     * @since 2.3
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.loggingPhases")
    public List<String> getLoggingPhases() {
        ListProperty<String> loggingPhases = getOptionsParameters().getLoggingPhases();
        return loggingPhases.isPresent() ? EagerPropertySupport.conventionKeepingView(loggingPhases) : null;
    }

    /**
     * Sets the logging phases.
     *
     * @since 2.3
     */
    public void setLoggingPhases(List<String> loggingPhases) {
        EagerPropertySupport.setEager(getOptionsParameters().getLoggingPhases(), loggingPhases);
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
        return getOptionsParameters().getIncrementalOptions();
    }

    /**
     * Configure options for incremental compilation of Scala code.
     *
     * @since 8.11
     */
    public void incrementalOptions(Action<? super IncrementalCompileOptions> action) {
        action.execute(getIncrementalOptions());
    }

    /**
     * Keeps Scala compiler daemon alive across builds for faster build times
     *
     * @since 7.6
     */
    @Incubating
    @Input
    public Property<KeepAliveMode> getKeepAliveMode() {
        return getOptionsParameters().getKeepAliveMode();
    }
}
