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

package org.gradle.process.internal;

import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.provider.ListProperty;
import org.gradle.process.BaseExecParameters;
import org.gradle.process.CommandLineArgumentProvider;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Where {@link DefaultExecSpec} and {@link DefaultJavaExecSpec} keep the values of {@link org.gradle.process.BaseExecSpec},
 * see {@link OptionStorage}.
 */
@NullMarked
final class BaseExecStorage {
    private OptionStorage<Boolean> ignoreExitValue = OptionStorage.inField(false);
    private OptionStorage<InputStream> standardInput = OptionStorage.inField(null);
    private OptionStorage<OutputStream> standardOutput = OptionStorage.inField(null);
    private OptionStorage<OutputStream> errorOutput = OptionStorage.inField(null);

    boolean isIgnoreExitValue() {
        return ignoreExitValue.required();
    }

    void setIgnoreExitValue(boolean ignoreExitValue) {
        this.ignoreExitValue.set(ignoreExitValue);
    }

    @Nullable
    InputStream getStandardInput() {
        return standardInput.get();
    }

    void setStandardInput(@Nullable InputStream inputStream) {
        if (inputStream == null) {
            throw new IllegalArgumentException("inputStream == null!");
        }
        standardInput.set(inputStream);
    }

    @Nullable
    OutputStream getStandardOutput() {
        return standardOutput.get();
    }

    void setStandardOutput(@Nullable OutputStream outputStream) {
        if (outputStream == null) {
            throw new IllegalArgumentException("outputStream == null!");
        }
        standardOutput.set(outputStream);
    }

    @Nullable
    OutputStream getErrorOutput() {
        return errorOutput.get();
    }

    void setErrorOutput(@Nullable OutputStream outputStream) {
        if (outputStream == null) {
            throw new IllegalArgumentException("outputStream == null!");
        }
        errorOutput.set(outputStream);
    }

    /**
     * Stores the values and the arguments in the given parameters object from now on. The current values become its conventions.
     */
    void attach(BaseExecParameters parameters, ProcessArgumentsSpec argumentsSpec) {
        ListProperty<String> args = parameters.getArgs();
        args.convention(argumentsSpec.getArgs());
        ListProperty<CommandLineArgumentProvider> argumentProviders = parameters.getArgumentProviders();
        List<CommandLineArgumentProvider> currentProviders = argumentsSpec.getArgumentProviders();
        if (!currentProviders.isEmpty()) {
            argumentProviders.convention(new ArrayList<>(currentProviders));
        }
        argumentsSpec.attach(new LazyArgumentList(args), EagerPropertySupport.conventionKeepingView(argumentProviders));
        ignoreExitValue = ignoreExitValue.movedTo(parameters.getIgnoreExitValue());
        standardInput = standardInput.movedTo(parameters.getStandardInput());
        standardOutput = standardOutput.movedTo(parameters.getStandardOutput());
        errorOutput = errorOutput.movedTo(parameters.getErrorOutput());
    }
}
