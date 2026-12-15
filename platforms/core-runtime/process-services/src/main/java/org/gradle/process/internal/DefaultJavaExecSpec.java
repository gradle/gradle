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
import org.gradle.internal.file.PathToFileResolver;
import org.gradle.internal.jvm.DefaultModularitySpec;
import org.gradle.process.BaseExecParameters;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.JavaExecSpec;
import org.gradle.process.JavaForkParameters;

import javax.inject.Inject;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.gradle.process.internal.DefaultExecSpec.copyBaseExecSpecTo;


public class DefaultJavaExecSpec extends DefaultJavaForkOptions implements JavaExecSpec, ProcessArgumentsSpec.HasExecutable {

    private final BaseExecStorage baseExec = new BaseExecStorage();
    private final ProcessArgumentsSpec argumentsSpec = new ProcessArgumentsSpec(this);

    private final Property<String> mainClass;
    private final Property<String> mainModule;
    private final ModularitySpec modularity;
    private ListProperty<String> jvmArguments;

    private FileCollectionStorage classpath;

    @Inject
    @SuppressWarnings("this-escape")
    public DefaultJavaExecSpec(
        ObjectFactory objectFactory,
        PathToFileResolver resolver,
        FileCollectionFactory fileCollectionFactory
    ) {
        super(objectFactory, resolver, fileCollectionFactory);
        this.jvmArguments = objectFactory.listProperty(String.class);
        this.mainClass = objectFactory.property(String.class);
        this.mainModule = objectFactory.property(String.class);
        this.modularity = objectFactory.newInstance(DefaultModularitySpec.class);
        this.classpath = FileCollectionStorage.createdOnUse(fileCollectionFactory, "classpath");
    }

    /**
     * Stores the spec in the given parameters object of a task from now on. The current values become its conventions.
     *
     * <p>The JVM arguments of the task are {@link #getJvmArguments()}. They move to {@code getJvmArgs()} of the parameters object.
     * The extra JVM arguments of the options stay in a plain list: the task fills it from the JVM arguments when it runs.</p>
     */
    public <T extends JavaForkParameters & BaseExecParameters> void attach(T parameters, ConfigurableFileCollection classpath) {
        attach(parameters, (ListProperty<String>) null);
        baseExec.attach(parameters, argumentsSpec);
        ListProperty<String> jvmArgs = parameters.getJvmArgs();
        jvmArgs.convention(jvmArguments);
        jvmArguments = jvmArgs;
        ConfigurableFileCollection currentClasspath = this.classpath.getIfCreated();
        if (currentClasspath != null) {
            classpath.convention(currentClasspath);
        }
        this.classpath = FileCollectionStorage.in(classpath);
    }

    public void copyTo(JavaExecSpec targetSpec) {
        // JavaExecSpec
        targetSpec.setArgs(getArgs());
        targetSpec.getArgumentProviders().addAll(getArgumentProviders());
        targetSpec.getMainClass().set(getMainClass());
        targetSpec.getMainModule().set(getMainModule());
        targetSpec.getModularity().getInferModulePath().set(getModularity().getInferModulePath());
        targetSpec.classpath(getClasspath());
        // BaseExecSpec
        copyBaseExecSpecTo(this, targetSpec);
        // Java fork options
        super.copyTo(targetSpec);
    }

    @Override
    public List<String> getCommandLine() {
        return argumentsSpec.getCommandLine();
    }

    @Override
    public JavaExecSpec args(Object... args) {
        argumentsSpec.args(args);
        return this;
    }

    @Override
    public JavaExecSpec args(Iterable<?> args) {
        argumentsSpec.args(args);
        return this;
    }

    @Override
    public JavaExecSpec setArgs(List<String> arguments) {
        argumentsSpec.setArgs(arguments);
        return this;
    }

    @Override
    public JavaExecSpec setArgs(Iterable<?> arguments) {
        argumentsSpec.setArgs(arguments);
        return this;
    }

    @Override
    public List<String> getArgs() {
        return argumentsSpec.getArgs();
    }

    @Override
    public List<CommandLineArgumentProvider> getArgumentProviders() {
        return argumentsSpec.getArgumentProviders();
    }

    @Override
    public JavaExecSpec classpath(Object... paths) {
        this.classpath.get().from(paths);
        return this;
    }

    @Override
    public FileCollection getClasspath() {
        return classpath.get();
    }

    @Override
    public JavaExecSpec setClasspath(FileCollection classpath) {
        this.classpath.replace(classpath);
        return this;
    }

    @Override
    public boolean isIgnoreExitValue() {
        return baseExec.isIgnoreExitValue();
    }

    @Override
    public JavaExecSpec setIgnoreExitValue(boolean ignoreExitValue) {
        baseExec.setIgnoreExitValue(ignoreExitValue);
        return this;
    }

    @Override
    public InputStream getStandardInput() {
        return baseExec.getStandardInput();
    }

    @Override
    public JavaExecSpec setStandardInput(InputStream standardInput) {
        baseExec.setStandardInput(standardInput);
        return this;
    }

    @Override
    public OutputStream getStandardOutput() {
        return baseExec.getStandardOutput();
    }

    @Override
    public JavaExecSpec setStandardOutput(OutputStream standardOutput) {
        baseExec.setStandardOutput(standardOutput);
        return this;
    }

    @Override
    public OutputStream getErrorOutput() {
        return baseExec.getErrorOutput();
    }

    @Override
    public JavaExecSpec setErrorOutput(OutputStream errorOutput) {
        baseExec.setErrorOutput(errorOutput);
        return this;
    }

    @Override
    public List<String> getAllJvmArgs() {
        List<String> allJvmArgs = new ArrayList<>(super.getAllJvmArgs());
        allJvmArgs.addAll(getJvmArguments().get());
        return Collections.unmodifiableList(allJvmArgs);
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
