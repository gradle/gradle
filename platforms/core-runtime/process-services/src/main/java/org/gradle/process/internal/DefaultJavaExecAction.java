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

import org.gradle.api.Action;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.file.FileCollectionFactory;
import org.gradle.api.internal.provider.DefaultListProperty;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.DefaultProvider;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.process.BaseExecSpec;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.ExecResult;
import org.gradle.process.JavaDebugOptions;
import org.gradle.process.JavaExecSpec;
import org.gradle.process.JavaForkOptions;
import org.gradle.process.ProcessForkOptions;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Use {@link ExecActionFactory} (for core code) or {@link org.gradle.process.ExecOperations} (for plugin code) instead.
 *
 * TODO: We should remove setters and have abstract getters in Gradle 10 and configure builder in execute() method.
 */
public class DefaultJavaExecAction implements JavaExecAction {

    private final JavaExecHandleBuilder javaExecHandleBuilder;
    private final Property<Boolean> ignoreExitValue = new DefaultProperty<>(PropertyHost.NO_OP, Boolean.class).convention(false);
    private final Property<InputStream> standardInput = new DefaultProperty<>(PropertyHost.NO_OP, InputStream.class);
    private final Property<OutputStream> standardOutput = new DefaultProperty<>(PropertyHost.NO_OP, OutputStream.class);
    private final Property<OutputStream> errorOutput = new DefaultProperty<>(PropertyHost.NO_OP, OutputStream.class);
    private final ListProperty<String> args = new DefaultListProperty<>(PropertyHost.NO_OP, String.class).convention(Collections.emptyList());
    private final ListProperty<CommandLineArgumentProvider> argumentProviders = new DefaultListProperty<>(PropertyHost.NO_OP, CommandLineArgumentProvider.class).convention(Collections.emptyList());
    private final ConfigurableFileCollection classpath;

    public DefaultJavaExecAction(JavaExecHandleBuilder javaExecHandleBuilder, FileCollectionFactory fileCollectionFactory) {
        this.javaExecHandleBuilder = javaExecHandleBuilder;
        this.classpath = fileCollectionFactory.configurableFiles("classpath");
        // The defaults live on the handle builder
        standardInput.convention(javaExecHandleBuilder.getStandardInput());
        standardOutput.convention(javaExecHandleBuilder.getStandardOutput());
        errorOutput.convention(javaExecHandleBuilder.getErrorOutput());
    }

    @Override
    public ExecResult execute() {
        applyStreams();
        javaExecHandleBuilder.setArgs(ExecArguments.allArguments(args, argumentProviders));
        javaExecHandleBuilder.setClasspath(classpath);
        ExecHandle execHandle = javaExecHandleBuilder.build();
        ExecResult execResult = execHandle.start().waitForFinish();
        if (!ignoreExitValue.get()) {
            execResult.assertNormalExitValue();
        }
        return execResult;
    }

    /**
     * Passes only the streams that were set: setting the default standard input on the builder changes how it is handled.
     */
    private void applyStreams() {
        InputStream standardInput = this.standardInput.get();
        if (standardInput != javaExecHandleBuilder.getStandardInput()) {
            javaExecHandleBuilder.setStandardInput(standardInput);
        }
        OutputStream standardOutput = this.standardOutput.get();
        if (standardOutput != javaExecHandleBuilder.getStandardOutput()) {
            javaExecHandleBuilder.setStandardOutput(standardOutput);
        }
        OutputStream errorOutput = this.errorOutput.get();
        if (errorOutput != javaExecHandleBuilder.getErrorOutput()) {
            javaExecHandleBuilder.setErrorOutput(errorOutput);
        }
    }

    @Override
    public ListProperty<String> getJvmArguments() {
        return javaExecHandleBuilder.getJvmArguments();
    }

    @Override
    public Property<String> getMainModule() {
        return javaExecHandleBuilder.getMainModule();
    }

    @Override
    public Property<String> getMainClass() {
        return javaExecHandleBuilder.getMainClass();
    }

    @Override
    public ListProperty<String> getArgs() {
        return args;
    }

    @Override
    public JavaExecSpec args(Object... args) {
        ExecArguments.add(this.args, args);
        return this;
    }

    @Override
    public JavaExecSpec args(Iterable<?> args) {
        ExecArguments.add(this.args, args);
        return this;
    }

    @Override
    public JavaExecSpec setArgs(List<String> args) {
        ExecArguments.set(this.args, args);
        return this;
    }

    @Override
    public JavaExecSpec setArgs(Iterable<?> args) {
        ExecArguments.set(this.args, args);
        return this;
    }

    @Override
    public ListProperty<CommandLineArgumentProvider> getArgumentProviders() {
        return argumentProviders;
    }

    @Override
    public JavaExecSpec classpath(Object... paths) {
        classpath.from(paths);
        return this;
    }

    @Override
    public ConfigurableFileCollection getClasspath() {
        return classpath;
    }

    @Override
    public JavaExecSpec setClasspath(FileCollection classpath) {
        this.classpath.setFrom(classpath);
        return this;
    }

    @Override
    public ModularitySpec getModularity() {
        return javaExecHandleBuilder.getModularity();
    }

    @Override
    public BaseExecSpec setIgnoreExitValue(boolean ignoreExitValue) {
        this.ignoreExitValue.set(ignoreExitValue);
        return this;
    }

    @Override
    public Property<Boolean> getIgnoreExitValue() {
        return ignoreExitValue;
    }

    @Override
    public BaseExecSpec setStandardInput(InputStream inputStream) {
        standardInput.set(DefaultExecSpec.checkStandardInput(inputStream));
        return this;
    }

    @Override
    public Property<InputStream> getStandardInput() {
        return standardInput;
    }

    @Override
    public BaseExecSpec setStandardOutput(OutputStream outputStream) {
        standardOutput.set(DefaultExecSpec.checkOutputStream(outputStream));
        return this;
    }

    @Override
    public Property<OutputStream> getStandardOutput() {
        return standardOutput;
    }

    @Override
    public BaseExecSpec setErrorOutput(OutputStream outputStream) {
        errorOutput.set(DefaultExecSpec.checkOutputStream(outputStream));
        return this;
    }

    @Override
    public Property<OutputStream> getErrorOutput() {
        return errorOutput;
    }

    @Override
    public Provider<List<String>> getCommandLine() {
        return new DefaultProvider<>(() -> {
            List<String> commandLine = new ArrayList<>();
            commandLine.add(javaExecHandleBuilder.getExecutable());
            commandLine.addAll(javaExecHandleBuilder.getAllJvmArgs(classpath));
            commandLine.addAll(ExecArguments.allArguments(args, argumentProviders));
            return commandLine;
        });
    }

    @Override
    public MapProperty<String, Object> getSystemProperties() {
        return javaExecHandleBuilder.getSystemProperties();
    }

    @Override
    public void setSystemProperties(Map<String, ? extends @Nullable Object> properties) {
        javaExecHandleBuilder.setSystemProperties(properties);
    }

    @Override
    public JavaForkOptions systemProperties(Map<String, ? extends @Nullable Object> properties) {
        javaExecHandleBuilder.systemProperties(properties);
        return this;
    }

    @Override
    public JavaForkOptions systemProperty(String name, @Nullable Object value) {
        javaExecHandleBuilder.systemProperty(name, value);
        return this;
    }

    @Override
    public Property<String> getDefaultCharacterEncoding() {
        return javaExecHandleBuilder.getDefaultCharacterEncoding();
    }

    @Override
    public void setDefaultCharacterEncoding(@Nullable String defaultCharacterEncoding) {
        javaExecHandleBuilder.setDefaultCharacterEncoding(defaultCharacterEncoding);
    }

    @Override
    public Property<String> getMinHeapSize() {
        return javaExecHandleBuilder.getMinHeapSize();
    }

    @Override
    public void setMinHeapSize(@Nullable String heapSize) {
        javaExecHandleBuilder.setMinHeapSize(heapSize);
    }

    @Override
    public Property<String> getMaxHeapSize() {
        return javaExecHandleBuilder.getMaxHeapSize();
    }

    @Override
    public void setMaxHeapSize(@Nullable String heapSize) {
        javaExecHandleBuilder.setMaxHeapSize(heapSize);
    }

    @Override
    public ListProperty<String> getJvmArgs() {
        return javaExecHandleBuilder.getJvmArgs();
    }

    @Override
    public void setJvmArgs(List<String> arguments) {
        javaExecHandleBuilder.setJvmArgs(arguments);
    }

    @Override
    public void setJvmArgs(Iterable<?> arguments) {
        javaExecHandleBuilder.setJvmArgs(arguments);
    }

    @Override
    public JavaForkOptions jvmArgs(Iterable<?> arguments) {
        javaExecHandleBuilder.jvmArgs(arguments);
        return this;
    }

    @Override
    public JavaForkOptions jvmArgs(Object... arguments) {
        javaExecHandleBuilder.jvmArgs(arguments);
        return this;
    }

    @Override
    public ListProperty<CommandLineArgumentProvider> getJvmArgumentProviders() {
        return javaExecHandleBuilder.getJvmArgumentProviders();
    }

    @Override
    public ConfigurableFileCollection getBootstrapClasspath() {
        return javaExecHandleBuilder.getBootstrapClasspath();
    }

    @Override
    public void setBootstrapClasspath(FileCollection classpath) {
        javaExecHandleBuilder.setBootstrapClasspath(classpath);
    }

    @Override
    public JavaForkOptions bootstrapClasspath(Object... classpath) {
        javaExecHandleBuilder.bootstrapClasspath(classpath);
        return this;
    }

    @Override
    public Property<Boolean> getEnableAssertions() {
        return javaExecHandleBuilder.getEnableAssertions();
    }

    @Override
    public void setEnableAssertions(boolean enabled) {
        javaExecHandleBuilder.setEnableAssertions(enabled);
    }

    @Override
    public Property<Boolean> getDebug() {
        return javaExecHandleBuilder.getDebug();
    }

    @Override
    public void setDebug(boolean enabled) {
        javaExecHandleBuilder.setDebug(enabled);
    }

    @Override
    public JavaDebugOptions getDebugOptions() {
        return javaExecHandleBuilder.getDebugOptions();
    }

    @Override
    public void debugOptions(Action<JavaDebugOptions> action) {
        javaExecHandleBuilder.debugOptions(action);
    }

    @Override
    public Provider<List<String>> getAllJvmArgs() {
        return new DefaultProvider<>(javaExecHandleBuilder::getAllJvmArgs);
    }

    @Override
    @Deprecated
    public void setAllJvmArgs(List<String> arguments) {
        throw new UnsupportedOperationException();
    }

    @Override
    @Deprecated
    public void setAllJvmArgs(Iterable<?> arguments) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Property<String> getExecutable() {
        return javaExecHandleBuilder.getExecutableProperty();
    }

    @Override
    public void setExecutable(String executable) {
        javaExecHandleBuilder.setExecutable(executable);
    }

    @Override
    public void setExecutable(Object executable) {
        javaExecHandleBuilder.setExecutable(executable);
    }

    @Override
    public ProcessForkOptions executable(Object executable) {
        javaExecHandleBuilder.setExecutable(executable);
        return this;
    }

    @Override
    public DirectoryProperty getWorkingDirectory() {
        return javaExecHandleBuilder.getWorkingDirectory();
    }

    @Override
    public File getWorkingDir() {
        return javaExecHandleBuilder.getWorkingDir();
    }

    @Override
    public void setWorkingDir(File dir) {
        javaExecHandleBuilder.setWorkingDir(dir);
    }

    @Override
    public void setWorkingDir(Object dir) {
        javaExecHandleBuilder.setWorkingDir(dir);
    }

    @Override
    public ProcessForkOptions workingDir(Object dir) {
        javaExecHandleBuilder.setWorkingDir(dir);
        return this;
    }

    @Override
    public MapProperty<String, Object> getEnvironment() {
        return javaExecHandleBuilder.getEnvironment();
    }

    @Override
    public void setEnvironment(Map<String, ?> environmentVariables) {
        javaExecHandleBuilder.setEnvironment(environmentVariables);
    }

    @Override
    public ProcessForkOptions environment(Map<String, ?> environmentVariables) {
        javaExecHandleBuilder.environment(environmentVariables);
        return this;
    }

    @Override
    public ProcessForkOptions environment(String name, Object value) {
        javaExecHandleBuilder.environment(name, value);
        return this;
    }

    @Override
    public JavaExecAction listener(ExecHandleListener listener) {
        javaExecHandleBuilder.listener(listener);
        return this;
    }

    @Override
    public ProcessForkOptions copyTo(ProcessForkOptions options) {
        throw new UnsupportedOperationException();
    }

    @Override
    public JavaForkOptions copyTo(JavaForkOptions options) {
        throw new UnsupportedOperationException();
    }
}
