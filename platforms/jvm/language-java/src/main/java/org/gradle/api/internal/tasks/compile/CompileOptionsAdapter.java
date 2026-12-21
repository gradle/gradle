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

package org.gradle.api.internal.tasks.compile;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.api.tasks.compile.DebugOptions;
import org.gradle.api.tasks.compile.ForkOptions;
import org.gradle.internal.state.ModelObjectView;
import org.gradle.process.CommandLineArgumentProvider;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.util.List;

@NullMarked
public class CompileOptionsAdapter extends CompileOptions implements ModelObjectView {
    private final org.gradle.api.tasks.compile.v2.CompileOptions lazy;
    private final ObjectFactory objects;
    private final DebugOptions debugOptions;
    private final ForkOptions forkOptions;

    @Inject
    public CompileOptionsAdapter(ObjectFactory objects, org.gradle.api.tasks.compile.v2.CompileOptions lazy) {
        super(objects);
        this.lazy = lazy;
        this.objects = objects;
        this.debugOptions = objects.newInstance(DebugOptionsAdapter.class, lazy.getDebugOptions());
        this.forkOptions = objects.newInstance(ForkOptionsAdapter.class, lazy.getForkOptions());
    }

    @Override
    public boolean isFailOnError() {
        return lazy.getFailOnError().get();
    }

    @Override
    public void setFailOnError(boolean value) {
        lazy.getFailOnError().set(value);
    }

    @Override
    public boolean isVerbose() {
        return lazy.getVerbose().get();
    }

    @Override
    public void setVerbose(boolean value) {
        lazy.getVerbose().set(value);
    }

    @Override
    public boolean isListFiles() {
        return lazy.getListFiles().get();
    }

    @Override
    public void setListFiles(boolean value) {
        lazy.getListFiles().set(value);
    }

    @Override
    public boolean isDeprecation() {
        return lazy.getDeprecation().get();
    }

    @Override
    public void setDeprecation(boolean value) {
        lazy.getDeprecation().set(value);
    }

    @Override
    public boolean isWarnings() {
        return lazy.getWarnings().get();
    }

    @Override
    public void setWarnings(boolean value) {
        lazy.getWarnings().set(value);
    }

    @Override
    public boolean isDebug() {
        return lazy.getDebug().get();
    }

    @Override
    public void setDebug(boolean value) {
        lazy.getDebug().set(value);
    }

    @Override
    public boolean isFork() {
        return lazy.getFork().get();
    }

    @Override
    public void setFork(boolean value) {
        lazy.getFork().set(value);
    }

    @Override
    public boolean isIncremental() {
        return lazy.getIncremental().get();
    }

    @Override
    public CompileOptions setIncremental(boolean value) {
        lazy.getIncremental().set(value);
        return this;
    }

    @Override
    public @Nullable String getEncoding() {
        return lazy.getEncoding().getOrNull();
    }

    @Override
    public void setEncoding(@Nullable String value) {
        EagerViews.set(lazy.getEncoding(), value);
    }

    @Override
    public @Nullable String getExtensionDirs() {
        return lazy.getExtensionDirs().getOrNull();
    }

    @Override
    public void setExtensionDirs(@Nullable String value) {
        EagerViews.set(lazy.getExtensionDirs(), value);
    }

    @Override
    public DebugOptions getDebugOptions() {
        return debugOptions;
    }

    @Override
    public ForkOptions getForkOptions() {
        return forkOptions;
    }

    @Override
    public List<String> getCompilerArgs() {
        return EagerViews.get(lazy.getCompilerArgs());
    }

    @Override
    public void setCompilerArgs(List<String> value) {
        EagerViews.set(lazy.getCompilerArgs(), value);
    }

    @Override
    public List<CommandLineArgumentProvider> getCompilerArgumentProviders() {
        return EagerViews.get(lazy.getCompilerArgumentProviders());
    }

    @Override
    public @Nullable FileCollection getBootstrapClasspath() {
        return EagerViews.get(lazy.getBootstrapClasspath(), objects);
    }

    @Override
    public void setBootstrapClasspath(@Nullable FileCollection value) {
        EagerViews.set(lazy.getBootstrapClasspath(), value);
    }

    @Override
    public @Nullable FileCollection getSourcepath() {
        return EagerViews.get(lazy.getSourcepath(), objects);
    }

    @Override
    public void setSourcepath(@Nullable FileCollection value) {
        EagerViews.set(lazy.getSourcepath(), value);
    }

    @Override
    public @Nullable FileCollection getAnnotationProcessorPath() {
        return EagerViews.get(lazy.getAnnotationProcessorPath(), objects);
    }

    @Override
    public void setAnnotationProcessorPath(@Nullable FileCollection value) {
        EagerViews.set(lazy.getAnnotationProcessorPath(), value);
    }

    @Override
    public Property<Boolean> getIncrementalAfterFailure() {
        return lazy.getIncrementalAfterFailure();
    }

    @Override
    public Property<Integer> getRelease() {
        return lazy.getRelease();
    }

    @Override
    public Property<String> getJavaModuleVersion() {
        return lazy.getJavaModuleVersion();
    }

    @Override
    public Property<String> getJavaModuleMainClass() {
        return lazy.getJavaModuleMainClass();
    }

    @Override
    public DirectoryProperty getGeneratedSourceOutputDirectory() {
        return lazy.getGeneratedSourceOutputDirectory();
    }

    @Override
    public DirectoryProperty getHeaderOutputDirectory() {
        return lazy.getHeaderOutputDirectory();
    }
}
