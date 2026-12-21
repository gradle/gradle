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
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of {@link GroovyCompileOptions}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface GroovyCompileOptionsParameters {

    /**
     * Whether the compilation task should fail if compile errors occurred.
     *
     * @see GroovyCompileOptions#isFailOnError()
     * @since 10.0.0
     */
    Property<Boolean> getFailOnError();

    /**
     * Whether to turn on verbose output.
     *
     * @see GroovyCompileOptions#isVerbose()
     * @since 10.0.0
     */
    Property<Boolean> getVerbose();

    /**
     * Whether to print which source files are to be compiled.
     *
     * @see GroovyCompileOptions#isListFiles()
     * @since 10.0.0
     */
    Property<Boolean> getListFiles();

    /**
     * The source encoding.
     *
     * @see GroovyCompileOptions#getEncoding()
     * @since 10.0.0
     */
    Property<String> getEncoding();

    /**
     * Whether to run the Groovy compiler in a separate process.
     *
     * @see GroovyCompileOptions#isFork()
     * @since 10.0.0
     */
    Property<Boolean> getFork();

    /**
     * A Groovy script file that configures the compiler.
     *
     * <p>The same object as {@link GroovyCompileOptions#getConfigurationScriptFile()}.</p>
     *
     * @since 10.0.0
     */
    RegularFileProperty getConfigurationScriptFile();

    /**
     * Whether the Groovy code should be subject to Java annotation processing.
     *
     * @see GroovyCompileOptions#isJavaAnnotationProcessing()
     * @since 10.0.0
     */
    Property<Boolean> getJavaAnnotationProcessing();

    /**
     * Whether the Groovy compiler generates metadata for reflection on method parameter names.
     *
     * @see GroovyCompileOptions#isParameters()
     * @since 10.0.0
     */
    Property<Boolean> getParameters();

    /**
     * The lazy form of the options for running the Groovy compiler in a separate process.
     *
     * @see GroovyCompileOptions#getForkOptions()
     * @since 10.0.0
     */
    ProviderAwareCompilerDaemonForkOptionsParameters getForkOptions();

    /**
     * Configures the options for running the Groovy compiler in a separate process.
     *
     * @since 10.0.0
     */
    default void forkOptions(Action<? super ProviderAwareCompilerDaemonForkOptionsParameters> action) {
        action.execute(getForkOptions());
    }

    /**
     * The optimization options for the Groovy compiler.
     *
     * @see GroovyCompileOptions#getOptimizationOptions()
     * @since 10.0.0
     */
    MapProperty<String, Boolean> getOptimizationOptions();

    /**
     * The global AST transformations which should not be loaded into the Groovy compiler.
     *
     * <p>The same object as {@link GroovyCompileOptions#getDisabledGlobalASTTransformations()}.</p>
     *
     * @since 10.0.0
     */
    SetProperty<String> getDisabledGlobalASTTransformations();

    /**
     * The directory where Java stubs for Groovy classes are stored during Java/Groovy joint compilation.
     *
     * <p>The same object as {@link GroovyCompileOptions#getStubDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getStubDirectory();

    /**
     * The acceptable source file extensions.
     *
     * @see GroovyCompileOptions#getFileExtensions()
     * @since 10.0.0
     */
    ListProperty<String> getFileExtensions();

    /**
     * Whether Java stubs for Groovy classes generated during Java/Groovy joint compilation are kept after compilation has completed.
     *
     * @see GroovyCompileOptions#isKeepStubs()
     * @since 10.0.0
     */
    Property<Boolean> getKeepStubs();
}
