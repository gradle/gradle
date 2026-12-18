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

package org.gradle.process;

import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.jspecify.annotations.NullMarked;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * The lazy form of the {@link BaseExecSpec} of a task that runs a process, and of the arguments of the process.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface BaseExecParameters extends ProcessForkParameters {

    /**
     * The arguments of the process, without the arguments of the argument providers.
     *
     * @see ExecSpec#getArgs()
     * @see JavaExecSpec#getArgs()
     * @since 10.0.0
     */
    ListProperty<String> getArgs();

    /**
     * The providers of further arguments of the process.
     *
     * @see ExecSpec#getArgumentProviders()
     * @see JavaExecSpec#getArgumentProviders()
     * @since 10.0.0
     */
    ListProperty<CommandLineArgumentProvider> getArgumentProviders();

    /**
     * Whether a non-zero exit value of the process is ignored.
     *
     * @see BaseExecSpec#isIgnoreExitValue()
     * @since 10.0.0
     */
    Property<Boolean> getIgnoreExitValue();

    /**
     * The stream that the process reads its standard input from. No value means an empty stream.
     *
     * @see BaseExecSpec#getStandardInput()
     * @since 10.0.0
     */
    Property<InputStream> getStandardInput();

    /**
     * The stream that the standard output of the process is written to. No value means the output of Gradle.
     *
     * @see BaseExecSpec#getStandardOutput()
     * @since 10.0.0
     */
    Property<OutputStream> getStandardOutput();

    /**
     * The stream that the error output of the process is written to. No value means the error output of Gradle.
     *
     * @see BaseExecSpec#getErrorOutput()
     * @since 10.0.0
     */
    Property<OutputStream> getErrorOutput();

    /**
     * The result of the process. It has a value once the task has run.
     *
     * <p>The same object as {@code getExecutionResult()} of the task.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    Provider<ExecResult> getExecutionResult();
}
