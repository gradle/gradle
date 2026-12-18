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
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.ParametersAttachSupport;
import org.gradle.api.internal.provider.views.ListPropertyListView;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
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
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor;
import org.gradle.internal.instrumentation.api.annotations.ReplacedDeprecation;
import org.gradle.internal.instrumentation.api.annotations.ReplacedDeprecation.RemovedIn;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.util.internal.CollectionUtils;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.Serializable;
import java.util.List;

import static org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor.AccessorType.GETTER;
import static org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor.AccessorType.SETTER;

/**
 * Main options for Java compilation.
 * @since 0.7
 */
public abstract class CompileOptions implements Serializable {
    private static final long serialVersionUID = 0;

    // Called by JavaCompile, which is in the same package and is loaded by the same class loader
    static void attachToTask(CompileOptions options, CompileOptionsParameters parameters) {
        applyDefaults(parameters);
        options.attach(parameters);
    }

    private final ObjectFactory objectFactory;

    // The owner attaches the parameters object of its task. Options that nobody attached create their own on first use.
    @Nullable
    private CompileOptionsParameters parameters;

    @Inject
    public CompileOptions(ObjectFactory objectFactory) {
        this.objectFactory = objectFactory;
    }

    // Read through @BackedByLazyProperty
    private CompileOptionsParameters getParameters() {
        CompileOptionsParameters current = parameters;
        if (current == null) {
            current = objectFactory.newInstance(CompileOptionsParameters.class);
            applyDefaults(current);
            attach(current);
        }
        return current;
    }

    static void applyDefaults(CompileOptionsParameters parameters) {
        parameters.getFailOnError().convention(true);
        parameters.getVerbose().convention(false);
        parameters.getListFiles().convention(false);
        parameters.getDeprecation().convention(false);
        parameters.getWarnings().convention(true);
        parameters.getDebug().convention(true);
        parameters.getFork().convention(false);
        parameters.getIncremental().convention(true);
    }

    void attach(CompileOptionsParameters target) {
        CompileOptionsParameters previous = parameters;
        if (previous != null) {
            ParametersAttachSupport.transferExplicitValues(previous, target, CompileOptionsParameters.class);
        }
        parameters = target;
        getForkOptions().attach(target.getForkOptions());
        getDebugOptions().attach(target.getDebugOptions());
    }

    /**
     * Tells whether to fail the build when compilation fails. Defaults to {@code true}.
     * @since 0.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.failOnError")
    public boolean isFailOnError() {
        return getParameters().getFailOnError().get();
    }

    /**
     * Sets whether to fail the build when compilation fails. Defaults to {@code true}.
     * @since 0.7
     */
    public void setFailOnError(boolean failOnError) {
        getParameters().getFailOnError().set(failOnError);
    }

    /**
     * Tells whether to produce verbose output. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.verbose")
    public boolean isVerbose() {
        return getParameters().getVerbose().get();
    }

    /**
     * Sets whether to produce verbose output. Defaults to {@code false}.
     * @since 0.7
     */
    public void setVerbose(boolean verbose) {
        getParameters().getVerbose().set(verbose);
    }

    /**
     * Tells whether to log the files to be compiled. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.listFiles")
    public boolean isListFiles() {
        return getParameters().getListFiles().get();
    }

    /**
     * Sets whether to log the files to be compiled. Defaults to {@code false}.
     * @since 0.7
     */
    public void setListFiles(boolean listFiles) {
        getParameters().getListFiles().set(listFiles);
    }

    /**
     * Tells whether to log details of usage of deprecated members or classes. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.deprecation")
    public boolean isDeprecation() {
        return getParameters().getDeprecation().get();
    }

    /**
     * Sets whether to log details of usage of deprecated members or classes. Defaults to {@code false}.
     * @since 0.7
     */
    public void setDeprecation(boolean deprecation) {
        getParameters().getDeprecation().set(deprecation);
    }

    /**
     * Tells whether to log warning messages. The default is {@code true}.
     * @since 0.7
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.warnings")
    public boolean isWarnings() {
        return getParameters().getWarnings().get();
    }

    /**
     * Sets whether to log warning messages. The default is {@code true}.
     * @since 0.7
     */
    public void setWarnings(boolean warnings) {
        getParameters().getWarnings().set(warnings);
    }

    /**
     * Returns the character encoding to be used when reading source files. Defaults to {@code null}, in which
     * case the platform default encoding will be used.
     * @since 0.7
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.encoding")
    public String getEncoding() {
        return getParameters().getEncoding().getOrNull();
    }

    /**
     * Sets the character encoding to be used when reading source files. Defaults to {@code null}, in which
     * case the platform default encoding will be used.
     * @since 0.7
     */
    public void setEncoding(@Nullable String encoding) {
        EagerPropertySupport.setEager(getParameters().getEncoding(), encoding);
    }

    /**
     * Tells whether to include debugging information in the generated class files. Defaults
     * to {@code true}. See {@link DebugOptions#getDebugLevel()} for which debugging information will be generated.
     * @since 0.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.debug")
    public boolean isDebug() {
        return getParameters().getDebug().get();
    }

    /**
     * Sets whether to include debugging information in the generated class files. Defaults
     * to {@code true}. See {@link DebugOptions#getDebugLevel()} for which debugging information will be generated.
     * @since 0.7
     */
    public void setDebug(boolean debug) {
        getParameters().getDebug().set(debug);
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
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.fork")
    public boolean isFork() {
        return getParameters().getFork().get();
    }

    /**
     * Sets whether to run the compiler in its own process. Note that this does
     * not necessarily mean that a new process will be created for each compile task.
     * Defaults to {@code false}.
     * @since 0.7
     */
    public void setFork(boolean fork) {
        getParameters().getFork().set(fork);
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
    @Nullable
    @Optional
    @CompileClasspath
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.bootstrapClasspath")
    public FileCollection getBootstrapClasspath() {
        return EagerPropertySupport.getEager(getParameters().getBootstrapClasspath());
    }

    /**
     * Sets the bootstrap classpath to be used for the compiler process. Defaults to {@code null}.
     *
     * @since 4.3
     */
    public void setBootstrapClasspath(@Nullable FileCollection bootstrapClasspath) {
        getParameters().getBootstrapClasspath().setFrom(bootstrapClasspath);
    }

    /**
     * Returns the extension dirs to be used for the compiler process. Defaults to {@code null}.
     * @since 0.7
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.extensionDirs")
    public String getExtensionDirs() {
        return getParameters().getExtensionDirs().getOrNull();
    }

    /**
     * Sets the extension dirs to be used for the compiler process. Defaults to {@code null}.
     * @since 0.7
     */
    public void setExtensionDirs(@Nullable String extensionDirs) {
        EagerPropertySupport.setEager(getParameters().getExtensionDirs(), extensionDirs);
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
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.compilerArgs")
    public List<String> getCompilerArgs() {
        ListProperty<String> compilerArgs = getParameters().getCompilerArgs();
        return compilerArgs.isPresent() ? EagerPropertySupport.conventionKeepingView(compilerArgs) : null;
    }

    /**
     * Returns all compiler arguments, added to the {@link #getCompilerArgs()} or the {@link #getCompilerArgumentProviders()} property.
     *
     * @since 4.5
     */
    @Internal
    @ToBeReplacedByLazyProperty
    public List<String> getAllCompilerArgs() {
        ImmutableList.Builder<String> builder = ImmutableList.builder();
        builder.addAll(CollectionUtils.stringize(getCompilerArgs()));
        for (CommandLineArgumentProvider compilerArgumentProvider : getCompilerArgumentProviders()) {
            builder.addAll(CollectionUtils.toStringList(compilerArgumentProvider.asArguments()));
        }
        return builder.build();
    }

    /**
     * Compiler argument providers.
     *
     * @since 4.5
     */
    @Nested
    @ToBeReplacedByLazyProperty(comment = "Should this be lazy?")
    @BackedByLazyProperty("parameters.compilerArgumentProviders")
    public List<CommandLineArgumentProvider> getCompilerArgumentProviders() {
        return new ListPropertyListView<>(getParameters().getCompilerArgumentProviders());
    }

    /**
     * Sets any additional arguments to be passed to the compiler.
     * Defaults to the empty list.
     * @since 0.7
     */
    public void setCompilerArgs(List<String> compilerArgs) {
        EagerPropertySupport.setEager(getParameters().getCompilerArgs(), compilerArgs);
    }

    /**
     * Configure the java compilation to be incremental (e.g. compiles only those java classes that were changed or that are dependencies to the changed classes).
     * @since 1.12
     */
    public CompileOptions setIncremental(boolean incremental) {
        getParameters().getIncremental().set(incremental);
        return this;
    }

    /**
     * informs whether to use incremental compilation feature. See {@link #setIncremental(boolean)}
     * @since 1.12
     */
    @Internal
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.incremental")
    public boolean isIncremental() {
        return getParameters().getIncremental().get();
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
    public Property<Boolean> getIncrementalAfterFailure() {
        return getParameters().getIncrementalAfterFailure();
    }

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
    @Nullable
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    @InputFiles
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.sourcepath")
    public FileCollection getSourcepath() {
        return EagerPropertySupport.getEager(getParameters().getSourcepath());
    }

    /**
     * Sets the source path to use for the compilation.
     *
     * @param sourcepath the source path
     * @since 2.4
     */
    public void setSourcepath(@Nullable FileCollection sourcepath) {
        getParameters().getSourcepath().setFrom(sourcepath);
    }

    /**
     * Returns the classpath to use to load annotation processors. This path is also used for annotation processor discovery.
     *
     * @return The annotation processor path, or {@code null} if annotation processing is disabled.
     * @since 3.4
     */
    @Nullable
    @Optional
    @Classpath
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.annotationProcessorPath")
    public FileCollection getAnnotationProcessorPath() {
        return EagerPropertySupport.getEager(getParameters().getAnnotationProcessorPath());
    }

    /**
     * Set the classpath to use to load annotation processors. This path is also used for annotation processor discovery.
     *
     * @param annotationProcessorPath The annotation processor path, or {@code null} to disable annotation processing.
     * @since 3.4
     */
    public void setAnnotationProcessorPath(@Nullable FileCollection annotationProcessorPath) {
        getParameters().getAnnotationProcessorPath().setFrom(annotationProcessorPath);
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
    public Property<Integer> getRelease() {
        return getParameters().getRelease();
    }


    /**
     * Set the version of the Java module.
     *
     * @since 6.4
     */
    @Optional
    @Input
    public Property<String> getJavaModuleVersion() {
        return getParameters().getJavaModuleVersion();
    }

    /**
     * Set the main class of the Java module, if the module is supposed to be executable.
     *
     * @since 6.4
     */
    @Optional
    @Input
    public Property<String> getJavaModuleMainClass() {
        return getParameters().getJavaModuleMainClass();
    }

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
    public DirectoryProperty getGeneratedSourceOutputDirectory() {
        return getParameters().getGeneratedSourceOutputDirectory();
    }

    /**
     * If this option is set to a non-null directory, it will be passed to the Java compiler's `-h` option, prompting it to generate native headers to that directory.
     *
     * @since 4.10
     */
    @Optional
    @OutputDirectory
    public DirectoryProperty getHeaderOutputDirectory() {
        return getParameters().getHeaderOutputDirectory();
    }

}
