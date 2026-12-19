/*
 * Copyright 2010 the original author or authors.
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

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.process.BaseExecSpec;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.ExecResult;
import org.gradle.process.ExecSpec;
import org.gradle.process.ProcessForkOptions;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;

/**
 * Use {@link ExecActionFactory} (for core code) or {@link org.gradle.process.ExecOperations} (for plugin code) instead.
 *
 * TODO: We should remove setters and have abstract getters in Gradle 10 and configure builder in execute() method.
 */
public class DefaultExecAction implements ExecAction {

    private final ExecSpec execSpec;
    private final ClientExecHandleBuilder execHandleBuilder;

    @Inject
    public DefaultExecAction(
        ExecSpec execSpec,
        ClientExecHandleBuilder execHandleBuilder
    ) {
        this.execSpec = execSpec;
        this.execHandleBuilder = execHandleBuilder;
        // The defaults live on the handle builder
        execSpec.getStandardInput().convention(execHandleBuilder.getStandardInput());
        execSpec.getStandardOutput().convention(execHandleBuilder.getStandardOutput());
        execSpec.getErrorOutput().convention(execHandleBuilder.getErrorOutput());
    }

    @Override
    public ExecResult execute() {
        ExecHandle execHandle = buildHandle();
        ExecResult execResult = execHandle.start().waitForFinish();
        if (!getIgnoreExitValue().get()) {
            execResult.assertNormalExitValue();
        }
        return execResult;
    }


    @Override
    public ExecHandle buildHandle() {
        // Pass only the streams that were set: setting the default standard input on the builder changes how it is handled
        InputStream standardInput = execSpec.getStandardInput().get();
        if (standardInput != execHandleBuilder.getStandardInput()) {
            execHandleBuilder.setStandardInput(standardInput);
        }
        OutputStream standardOutput = execSpec.getStandardOutput().get();
        if (standardOutput != execHandleBuilder.getStandardOutput()) {
            execHandleBuilder.setStandardOutput(standardOutput);
        }
        OutputStream errorOutput = execSpec.getErrorOutput().get();
        if (errorOutput != execHandleBuilder.getErrorOutput()) {
            execHandleBuilder.setErrorOutput(errorOutput);
        }
        if (execSpec.getExecutable().isPresent()) {
            execHandleBuilder.setExecutable(execSpec.getExecutable().get());
        }
        if (execSpec.getWorkingDirectory().isPresent()) {
            execHandleBuilder.setWorkingDir(execSpec.getWorkingDirectory().get().getAsFile());
        }
        execHandleBuilder.setArgs(execSpec.getArgs().get());
        execHandleBuilder.getArgumentProviders().addAll(execSpec.getArgumentProviders().get());
        execHandleBuilder.setEnvironment(execSpec.getEnvironment().get());
        return execHandleBuilder.build();
    }

    @Override
    public Property<String> getExecutable() {
        return execSpec.getExecutable();
    }

    @Override
    public void setExecutable(String executable) {
        execSpec.setExecutable(executable);
    }

    @Override
    public void setExecutable(Object executable) {
        execSpec.setExecutable(executable);
    }

    @Override
    public ProcessForkOptions executable(Object executable) {
        execSpec.setExecutable(executable);
        return this;
    }

    @Override
    public DirectoryProperty getWorkingDirectory() {
        return execSpec.getWorkingDirectory();
    }

    @Override
    public File getWorkingDir() {
        return execSpec.getWorkingDirectory().get().getAsFile();
    }

    @Override
    public void setWorkingDir(File dir) {
        execSpec.setWorkingDir(dir);
    }

    @Override
    public void setWorkingDir(Object dir) {
        workingDir(dir);
    }

    @Override
    public ExecAction commandLine(Object... arguments) {
        execSpec.commandLine(arguments);
        return this;
    }

    @Override
    public ExecAction commandLine(Iterable<?> args) {
        execSpec.commandLine(args);
        return this;
    }

    @Override
    public void setCommandLine(List<String> args) {
        execSpec.commandLine(args);
    }

    @Override
    public void setCommandLine(Object... args) {
        execSpec.commandLine(args);
    }

    @Override
    public void setCommandLine(Iterable<?> args) {
        execSpec.commandLine(args);
    }

    @Override
    public ExecAction args(Object... args) {
        execSpec.args(args);
        return this;
    }

    @Override
    public ExecAction args(Iterable<?> args) {
        execSpec.args(args);
        return this;
    }

    @Override
    public ExecAction setArgs(List<String> arguments) {
        execSpec.setArgs(arguments);
        return this;
    }

    @Override
    public ExecAction setArgs(Iterable<?> arguments) {
        execSpec.setArgs(arguments);
        return this;
    }

    @Override
    public ListProperty<String> getArgs() {
        return execSpec.getArgs();
    }

    @Override
    public ListProperty<CommandLineArgumentProvider> getArgumentProviders() {
        return execSpec.getArgumentProviders();
    }

    @Override
    public ExecAction setIgnoreExitValue(boolean ignoreExitValue) {
        execSpec.setIgnoreExitValue(ignoreExitValue);
        return this;
    }

    @Override
    public Property<Boolean> getIgnoreExitValue() {
        return execSpec.getIgnoreExitValue();
    }

    @Override
    public ExecAction setStandardInput(InputStream inputStream) {
        execSpec.setStandardInput(inputStream);
        return this;
    }

    @Override
    public ExecAction workingDir(Object dir) {
        execSpec.workingDir(dir);
        return this;
    }

    @Override
    public MapProperty<String, Object> getEnvironment() {
        return execSpec.getEnvironment();
    }

    @Override
    public void setEnvironment(Map<String, ?> environmentVariables) {
        execSpec.setEnvironment(environmentVariables);
    }

    @Override
    public ExecAction environment(Map<String, ?> environmentVariables) {
        execSpec.environment(environmentVariables);
        return this;
    }

    @Override
    public ExecAction environment(String name, Object value) {
        execSpec.environment(name, value);
        return this;
    }

    @Override
    public Property<OutputStream> getStandardOutput() {
        return execSpec.getStandardOutput();
    }

    @Override
    public BaseExecSpec setErrorOutput(OutputStream outputStream) {
        execSpec.setErrorOutput(outputStream);
        return this;
    }

    @Override
    public Property<OutputStream> getErrorOutput() {
        return execSpec.getErrorOutput();
    }

    @Override
    public Provider<List<String>> getCommandLine() {
        return execSpec.getCommandLine();
    }

    @Override
    public Property<InputStream> getStandardInput() {
        return execSpec.getStandardInput();
    }

    @Override
    public ExecAction setStandardOutput(OutputStream outputStream) {
        execSpec.setStandardOutput(outputStream);
        return this;
    }

    @Override
    public ExecAction listener(ExecHandleListener listener) {
        execHandleBuilder.listener(listener);
        return this;
    }

    @Override
    public ExecAction copyTo(ProcessForkOptions options) {
        throw new UnsupportedOperationException("Copy to ProcessForkOptions is not supported for ExecAction");
    }
}
