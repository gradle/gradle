/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.tasks.compile;

import com.google.common.annotations.VisibleForTesting;
import groovy.lang.Closure;
import org.gradle.api.JavaVersion;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.internal.file.temp.TemporaryFileProvider;
import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.internal.tasks.LazyTaskType;
import org.gradle.api.internal.tasks.TaskViews;
import org.gradle.api.internal.tasks.compile.CompileOptionsAdapter;
import org.gradle.api.internal.tasks.compile.DefaultJavaCompileSpec;
import org.gradle.api.internal.tasks.compile.HasCompileOptions;
import org.gradle.api.internal.tasks.compile.JavaCompileWork;
import org.gradle.api.internal.tasks.compile.incremental.IncrementalCompilerFactory;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.specs.Spec;
import org.gradle.api.specs.Specs;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.CompileClasspath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.SourceTask;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.util.PatternFilterable;
import org.gradle.internal.file.Deleter;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.jvm.JavaModuleDetector;
import org.gradle.jvm.toolchain.JavaCompiler;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.jvm.toolchain.JavaToolchainSpec;
import org.gradle.work.Incremental;
import org.gradle.work.InputChanges;
import org.gradle.work.NormalizeLineEndings;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Compiles Java source files.
 *
 * <pre class='autoTested'>
 *     plugins {
 *         id 'java'
 *     }
 *
 *     tasks.withType(JavaCompile).configureEach {
 *         //enable compilation in a separate daemon process
 *         options.fork = true
 *     }
 * </pre>
 * @since 1.2
 */
@CacheableTask
@LazyTaskType(org.gradle.api.tasks.compile.v2.JavaCompile.class)
public abstract class JavaCompile extends AbstractCompile implements HasCompileOptions {

    // The state is always in the lazy task. This object can be created without calling the constructor.
    private transient org.gradle.api.tasks.compile.v2.JavaCompile lazyTask;
    private transient CompileOptions options;
    private transient FileCollection stableSources;

    /**
     * Creates a new {@code JavaCompile}.
     *
     * @since 1.2
     */
    @SuppressWarnings("this-escape")
    public JavaCompile() {
        lazyTask();
    }

    private org.gradle.api.tasks.compile.v2.JavaCompile lazyTask() {
        if (lazyTask == null) {
            lazyTask = TaskViews.viewAs(this, org.gradle.api.tasks.compile.v2.JavaCompile.class);
        }
        return lazyTask;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Internal("tracked via stableSources")
    @ToBeReplacedByLazyProperty
    public FileTree getSource() {
        FileCollection source = EagerViews.get(lazyTask().getSource(), getObjectFactory());
        return (source == null ? getObjectFactory().fileCollection() : source).getAsFileTree().matching(lazyTask().getPatterns());
    }

    @Override
    public void setSource(FileTree source) {
        setSource((Object) source);
    }

    @Override
    public void setSource(Object source) {
        lazyTask().getSource().setFrom(source);
    }

    @Override
    public SourceTask source(@Nullable Object... sources) {
        lazyTask().getSource().from(sources);
        return this;
    }

    /**
     * Returns a copy of the patterns.
     */
    @Override
    @Internal
    protected PatternFilterable getPatternSet() {
        return lazyTask().getPatterns();
    }

    @Override
    public SourceTask include(String... includes) {
        lazyTask().include(includes);
        return this;
    }

    @Override
    public SourceTask include(Iterable<String> includes) {
        lazyTask().getIncludes().addAll(includes);
        return this;
    }

    @Override
    public SourceTask include(Spec<FileTreeElement> includeSpec) {
        lazyTask().include(includeSpec);
        return this;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public SourceTask include(Closure includeSpec) {
        lazyTask().include(Specs.<FileTreeElement>convertClosureToSpec(includeSpec));
        return this;
    }

    @Override
    public SourceTask exclude(String... excludes) {
        lazyTask().exclude(excludes);
        return this;
    }

    @Override
    public SourceTask exclude(Iterable<String> excludes) {
        lazyTask().getExcludes().addAll(excludes);
        return this;
    }

    @Override
    public SourceTask exclude(Spec<FileTreeElement> excludeSpec) {
        lazyTask().exclude(excludeSpec);
        return this;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public SourceTask exclude(Closure excludeSpec) {
        lazyTask().exclude(Specs.<FileTreeElement>convertClosureToSpec(excludeSpec));
        return this;
    }

    @Override
    @Internal
    @ToBeReplacedByLazyProperty
    public Set<String> getIncludes() {
        return EagerViews.get(lazyTask().getIncludes());
    }

    @Override
    public SourceTask setIncludes(Iterable<String> includes) {
        lazyTask().getIncludes().set(includes);
        return this;
    }

    @Override
    @Internal
    @ToBeReplacedByLazyProperty
    public Set<String> getExcludes() {
        return EagerViews.get(lazyTask().getExcludes());
    }

    @Override
    public SourceTask setExcludes(Iterable<String> excludes) {
        lazyTask().getExcludes().set(excludes);
        return this;
    }

    @Override
    public DirectoryProperty getDestinationDirectory() {
        return lazyTask().getDestinationDirectory();
    }

    @Override
    @Input
    @ToBeReplacedByLazyProperty
    public String getSourceCompatibility() {
        return lazyTask().getSourceCompatibility().getOrNull();
    }

    @Override
    public void setSourceCompatibility(String sourceCompatibility) {
        EagerViews.set(lazyTask().getSourceCompatibility(), sourceCompatibility);
    }

    @Override
    @Input
    @ToBeReplacedByLazyProperty
    public String getTargetCompatibility() {
        return lazyTask().getTargetCompatibility().getOrNull();
    }

    @Override
    public void setTargetCompatibility(String targetCompatibility) {
        EagerViews.set(lazyTask().getTargetCompatibility(), targetCompatibility);
    }

    /**
     * Configures the java compiler to be used to compile the Java source.
     *
     * @see JavaToolchainSpec
     * @since 6.7
     */
    @Nested
    public Property<JavaCompiler> getJavaCompiler() {
        return lazyTask().getJavaCompiler();
    }

    /**
     * Compile the sources, taking into account the changes reported by inputs.
     *
     * @since 6.0
     */
    @TaskAction
    protected void compile(InputChanges inputs) {
        createWork().compile(inputs);
    }

    @VisibleForTesting
    DefaultJavaCompileSpec createSpec() {
        return createWork().createSpec();
    }

    // Uses the getters of this type, because subclasses can override them
    private JavaCompileWork createWork() {
        return new JavaCompileWork(
            this,
            getServices(),
            getStableSources(),
            getClasspath(),
            getSourceCompatibility(),
            getTargetCompatibility(),
            getDestinationDirectory(),
            getJavaCompiler(),
            getModularity(),
            getOptions(),
            getPreviousCompilationData()
        );
    }

    /**
     * The previous compilation analysis. Internal use only.
     *
     * @since 7.1
     */
    @OutputFile
    protected File getPreviousCompilationData() {
        // Do not create the temporary folder, since that causes problems.
        return new File(getServices().get(TemporaryFileProvider.class).newTemporaryFile(getName()), "previous-compilation-data.bin");
    }

    @Input
    JavaVersion getJavaVersion() {
        return JavaVersion.toVersion(getJavaCompiler().get().getMetadata().getLanguageVersion().asInt());
    }

    /**
     * Returns the module path handling of this compile task.
     *
     * @since 6.4
     */
    @Nested
    public ModularitySpec getModularity() {
        return lazyTask().getModularity();
    }

    /**
     * Returns the compilation options.
     *
     * @return The compilation options.
     */
    @Nested
    @Override
    public CompileOptions getOptions() {
        if (options == null) {
            options = getObjectFactory().newInstance(CompileOptionsAdapter.class, lazyTask().getOptions());
        }
        return options;
    }

    @Override
    @CompileClasspath
    @Incremental
    @ToBeReplacedByLazyProperty
    public FileCollection getClasspath() {
        return EagerViews.get(lazyTask().getClasspath(), getObjectFactory());
    }

    @Override
    public void setClasspath(FileCollection configuration) {
        EagerViews.set(lazyTask().getClasspath(), configuration);
    }

    /**
     * The sources for incremental change detection.
     *
     * @since 6.0
     */
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @NormalizeLineEndings
    @PathSensitive(PathSensitivity.RELATIVE)
    @InputFiles
    protected FileCollection getStableSources() {
        if (stableSources == null) {
            stableSources = getObjectFactory().fileCollection().from((Callable<FileTree>) this::getSource);
        }
        return stableSources;
    }

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    @Inject
    protected abstract PropertyFactory getPropertyFactory();

    @Inject
    protected abstract JavaToolchainService getJavaToolchainService();

    @Inject
    protected abstract ProviderFactory getProviderFactory();

    @Inject
    protected abstract IncrementalCompilerFactory getIncrementalCompilerFactory();

    @Inject
    protected abstract JavaModuleDetector getJavaModuleDetector();

    @Inject
    protected abstract Deleter getDeleter();

    @Inject
    protected abstract ProjectLayout getProjectLayout();
}
