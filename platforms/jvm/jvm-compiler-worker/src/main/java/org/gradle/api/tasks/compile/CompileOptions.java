/*
 * Copyright 2023 the original author or authors.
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

import com.google.common.collect.ImmutableList;
import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.file.UnsetAwareFileCollection;
import org.gradle.api.model.ObjectFactory;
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
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor;
import org.gradle.internal.instrumentation.api.annotations.ReplacedDeprecation;
import org.gradle.internal.instrumentation.api.annotations.ReplacedDeprecation.RemovedIn;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.util.internal.CollectionUtils;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.Serializable;
import java.util.Collections;
import java.util.List;

import static org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor.AccessorType.GETTER;
import static org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor.AccessorType.SETTER;

/**
 * Main options for Java compilation.
 * @since 0.7
 */
public abstract class CompileOptions implements Serializable {
    private static final long serialVersionUID = 0;

    @Inject
    @SuppressWarnings({"unused", "this-escape"})
    public CompileOptions(ObjectFactory objectFactory) {
        getFailOnError().convention(true);
        getVerbose().convention(false);
        getListFiles().convention(false);
        getDeprecation().convention(false);
        getWarnings().convention(true);
        getDebug().convention(true);
        getFork().convention(false);
        getCompilerArgs().convention(Collections.emptyList());
        getCompilerArgumentProviders().convention(Collections.emptyList());
        getIncremental().convention(true);
    }

    /**
     * Tells whether to fail the build when compilation fails. Defaults to {@code true}.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getFailOnError();

    /**
     * Same as {@link #getFailOnError()}. Kept so that Kotlin {@code isFailOnError = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsFailOnError() {
        return getFailOnError();
    }

    /**
     * Sets whether to fail the build when compilation fails. Defaults to {@code true}.
     * @since 0.7
     */
    public void setFailOnError(boolean failOnError) {
        getFailOnError().set(failOnError);
    }

    /**
     * Tells whether to produce verbose output. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getVerbose();

    /**
     * Same as {@link #getVerbose()}. Kept so that Kotlin {@code isVerbose = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsVerbose() {
        return getVerbose();
    }

    /**
     * Sets whether to produce verbose output. Defaults to {@code false}.
     * @since 0.7
     */
    public void setVerbose(boolean verbose) {
        getVerbose().set(verbose);
    }

    /**
     * Tells whether to log the files to be compiled. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getListFiles();

    /**
     * Same as {@link #getListFiles()}. Kept so that Kotlin {@code isListFiles = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsListFiles() {
        return getListFiles();
    }

    /**
     * Sets whether to log the files to be compiled. Defaults to {@code false}.
     * @since 0.7
     */
    public void setListFiles(boolean listFiles) {
        getListFiles().set(listFiles);
    }

    /**
     * Tells whether to log details of usage of deprecated members or classes. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getDeprecation();

    /**
     * Same as {@link #getDeprecation()}. Kept so that Kotlin {@code isDeprecation = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsDeprecation() {
        return getDeprecation();
    }

    /**
     * Sets whether to log details of usage of deprecated members or classes. Defaults to {@code false}.
     * @since 0.7
     */
    public void setDeprecation(boolean deprecation) {
        getDeprecation().set(deprecation);
    }

    /**
     * Tells whether to log warning messages. The default is {@code true}.
     * @since 0.7
     */
    @Console
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getWarnings();

    /**
     * Same as {@link #getWarnings()}. Kept so that Kotlin {@code isWarnings = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsWarnings() {
        return getWarnings();
    }

    /**
     * Sets whether to log warning messages. The default is {@code true}.
     * @since 0.7
     */
    public void setWarnings(boolean warnings) {
        getWarnings().set(warnings);
    }

    /**
     * Returns the character encoding to be used when reading source files. Defaults to {@code null}, in which
     * case the platform default encoding will be used.
     * @since 0.7
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract Property<String> getEncoding();

    /**
     * Sets the character encoding to be used when reading source files. Defaults to {@code null}, in which
     * case the platform default encoding will be used.
     * @since 0.7
     */
    public void setEncoding(@Nullable String encoding) {
        getEncoding().set(encoding);
    }

    /**
     * Tells whether to include debugging information in the generated class files. Defaults
     * to {@code true}. See {@link DebugOptions#getDebugLevel()} for which debugging information will be generated.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getDebug();

    /**
     * Same as {@link #getDebug()}. Kept so that Kotlin {@code isDebug = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsDebug() {
        return getDebug();
    }

    /**
     * Sets whether to include debugging information in the generated class files. Defaults
     * to {@code true}. See {@link DebugOptions#getDebugLevel()} for which debugging information will be generated.
     * @since 0.7
     */
    public void setDebug(boolean debug) {
        getDebug().set(debug);
    }

    /**
     * Returns options for generating debugging information.
     * @since 0.7
     */
    @Nested
    public abstract DebugOptions getDebugOptions();

    /**
     * Execute the given action against {@link #getDebugOptions()}.
     *
     * @since 8.11
     */
    public void debugOptions(Action<? super DebugOptions> action) {
        action.execute(getDebugOptions());
    }

    /**
     * Tells whether to run the compiler in its own process. Note that this does
     * not necessarily mean that a new process will be created for each compile task.
     * Defaults to {@code false}.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getFork();

    /**
     * Same as {@link #getFork()}. Kept so that Kotlin {@code isFork = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsFork() {
        return getFork();
    }

    /**
     * Sets whether to run the compiler in its own process. Note that this does
     * not necessarily mean that a new process will be created for each compile task.
     * Defaults to {@code false}.
     * @since 0.7
     */
    public void setFork(boolean fork) {
        getFork().set(fork);
    }

    /**
     * Returns options for running the compiler in a child process.
     * @since 0.7
     */
    @Nested
    public abstract ForkOptions getForkOptions();

    /**
     * Execute the given action against {@link #getForkOptions()}.
     *
     * @since 8.11
     */
    public void forkOptions(Action<? super ForkOptions> action) {
        action.execute(getForkOptions());
    }

    /**
     * Returns the bootstrap classpath to be used for the compiler process. Defaults to {@code null}.
     *
     * @since 4.3
     */
    @Optional
    @CompileClasspath
    @ReplacesEagerProperty(adapter = BootstrapClasspathAdapter.class)
    public abstract ConfigurableFileCollection getBootstrapClasspath();

    @NullMarked
    static class BootstrapClasspathAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getBootstrapClasspath(CompileOptions self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getBootstrapClasspath());
        }
    }

    /**
     * Sets the bootstrap classpath to be used for the compiler process. Defaults to {@code null}.
     *
     * @since 4.3
     */
    public void setBootstrapClasspath(@Nullable FileCollection bootstrapClasspath) {
        if (bootstrapClasspath == null) {
            getBootstrapClasspath().unset();
        } else {
            getBootstrapClasspath().setFrom(bootstrapClasspath);
        }
    }

    /**
     * Returns the extension dirs to be used for the compiler process. Defaults to {@code null}.
     * @since 0.7
     */
    @Optional
    @Input
    @ReplacesEagerProperty
    public abstract Property<String> getExtensionDirs();

    /**
     * Sets the extension dirs to be used for the compiler process. Defaults to {@code null}.
     * @since 0.7
     */
    public void setExtensionDirs(@Nullable String extensionDirs) {
        getExtensionDirs().set(extensionDirs);
    }

    /**
     * Returns any additional arguments to be passed to the compiler.
     * Defaults to the empty list.
     *
     * Compiler arguments not supported by the DSL can be added here.
     *
     * For example, it is possible to pass the {@code --enable-preview} option that was added in newer Java versions:
     * <pre><code>compilerArgs.add("--enable-preview")</code></pre>
     *
     * Note that if {@code --release} is added then {@code -target} and {@code -source}
     * are ignored.
     * @since 0.7
     */
    @Input
    @ReplacesEagerProperty
    public abstract ListProperty<String> getCompilerArgs();

    /**
     * Returns all compiler arguments, added to the {@link #getCompilerArgs()} or the {@link #getCompilerArgumentProviders()} property.
     *
     * @since 4.5
     */
    @Internal
    @ReplacesEagerProperty
    public Provider<List<String>> getAllCompilerArgs() {
        return getCompilerArgs().zip(getCompilerArgumentProviders(), (compilerArgs, compilerArgumentProviders) -> {
            ImmutableList.Builder<String> builder = ImmutableList.builder();
            builder.addAll(CollectionUtils.stringize(compilerArgs));
            for (CommandLineArgumentProvider compilerArgumentProvider : compilerArgumentProviders) {
                builder.addAll(CollectionUtils.toStringList(compilerArgumentProvider.asArguments()));
            }
            return builder.build();
        });
    }

    /**
     * Compiler argument providers.
     *
     * @since 4.5
     */
    @Nested
    @ReplacesEagerProperty
    public abstract ListProperty<CommandLineArgumentProvider> getCompilerArgumentProviders();

    /**
     * Sets any additional arguments to be passed to the compiler.
     * Defaults to the empty list.
     * @since 0.7
     */
    public void setCompilerArgs(List<String> compilerArgs) {
        getCompilerArgs().set(compilerArgs);
    }

    /**
     * Configure the java compilation to be incremental (e.g. compiles only those java classes that were changed or that are dependencies to the changed classes).
     * @since 1.12
     */
    public CompileOptions setIncremental(boolean incremental) {
        getIncremental().set(incremental);
        return this;
    }

    /**
     * informs whether to use incremental compilation feature. See {@link #setIncremental(boolean)}
     * @since 1.12
     */
    @Internal
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getIncremental();

    /**
     * Same as {@link #getIncremental()}. Kept so that Kotlin {@code isIncremental = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsIncremental() {
        return getIncremental();
    }

    /**
     * Used to enable or disable incremental compilation after a failure.
     * <p>
     * By default, incremental compilation after a failure is enabled for Java and Groovy.
     * It has no effect for Scala. It has no effect if incremental compilation is not enabled.
     * <p>
     * When the Java command line compiler is used, i.e. when a custom java home is passed to forkOptions.javaHome or javac is passed to forkOptions.executable,
     * this optimization is automatically disabled, since the compiler is not invoked via the compiler API.
     *
     * @since 7.6
     */
    @Input
    @Optional
    @Incubating
    public abstract Property<Boolean> getIncrementalAfterFailure();

    /**
     * The source path to use for the compilation.
     * <p>
     * The source path indicates the location of source files that <i>may</i> be compiled if necessary.
     * It is effectively a complement to the class path, where the classes to be compiled against are in source form.
     * It does <b>not</b> indicate the actual primary source being compiled.
     * <p>
     * The source path feature of the Java compiler is rarely needed for modern builds that use dependency management.
     * <p>
     * The default value for the source path is {@code null}, which indicates an <i>empty</i> source path.
     * Note that this is different to the default value for the {@code -sourcepath} option for {@code javac}, which is to use the value specified by {@code -classpath}.
     * If you wish to use any source path, it must be explicitly set.
     *
     * @return the source path
     * @see #setSourcepath(FileCollection)
     * @since 2.4
     */
    @Optional
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    @InputFiles
    @ReplacesEagerProperty(adapter = SourcepathAdapter.class)
    public abstract ConfigurableFileCollection getSourcepath();

    @NullMarked
    static class SourcepathAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getSourcepath(CompileOptions self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getSourcepath());
        }
    }

    /**
     * Sets the source path to use for the compilation.
     *
     * @param sourcepath the source path
     * @since 2.4
     */
    public void setSourcepath(@Nullable FileCollection sourcepath) {
        if (sourcepath == null) {
            getSourcepath().setFrom();
        } else {
            getSourcepath().setFrom(sourcepath);
        }
    }

    /**
     * Returns the classpath to use to load annotation processors. This path is also used for annotation processor discovery.
     *
     * @return The annotation processor path, or {@code null} if annotation processing is disabled.
     * @since 3.4
     */
    @Optional
    @Classpath
    @ReplacesEagerProperty(adapter = AnnotationProcessorPathAdapter.class)
    public abstract ConfigurableFileCollection getAnnotationProcessorPath();

    @NullMarked
    static class AnnotationProcessorPathAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getAnnotationProcessorPath(CompileOptions self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getAnnotationProcessorPath());
        }
    }

    /**
     * Set the classpath to use to load annotation processors. This path is also used for annotation processor discovery.
     *
     * @param annotationProcessorPath The annotation processor path, or {@code null} to disable annotation processing.
     * @since 3.4
     */
    public void setAnnotationProcessorPath(@Nullable FileCollection annotationProcessorPath) {
        if (annotationProcessorPath == null) {
            getAnnotationProcessorPath().setFrom();
        } else {
            getAnnotationProcessorPath().setFrom(annotationProcessorPath);
        }
    }

    /**
     * Configures the Java language version for this compile task ({@code --release} compiler flag).
     * <p>
     * If set, it will take precedences over the {@link AbstractCompile#getSourceCompatibility()} and {@link AbstractCompile#getTargetCompatibility()} settings.
     * <p>
     * This option is only taken into account by the {@link org.gradle.api.tasks.compile.JavaCompile} task.
     *
     * @since 6.6
     */
    @SuppressWarnings("JavadocReference")
    @Input
    @Optional
    public abstract Property<Integer> getRelease();


    /**
     * Set the version of the Java module.
     *
     * @since 6.4
     */
    @Optional
    @Input
    public abstract Property<String> getJavaModuleVersion();

    /**
     * Set the main class of the Java module, if the module is supposed to be executable.
     *
     * @since 6.4
     */
    @Optional
    @Input
    public abstract Property<String> getJavaModuleMainClass();

    /**
     * Returns the directory to place source files generated by annotation processors.
     *
     * @since 6.3
     */
    @Optional
    @OutputDirectory
    @ReplacesEagerProperty(
        replacedAccessors = {
            @ReplacedAccessor(value = GETTER, name = "getAnnotationProcessorGeneratedSourcesDirectory"),
            @ReplacedAccessor(value = SETTER, name = "setAnnotationProcessorGeneratedSourcesDirectory")
        },
        deprecation = @ReplacedDeprecation(removedIn = RemovedIn.GRADLE9)
    )
    public abstract DirectoryProperty getGeneratedSourceOutputDirectory();

    /**
     * If this option is set to a non-null directory, it will be passed to the Java compiler's `-h` option, prompting it to generate native headers to that directory.
     *
     * @since 4.10
     */
    @Optional
    @OutputDirectory
    public abstract DirectoryProperty getHeaderOutputDirectory();

}
