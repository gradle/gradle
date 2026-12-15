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

package org.gradle.api.tasks.compile;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.process.CommandLineArgumentProvider;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of {@link CompileOptions}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface CompileOptionsParameters {

    /**
     * Whether to fail the build when compilation fails.
     *
     * @see CompileOptions#isFailOnError()
     * @since 10.0.0
     */
    Property<Boolean> getFailOnError();

    /**
     * Whether to produce verbose output.
     *
     * @see CompileOptions#isVerbose()
     * @since 10.0.0
     */
    Property<Boolean> getVerbose();

    /**
     * Whether to log the files to be compiled.
     *
     * @see CompileOptions#isListFiles()
     * @since 10.0.0
     */
    Property<Boolean> getListFiles();

    /**
     * Whether to log details of usage of deprecated members or classes.
     *
     * @see CompileOptions#isDeprecation()
     * @since 10.0.0
     */
    Property<Boolean> getDeprecation();

    /**
     * Whether to log warning messages.
     *
     * @see CompileOptions#isWarnings()
     * @since 10.0.0
     */
    Property<Boolean> getWarnings();

    /**
     * The character encoding to be used when reading source files.
     *
     * @see CompileOptions#getEncoding()
     * @since 10.0.0
     */
    Property<String> getEncoding();

    /**
     * Whether to include debugging information in the generated class files.
     *
     * @see CompileOptions#isDebug()
     * @since 10.0.0
     */
    Property<Boolean> getDebug();

    /**
     * The lazy form of the debug options.
     *
     * @see CompileOptions#getDebugOptions()
     * @since 10.0.0
     */
    DebugOptionsParameters getDebugOptions();

    /**
     * Configures the debug options.
     *
     * @since 10.0.0
     */
    default void debugOptions(Action<? super DebugOptionsParameters> action) {
        action.execute(getDebugOptions());
    }

    /**
     * Whether to run the compiler in its own process.
     *
     * @see CompileOptions#isFork()
     * @since 10.0.0
     */
    Property<Boolean> getFork();

    /**
     * The lazy form of the fork options.
     *
     * @see CompileOptions#getForkOptions()
     * @since 10.0.0
     */
    ForkOptionsParameters getForkOptions();

    /**
     * Configures the fork options.
     *
     * @since 10.0.0
     */
    default void forkOptions(Action<? super ForkOptionsParameters> action) {
        action.execute(getForkOptions());
    }

    /**
     * The bootstrap classpath to use for compilation.
     *
     * @see CompileOptions#getBootstrapClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getBootstrapClasspath();

    /**
     * The extension dirs to be used for compilation.
     *
     * @see CompileOptions#getExtensionDirs()
     * @since 10.0.0
     */
    Property<String> getExtensionDirs();

    /**
     * Any additional arguments to be passed to the compiler.
     *
     * @see CompileOptions#getCompilerArgs()
     * @since 10.0.0
     */
    ListProperty<String> getCompilerArgs();

    /**
     * The argument providers that contribute compiler arguments.
     *
     * @see CompileOptions#getCompilerArgumentProviders()
     * @since 10.0.0
     */
    ListProperty<CommandLineArgumentProvider> getCompilerArgumentProviders();

    /**
     * Whether to use incremental compilation.
     *
     * @see CompileOptions#isIncremental()
     * @since 10.0.0
     */
    Property<Boolean> getIncremental();

    /**
     * Whether to use incremental compilation after a failure.
     *
     * <p>The same object as {@link CompileOptions#getIncrementalAfterFailure()}.</p>
     *
     * @since 10.0.0
     */
    Property<Boolean> getIncrementalAfterFailure();

    /**
     * The source path to use for the compilation.
     *
     * @see CompileOptions#getSourcepath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getSourcepath();

    /**
     * The classpath to use to load annotation processors.
     *
     * @see CompileOptions#getAnnotationProcessorPath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getAnnotationProcessorPath();

    /**
     * The release version to compile for.
     *
     * <p>The same object as {@link CompileOptions#getRelease()}.</p>
     *
     * @since 10.0.0
     */
    Property<Integer> getRelease();

    /**
     * The version of the Java module.
     *
     * <p>The same object as {@link CompileOptions#getJavaModuleVersion()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getJavaModuleVersion();

    /**
     * The main class of the Java module.
     *
     * <p>The same object as {@link CompileOptions#getJavaModuleMainClass()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getJavaModuleMainClass();

    /**
     * The directory to place source files generated by annotation processors.
     *
     * <p>The same object as {@link CompileOptions#getGeneratedSourceOutputDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getGeneratedSourceOutputDirectory();

    /**
     * The directory to place generated native header files.
     *
     * <p>The same object as {@link CompileOptions#getHeaderOutputDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getHeaderOutputDirectory();
}
