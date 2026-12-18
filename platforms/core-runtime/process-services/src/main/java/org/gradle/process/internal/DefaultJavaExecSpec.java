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

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.file.FileCollectionFactory;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.internal.file.PathToFileResolver;
import org.gradle.internal.jvm.DefaultModularitySpec;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.JavaExecSpec;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.inject.Inject;

import static org.gradle.process.internal.DefaultExecSpec.checkOutputStream;
import static org.gradle.process.internal.DefaultExecSpec.checkStandardInput;
import static org.gradle.process.internal.DefaultExecSpec.copyBaseExecSpecTo;


public class DefaultJavaExecSpec extends DefaultJavaForkOptions implements JavaExecSpec {

    private final Property<Boolean> ignoreExitValue;
    private final Property<InputStream> standardInput;
    private final Property<OutputStream> standardOutput;
    private final Property<OutputStream> errorOutput;
    private final ListProperty<String> args;
    private final ListProperty<CommandLineArgumentProvider> argumentProviders;

    private final Property<String> mainClass;
    private final Property<String> mainModule;
    private final ModularitySpec modularity;
    private final ListProperty<String> jvmArguments;
    private final ConfigurableFileCollection classpath;

    @Inject
    @SuppressWarnings("this-escape")
    public DefaultJavaExecSpec(
        ObjectFactory objectFactory,
        PathToFileResolver resolver,
        FileCollectionFactory fileCollectionFactory
    ) {
        super(objectFactory, resolver, fileCollectionFactory);
        this.ignoreExitValue = objectFactory.property(Boolean.class).convention(false);
        this.standardInput = objectFactory.property(InputStream.class);
        this.standardOutput = objectFactory.property(OutputStream.class);
        this.errorOutput = objectFactory.property(OutputStream.class);
        this.args = objectFactory.listProperty(String.class).convention(Collections.emptyList());
        this.argumentProviders = objectFactory.listProperty(CommandLineArgumentProvider.class).convention(Collections.emptyList());
        this.jvmArguments = objectFactory.listProperty(String.class);
        this.mainClass = objectFactory.property(String.class);
        this.mainModule = objectFactory.property(String.class);
        this.modularity = objectFactory.newInstance(DefaultModularitySpec.class);
        this.classpath = fileCollectionFactory.configurableFiles("classpath");
    }

    public void copyTo(JavaExecSpec targetSpec) {
        copyTo(targetSpec, getJvmArgs().get());
    }

    /**
     * Copies this spec to the target, with the given JVM arguments in place of {@link #getJvmArgs()}.
     */
    public void copyTo(JavaExecSpec targetSpec, Iterable<?> jvmArguments) {
        // JavaExecSpec
        targetSpec.setArgs(getArgs().get());
        targetSpec.getArgumentProviders().addAll(getArgumentProviders().get());
        targetSpec.getMainClass().set(getMainClass());
        targetSpec.getMainModule().set(getMainModule());
        targetSpec.getModularity().getInferModulePath().set(getModularity().getInferModulePath());
        targetSpec.classpath(getClasspath());
        // BaseExecSpec
        copyBaseExecSpecTo(this, targetSpec);
        // Java fork options
        super.copyTo(targetSpec, jvmArguments);
    }

    @Override
    public Provider<List<String>> getCommandLine() {
        return ExecArguments.commandLine(getExecutable(), getArgs(), getArgumentProviders());
    }

    @Override
    public JavaExecSpec args(Object... args) {
        ExecArguments.add(getArgs(), args);
        return this;
    }

    @Override
    public JavaExecSpec args(Iterable<?> args) {
        ExecArguments.add(getArgs(), args);
        return this;
    }

    @Override
    public JavaExecSpec setArgs(List<String> arguments) {
        ExecArguments.set(getArgs(), arguments);
        return this;
    }

    @Override
    public JavaExecSpec setArgs(Iterable<?> arguments) {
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
    public JavaExecSpec classpath(Object... paths) {
        this.classpath.from(paths);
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
    public Property<Boolean> getIgnoreExitValue() {
        return ignoreExitValue;
    }

    @Override
    public JavaExecSpec setIgnoreExitValue(boolean ignoreExitValue) {
        getIgnoreExitValue().set(ignoreExitValue);
        return this;
    }

    @Override
    public Property<InputStream> getStandardInput() {
        return standardInput;
    }

    @Override
    public JavaExecSpec setStandardInput(InputStream standardInput) {
        getStandardInput().set(checkStandardInput(standardInput));
        return this;
    }

    @Override
    public Property<OutputStream> getStandardOutput() {
        return standardOutput;
    }

    @Override
    public JavaExecSpec setStandardOutput(OutputStream standardOutput) {
        getStandardOutput().set(checkOutputStream(standardOutput));
        return this;
    }

    @Override
    public Property<OutputStream> getErrorOutput() {
        return errorOutput;
    }

    @Override
    public JavaExecSpec setErrorOutput(OutputStream errorOutput) {
        getErrorOutput().set(checkOutputStream(errorOutput));
        return this;
    }

    @Override
    public Provider<List<String>> getAllJvmArgs() {
        return super.getAllJvmArgs().zip(getJvmArguments(), (allJvmArgs, jvmArguments) -> {
            List<String> result = new ArrayList<>(allJvmArgs);
            result.addAll(jvmArguments);
            return Collections.unmodifiableList(result);
        });
    }

    @Override
    @Deprecated
    public void setAllJvmArgs(List<String> arguments) {
        getJvmArguments().empty();
        super.setAllJvmArgs(arguments);
    }

    @Override
    @Deprecated
    public void setAllJvmArgs(Iterable<?> arguments) {
        getJvmArguments().empty();
        super.setAllJvmArgs(arguments);
    }

    @Override
    public ListProperty<String> getJvmArguments() {
        return jvmArguments;
    }

    @Override
    public Property<String> getMainClass() {
        return mainClass;
    }

    @Override
    public Property<String> getMainModule() {
        return mainModule;
    }

    @Override
    public ModularitySpec getModularity() {
        return modularity;
    }
}
