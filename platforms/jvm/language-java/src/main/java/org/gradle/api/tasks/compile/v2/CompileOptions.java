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

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.internal.tasks.compile.CommandLineArguments;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.CompileClasspath;
import org.gradle.api.tasks.Console;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.process.CommandLineArgumentProvider;

import java.util.List;

/**
 * Main options for Java compilation.
 *
 * @since 10.0.0
 */
@Incubating
public abstract class CompileOptions {

    /**
     * Creates the options with their default values.
     *
     * @since 10.0.0
     */
    @SuppressWarnings("this-escape")
    public CompileOptions() {
        getFailOnError().convention(true);
        getVerbose().convention(false);
        getListFiles().convention(false);
        getDeprecation().convention(false);
        getWarnings().convention(true);
        getDebug().convention(true);
        getFork().convention(false);
        getIncremental().convention(true);
    }

    /**
     * Whether to fail the build when compilation fails. Defaults to {@code true}.
     *
     * @since 10.0.0
     */
    @Input
    public abstract Property<Boolean> getFailOnError();

    /**
     * Whether to produce verbose output. Defaults to {@code false}.
     *
     * @since 10.0.0
     */
    @Console
    public abstract Property<Boolean> getVerbose();

    /**
     * Whether to log the files to be compiled. Defaults to {@code false}.
     *
     * @since 10.0.0
     */
    @Console
    public abstract Property<Boolean> getListFiles();

    /**
     * Whether to log details of usage of deprecated members or classes. Defaults to {@code false}.
     *
     * @since 10.0.0
     */
    @Console
    public abstract Property<Boolean> getDeprecation();

    /**
     * Whether to log warning messages. Defaults to {@code true}.
     *
     * @since 10.0.0
     */
    @Console
    public abstract Property<Boolean> getWarnings();

    /**
     * The character encoding of the source files. Without a value, the platform default encoding is used.
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<String> getEncoding();

    /**
     * Whether to include debugging information in the generated class files. Defaults to {@code true}.
     *
     * @see DebugOptions#getDebugLevel()
     * @since 10.0.0
     */
    @Input
    public abstract Property<Boolean> getDebug();

    /**
     * Options for generating debugging information.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract DebugOptions getDebugOptions();

    /**
     * Configures {@link #getDebugOptions()}.
     *
     * @since 10.0.0
     */
    public void debugOptions(Action<? super DebugOptions> action) {
        action.execute(getDebugOptions());
    }

    /**
     * Whether to run the compiler in its own process. Defaults to {@code false}.
     *
     * @since 10.0.0
     */
    @Input
    public abstract Property<Boolean> getFork();

    /**
     * Options for running the compiler in a child process.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract ForkOptions getForkOptions();

    /**
     * Configures {@link #getForkOptions()}.
     *
     * @since 10.0.0
     */
    public void forkOptions(Action<? super ForkOptions> action) {
        action.execute(getForkOptions());
    }

    /**
     * The bootstrap classpath for the compiler process.
     *
     * @since 10.0.0
     */
    @Optional
    @CompileClasspath
    public abstract ConfigurableFileCollection getBootstrapClasspath();

    /**
     * The extension dirs for the compiler process.
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<String> getExtensionDirs();

    /**
     * Additional arguments for the compiler.
     *
     * <p>If {@code --release} is added then {@code -target} and {@code -source} are ignored.</p>
     *
     * @since 10.0.0
     */
    @Input
    public abstract ListProperty<String> getCompilerArgs();

    /**
     * Compiler argument providers.
     *
     * @since 10.0.0
     */
    @Nested
    public abstract ListProperty<CommandLineArgumentProvider> getCompilerArgumentProviders();

    /**
     * The elements of {@link #getCompilerArgs()} and {@link #getCompilerArgumentProviders()}.
     *
     * @since 10.0.0
     */
    @Internal
    public Provider<List<String>> getAllCompilerArgs() {
        return CommandLineArguments.concat(getCompilerArgs(), getCompilerArgumentProviders());
    }

    /**
     * Whether to use incremental compilation. Defaults to {@code true}.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<Boolean> getIncremental();

    /**
     * Whether to use incremental compilation after a failure.
     *
     * <p>Has no effect if incremental compilation is not enabled, or if the Java command line compiler is used.</p>
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<Boolean> getIncrementalAfterFailure();

    /**
     * The source path to use for the compilation. Empty by default.
     *
     * <p>The source path indicates the location of source files that <i>may</i> be compiled if necessary.
     * It does <b>not</b> indicate the actual primary source being compiled.</p>
     *
     * @since 10.0.0
     */
    @Optional
    @InputFiles
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getSourcepath();

    /**
     * The classpath for loading annotation processors. Also used for annotation processor discovery.
     *
     * <p>When it is empty, annotation processing is disabled.</p>
     *
     * @since 10.0.0
     */
    @Optional
    @Classpath
    public abstract ConfigurableFileCollection getAnnotationProcessorPath();

    /**
     * The Java language version for the {@code --release} compiler flag.
     *
     * <p>If set, it takes precedence over {@link JavaCompile#getSourceCompatibility()} and {@link JavaCompile#getTargetCompatibility()}.</p>
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<Integer> getRelease();

    /**
     * The version of the Java module.
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<String> getJavaModuleVersion();

    /**
     * The main class of the Java module, if the module is supposed to be executable.
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<String> getJavaModuleMainClass();

    /**
     * The directory for source files generated by annotation processors.
     *
     * @since 10.0.0
     */
    @Optional
    @OutputDirectory
    public abstract DirectoryProperty getGeneratedSourceOutputDirectory();

    /**
     * The directory for native headers, passed to the compiler as the {@code -h} option.
     *
     * @since 10.0.0
     */
    @Optional
    @OutputDirectory
    public abstract DirectoryProperty getHeaderOutputDirectory();
}
