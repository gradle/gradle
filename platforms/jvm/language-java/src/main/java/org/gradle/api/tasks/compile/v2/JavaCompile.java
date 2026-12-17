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

package org.gradle.api.tasks.compile.v2;

import org.gradle.api.DefaultTask;
import org.gradle.api.Incubating;
import org.gradle.api.JavaVersion;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.internal.file.temp.TemporaryFileProvider;
import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.internal.tasks.EagerTaskType;
import org.gradle.api.internal.tasks.compile.CompileOptionsAdapter;
import org.gradle.api.internal.tasks.compile.CompilerForkUtils;
import org.gradle.api.internal.tasks.compile.JavaCompileExecutableUtils;
import org.gradle.api.internal.tasks.compile.JavaCompileWork;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.CompileClasspath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.util.PatternFilterable;
import org.gradle.api.tasks.util.PatternSet;
import org.gradle.api.tasks.util.internal.PatternSetFactory;
import org.gradle.internal.jvm.DefaultModularitySpec;
import org.gradle.jvm.toolchain.JavaCompiler;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.work.Incremental;
import org.gradle.work.InputChanges;
import org.gradle.work.NormalizeLineEndings;

import java.io.File;
import java.util.concurrent.Callable;

/**
 * Compiles Java source files.
 *
 * @since 10.0.0
 */
@Incubating
@CacheableTask
@EagerTaskType(org.gradle.api.tasks.compile.JavaCompile.class)
public abstract class JavaCompile extends DefaultTask {

    private final FileCollection stableSources;
    private final ModularitySpec modularity;
    private final PatternSet specPatterns;

    /**
     * Creates a new {@code JavaCompile}.
     *
     * @since 10.0.0
     */
    @SuppressWarnings("this-escape")
    public JavaCompile() {
        ObjectFactory objectFactory = getServices().get(ObjectFactory.class);
        this.stableSources = objectFactory.fileCollection().from((Callable<FileTree>) this::getMatchingSource);
        this.modularity = objectFactory.newInstance(DefaultModularitySpec.class);
        this.specPatterns = getServices().get(PatternSetFactory.class).createPatternSet();

        JavaToolchainService javaToolchainService = getServices().get(JavaToolchainService.class);
        PropertyFactory propertyFactory = getServices().get(PropertyFactory.class);
        getJavaCompiler().convention(getServices().get(ProviderFactory.class)
            .provider(() -> JavaCompileExecutableUtils.getExecutableOverrideToolchainSpec(getOptions(), propertyFactory))
            .flatMap(javaToolchainService::compilerFor)
            .orElse(javaToolchainService.compilerFor(it -> {})));
        getJavaCompiler().finalizeValueOnRead();

        getOptions().getIncrementalAfterFailure().convention(true);
        CompilerForkUtils.doNotCacheIfForkingViaExecutable(getOptions(), getOutputs());
    }

    /**
     * The source files, before {@link #getIncludes()} and {@link #getExcludes()} are applied.
     *
     * @since 10.0.0
     */
    @Internal("tracked via stableSources")
    public abstract ConfigurableFileCollection getSource();

    /**
     * The ANT style patterns of the source files to include. All files are included when there are no includes.
     *
     * @since 10.0.0
     */
    @Internal("tracked via stableSources")
    public abstract SetProperty<String> getIncludes();

    /**
     * The ANT style patterns of the source files to exclude.
     *
     * @since 10.0.0
     */
    @Internal("tracked via stableSources")
    public abstract SetProperty<String> getExcludes();

    /**
     * Adds ANT style patterns to {@link #getIncludes()}.
     *
     * @since 10.0.0
     */
    public void include(String... patterns) {
        getIncludes().addAll(patterns);
    }

    /**
     * Adds a condition for the source files to include.
     *
     * @since 10.0.0
     */
    public void include(Spec<FileTreeElement> spec) {
        specPatterns.include(spec);
    }

    /**
     * Adds ANT style patterns to {@link #getExcludes()}.
     *
     * @since 10.0.0
     */
    public void exclude(String... patterns) {
        getExcludes().addAll(patterns);
    }

    /**
     * Adds a condition for the source files to exclude.
     *
     * @since 10.0.0
     */
    public void exclude(Spec<FileTreeElement> spec) {
        specPatterns.exclude(spec);
    }

    /**
     * The files of {@link #getSource()} that match the includes and excludes.
     *
     * @since 10.0.0
     */
    @Internal("tracked via stableSources")
    public FileTree getMatchingSource() {
        return getSource().getAsFileTree().matching(getPatterns());
    }

    /**
     * A copy of the includes and excludes. Internal use only.
     *
     * @since 10.0.0
     */
    @Internal("tracked via stableSources")
    public PatternFilterable getPatterns() {
        PatternSet patterns = getServices().get(PatternSetFactory.class).createPatternSet();
        patterns.copyFrom(specPatterns);
        patterns.include(getIncludes().get());
        patterns.exclude(getExcludes().get());
        return patterns;
    }

    /**
     * The classpath to compile the source files against.
     *
     * @since 10.0.0
     */
    @Incremental
    @CompileClasspath
    public abstract ConfigurableFileCollection getClasspath();

    /**
     * The Java language level of the source files.
     *
     * @since 10.0.0
     */
    @Input
    public abstract Property<String> getSourceCompatibility();

    /**
     * The target JVM to generate the {@code .class} files for.
     *
     * @since 10.0.0
     */
    @Input
    public abstract Property<String> getTargetCompatibility();

    /**
     * The directory to generate the {@code .class} files into.
     *
     * @since 10.0.0
     */
    @OutputDirectory
    public abstract DirectoryProperty getDestinationDirectory();

    /**
     * The Java compiler to use.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract Property<JavaCompiler> getJavaCompiler();

    /**
     * The module path handling of this task.
     *
     * @since 10.0.0
     */
    @Nested
    public ModularitySpec getModularity() {
        return modularity;
    }

    /**
     * The compilation options.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract CompileOptions getOptions();

    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @NormalizeLineEndings
    @PathSensitive(PathSensitivity.RELATIVE)
    @InputFiles
    FileCollection getStableSources() {
        return stableSources;
    }

    @Input
    JavaVersion getJavaVersion() {
        return JavaVersion.toVersion(getJavaCompiler().get().getMetadata().getLanguageVersion().asInt());
    }

    @OutputFile
    File getPreviousCompilationData() {
        // Must not create the temporary directory
        return new File(getServices().get(TemporaryFileProvider.class).newTemporaryFile(getName()), "previous-compilation-data.bin");
    }

    @TaskAction
    void compile(InputChanges inputs) {
        new JavaCompileWork(
            this,
            getServices(),
            getStableSources(),
            getClasspath(),
            getSourceCompatibility().getOrNull(),
            getTargetCompatibility().getOrNull(),
            getDestinationDirectory(),
            getJavaCompiler(),
            getModularity(),
            getServices().get(ObjectFactory.class).newInstance(CompileOptionsAdapter.class, getOptions()),
            getPreviousCompilationData()
        ).compile(inputs);
    }
}
