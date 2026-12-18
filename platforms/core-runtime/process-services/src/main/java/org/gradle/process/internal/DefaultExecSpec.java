/*
 * Copyright 2020 the original author or authors.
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

import com.google.common.collect.Lists;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.internal.file.PathToFileResolver;
import org.gradle.process.BaseExecSpec;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.ExecSpec;

import javax.inject.Inject;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;


public class DefaultExecSpec extends DefaultProcessForkOptions implements ExecSpec {

    private final Property<Boolean> ignoreExitValue;
    private final Property<InputStream> standardInput;
    private final Property<OutputStream> standardOutput;
    private final Property<OutputStream> errorOutput;
    private final ListProperty<String> args;
    private final ListProperty<CommandLineArgumentProvider> argumentProviders;

    @Inject
    @SuppressWarnings("this-escape")
    public DefaultExecSpec(ObjectFactory objectFactory, PathToFileResolver resolver) {
        super(objectFactory, resolver);
        this.ignoreExitValue = objectFactory.property(Boolean.class).convention(false);
        this.standardInput = objectFactory.property(InputStream.class);
        this.standardOutput = objectFactory.property(OutputStream.class);
        this.errorOutput = objectFactory.property(OutputStream.class);
        this.args = objectFactory.listProperty(String.class).convention(Collections.emptyList());
        this.argumentProviders = objectFactory.listProperty(CommandLineArgumentProvider.class).convention(Collections.emptyList());
    }

    public void copyTo(ExecSpec targetSpec) {
        // Fork options
        super.copyTo(targetSpec);
        // BaseExecSpec
        copyBaseExecSpecTo(this, targetSpec);
        // ExecSpec
        targetSpec.setArgs(getArgs().get());
        targetSpec.getArgumentProviders().addAll(getArgumentProviders().get());
    }

    static void copyBaseExecSpecTo(BaseExecSpec source, BaseExecSpec target) {
        target.setIgnoreExitValue(source.getIgnoreExitValue().get());
        if (source.getStandardInput().isPresent()) {
            target.setStandardInput(source.getStandardInput().get());
        }
        if (source.getStandardOutput().isPresent()) {
            target.setStandardOutput(source.getStandardOutput().get());
        }
        if (source.getErrorOutput().isPresent()) {
            target.setErrorOutput(source.getErrorOutput().get());
        }
    }

    static InputStream checkStandardInput(InputStream inputStream) {
        if (inputStream == null) {
            throw new IllegalArgumentException("inputStream == null!");
        }
        return inputStream;
    }

    static OutputStream checkOutputStream(OutputStream outputStream) {
        if (outputStream == null) {
            throw new IllegalArgumentException("outputStream == null!");
        }
        return outputStream;
    }

    @Override
    public Provider<List<String>> getCommandLine() {
        return ExecArguments.commandLine(getExecutable(), getArgs(), getArgumentProviders());
    }

    @Override
    public ExecSpec commandLine(Object... arguments) {
        commandLine(Arrays.asList(arguments));
        return this;
    }

    @Override
    public ExecSpec commandLine(Iterable<?> args) {
        List<Object> argsList = Lists.newArrayList(args);
        setExecutable(argsList.get(0));
        setArgs(argsList.subList(1, argsList.size()));
        return this;
    }

    @Override
    public void setCommandLine(List<String> args) {
        commandLine(args);
    }

    @Override
    public void setCommandLine(Object... args) {
        commandLine(args);
    }

    @Override
    public void setCommandLine(Iterable<?> args) {
        commandLine(args);
    }

    @Override
    public ExecSpec args(Object... args) {
        ExecArguments.add(getArgs(), args);
        return this;
    }

    @Override
    public ExecSpec args(Iterable<?> args) {
        ExecArguments.add(getArgs(), args);
        return this;
    }

    @Override
    public ExecSpec setArgs(List<String> arguments) {
        ExecArguments.set(getArgs(), arguments);
        return this;
    }

    @Override
    public ExecSpec setArgs(Iterable<?> arguments) {
        ExecArguments.set(getArgs(), arguments);
        return this;
    }

    @Override
    public ListProperty<String> getArgs() {
        return args;
    }

    @Override
    public ListProperty<CommandLineArgumentProvider> getArgumentProviders() {
        return argumentProviders;
    }

    @Override
    public ExecSpec setIgnoreExitValue(boolean ignoreExitValue) {
        getIgnoreExitValue().set(ignoreExitValue);
        return this;
    }

    @Override
    public Property<Boolean> getIgnoreExitValue() {
        return ignoreExitValue;
    }

    @Override
    public BaseExecSpec setStandardInput(InputStream inputStream) {
        getStandardInput().set(checkStandardInput(inputStream));
        return this;
    }

    @Override
    public Property<InputStream> getStandardInput() {
        return standardInput;
    }

    @Override
    public BaseExecSpec setStandardOutput(OutputStream outputStream) {
        getStandardOutput().set(checkOutputStream(outputStream));
        return this;
    }

    @Override
    public Property<OutputStream> getStandardOutput() {
        return standardOutput;
    }

    @Override
    public BaseExecSpec setErrorOutput(OutputStream outputStream) {
        getErrorOutput().set(checkOutputStream(outputStream));
        return this;
    }

    @Override
    public Property<OutputStream> getErrorOutput() {
        return errorOutput;
    }
}
