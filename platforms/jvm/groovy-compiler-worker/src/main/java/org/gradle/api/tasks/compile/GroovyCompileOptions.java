/*
 * Copyright 2007 the original author or authors.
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
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.ParametersAttachSupport;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.model.ReplacedBy;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Console;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * Compilation options to be passed to the Groovy compiler.
 * @since 0.7
 */
public abstract class GroovyCompileOptions implements Serializable {
    private static final long serialVersionUID = 0;

    // Called by GroovyCompile, which is in the same package and is loaded by the same class loader
    static void attachToTask(GroovyCompileOptions options, GroovyCompileOptionsParameters parameters) {
        applyDefaults(parameters);
        options.attach(parameters);
    }

    // The owner attaches the parameters object of its task. Options that nobody attached create their own on first use.
    @Nullable
    private GroovyCompileOptionsParameters optionsParameters;

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    // Read through @BackedByLazyProperty. Not named getParameters(): the public boolean property 'parameters' has that name.
    private GroovyCompileOptionsParameters getOptionsParameters() {
        GroovyCompileOptionsParameters current = optionsParameters;
        if (current == null) {
            current = getObjectFactory().newInstance(GroovyCompileOptionsParameters.class);
            applyDefaults(current);
            attach(current);
        }
        return current;
    }

    private static void applyDefaults(GroovyCompileOptionsParameters parameters) {
        parameters.getFailOnError().convention(true);
        parameters.getVerbose().convention(false);
        parameters.getListFiles().convention(false);
        parameters.getEncoding().convention("UTF-8");
        parameters.getFork().convention(true);
        parameters.getKeepStubs().convention(false);
        parameters.getFileExtensions().convention(ImmutableList.of("java", "groovy"));
        parameters.getJavaAnnotationProcessing().convention(false);
        parameters.getParameters().convention(false);
    }

    private void attach(GroovyCompileOptionsParameters target) {
        GroovyCompileOptionsParameters previous = optionsParameters;
        if (previous != null) {
            ParametersAttachSupport.transferExplicitValues(previous, target, GroovyCompileOptionsParameters.class);
        }
        optionsParameters = target;
        getForkOptions().attach(target.getForkOptions());
    }

    /**
     * Tells whether the compilation task should fail if compile errors occurred. Defaults to {@code true}.
     * @since 0.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.failOnError")
    public boolean isFailOnError() {
        return getOptionsParameters().getFailOnError().get();
    }

    /**
     * Sets whether the compilation task should fail if compile errors occurred. Defaults to {@code true}.
     * @since 0.7
     */
    public void setFailOnError(boolean failOnError) {
        getOptionsParameters().getFailOnError().set(failOnError);
    }

    /**
     * Tells whether to turn on verbose output. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.verbose")
    public boolean isVerbose() {
        return getOptionsParameters().getVerbose().get();
    }

    /**
     * Sets whether to turn on verbose output. Defaults to {@code false}.
     * @since 0.7
     */
    public void setVerbose(boolean verbose) {
        getOptionsParameters().getVerbose().set(verbose);
    }

    /**
     * Tells whether to print which source files are to be compiled. Defaults to {@code false}.
     * @since 0.7
     */
    @Console
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.listFiles")
    public boolean isListFiles() {
        return getOptionsParameters().getListFiles().get();
    }

    /**
     * Sets whether to print which source files are to be compiled. Defaults to {@code false}.
     * @since 0.7
     */
    public void setListFiles(boolean listFiles) {
        getOptionsParameters().getListFiles().set(listFiles);
    }

    /**
     * Tells the source encoding. Defaults to {@code UTF-8}.
     * @since 0.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.encoding")
    public String getEncoding() {
        return getOptionsParameters().getEncoding().getOrNull();
    }

    /**
     * Sets the source encoding. Defaults to {@code UTF-8}.
     * @since 0.7
     */
    public void setEncoding(String encoding) {
        EagerPropertySupport.setEager(getOptionsParameters().getEncoding(), encoding);
    }

    /**
     * Tells whether to run the Groovy compiler in a separate process. Defaults to {@code true}.
     * @since 0.7
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.fork")
    public boolean isFork() {
        return getOptionsParameters().getFork().get();
    }

    /**
     * Sets whether to run the Groovy compiler in a separate process. Defaults to {@code true}.
     * @since 0.7
     */
    public void setFork(boolean fork) {
        getOptionsParameters().getFork().set(fork);
    }

    /**
     * A Groovy script file that configures the compiler, allowing extensive control over how the code is compiled.
     * <p>
     * The script is executed as Groovy code, with the following context:
     * </p>
     * <ul>
     * <li>The instance of <a href="https://docs.groovy-lang.org/latest/html/gapi/org/codehaus/groovy/control/CompilerConfiguration.html">CompilerConfiguration</a> available as the {@code configuration} variable.</li>
     * <li>All static members of <a href="https://docs.groovy-lang.org/latest/html/gapi/org/codehaus/groovy/control/customizers/builder/CompilerCustomizationBuilder.html">CompilerCustomizationBuilder</a> pre imported.</li>
     * </ul>
     * <p>
     * This facilitates the following pattern:
     * </p>
     * <pre>
     * withConfig(configuration) {
     *   // use compiler configuration DSL here
     * }
     * </pre>
     * <p>
     * For example, to activate type checking for all Groovy classes…
     * </p>
     * <pre>
     * import groovy.transform.TypeChecked
     *
     * withConfig(configuration) {
     *     ast(TypeChecked)
     * }
     * </pre>
     * <p>
     * Please see <a href="https://docs.groovy-lang.org/latest/html/documentation/#compilation-customizers">the Groovy compiler customization builder documentation</a>
     * for more information about the compiler configuration DSL.
     * </p>
     * <p>
     * <b>This feature is only available if compiling with Groovy 2.1 or later.</b>
     * </p>
     *
     * @see <a href="https://docs.groovy-lang.org/latest/html/gapi/org/codehaus/groovy/control/CompilerConfiguration.html">CompilerConfiguration</a>
     * @see <a href="https://docs.groovy-lang.org/latest/html/gapi/org/codehaus/groovy/control/customizers/builder/CompilerCustomizationBuilder.html">CompilerCustomizationBuilder</a>
     *
     * @since 9.7.0
     */
    @Incubating
    @Optional
    @PathSensitive(PathSensitivity.NONE)
    @InputFile
    public RegularFileProperty getConfigurationScriptFile() {
        return getOptionsParameters().getConfigurationScriptFile();
    }

    /**
     * Returns the path to the groovy configuration file.
     * @since 2.1
     */
    @ReplacedBy("configurationScriptFile")
    @Nullable
    @NotToBeReplacedByLazyProperty(because = "Bridge for backward compatibility, use getConfigurationScriptFile() instead", willBeDeprecated = true)
    public File getConfigurationScript() {
        return getConfigurationScriptFile().isPresent() ? getConfigurationScriptFile().get().getAsFile() : null;
    }

    /**
     * Sets the path to the groovy configuration file.
     *
     * @see #getConfigurationScript()
     * @since 2.1
     */
    public void setConfigurationScript(@Nullable File configurationFile) {
        getConfigurationScriptFile().set(configurationFile);
        getConfigurationScriptFile().convention(getObjectFactory().fileProperty().fileValue(configurationFile));
    }

    /**
     * Whether the Groovy code should be subject to Java annotation processing.
     * <p>
     * Annotation processing of Groovy code works by having annotation processors visit the Java stubs generated by the
     * Groovy compiler in order to support joint compilation of Groovy and Java source.
     * <p>
     * When set to {@code true}, stubs will be unconditionally generated for all Groovy sources, and Java annotations processors will be executed on those stubs.
     * <p>
     * When this option is set to {@code false} (the default), Groovy code will not be subject to annotation processing, but any joint compiled Java code will be.
     * If the compiler argument {@code "-proc:none"} was specified as part of the Java compile options, the value of this flag will be ignored.
     * No annotation processing will be performed regardless, on Java or Groovy source.
     * @since 2.5
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.javaAnnotationProcessing")
    public boolean isJavaAnnotationProcessing() {
        return getOptionsParameters().getJavaAnnotationProcessing().get();
    }

    /**
     * Sets whether Java annotation processors should process annotations on stubs.
     *
     * Defaults to {@code false}.
     * @since 2.5
     */
    public void setJavaAnnotationProcessing(boolean javaAnnotationProcessing) {
        getOptionsParameters().getJavaAnnotationProcessing().set(javaAnnotationProcessing);
    }

    /**
     * Whether the Groovy compiler generate metadata for reflection on method parameter names on JDK 8 and above.
     *
     * @since 6.1
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.parameters")
    public boolean isParameters() {
        return getOptionsParameters().getParameters().get();
    }

    /**
     * Sets whether metadata for reflection on method parameter names should be generated.
     * Defaults to {@code false}
     *
     * @since 6.1
     */
    public void setParameters(boolean parameters) {
        getOptionsParameters().getParameters().set(parameters);
    }

    /**
     * Returns options for running the Groovy compiler in a separate process. These options only take effect
     * if {@code fork} is set to {@code true}.
     * @since 0.7
     */
    @Nested
    public abstract GroovyForkOptions getForkOptions();

    /**
     * Execute the given action against {@link #getForkOptions()}.
     *
     * @since 8.11
     */
    public void forkOptions(Action<? super GroovyForkOptions> action) {
        action.execute(getForkOptions());
    }

    /**
     * Returns optimization options for the Groovy compiler. Allowed values for an option are {@code true} and {@code false}.
     * Only takes effect when compiling against Groovy 1.8 or higher.
     *
     * <p>Known options are:
     *
     * <dl>
     *     <dt>indy
     *     <dd>Use the invokedynamic bytecode instruction. Requires JDK7 or higher and Groovy 2.0 or higher. Disabled by default.
     *     <dt>int
     *     <dd>Optimize operations on primitive types (e.g. integers). Enabled by default.
     *     <dt>all
     *     <dd>Enable or disable all optimizations. Note that some optimizations might be mutually exclusive.
     * </dl>
     * @since 1.1
     */
    @ToBeReplacedByLazyProperty
    @Nullable
    @Optional
    @Input
    @BackedByLazyProperty("optionsParameters.optimizationOptions")
    public Map<String, Boolean> getOptimizationOptions() {
        MapProperty<String, Boolean> optimizationOptions = getOptionsParameters().getOptimizationOptions();
        return optimizationOptions.isPresent() ? EagerPropertySupport.conventionKeepingView(optimizationOptions) : null;
    }

    /**
     * Sets optimization options for the Groovy compiler. Allowed values for an option are {@code true} and {@code false}.
     * Only takes effect when compiling against Groovy 1.8 or higher.
     * @since 1.1
     */
    public void setOptimizationOptions(@Nullable Map<String, Boolean> optimizationOptions) {
        EagerPropertySupport.setEager(getOptionsParameters().getOptimizationOptions(), optimizationOptions);
    }

    /**
     * Returns the set of global AST transformations which should not be loaded into the Groovy compiler.
     *
     * @see <a href="https://docs.groovy-lang.org/latest/html/api/org/codehaus/groovy/control/CompilerConfiguration.html#setDisabledGlobalASTTransformations(java.util.Set)">CompilerConfiguration</a>
     * @since 7.4
     */
    @Input
    public SetProperty<String> getDisabledGlobalASTTransformations() {
        return getOptionsParameters().getDisabledGlobalASTTransformations();
    }

    /**
     * Returns the directory where Java stubs for Groovy classes will be stored during Java/Groovy joint
     * compilation. Defaults to {@code null}, in which case a temporary directory will be used.
     *
     * @since 9.7.0
     */
    @Incubating
    @Internal
    // TOOD:LPTR Should be just a relative path
    public DirectoryProperty getStubDirectory() {
        return getOptionsParameters().getStubDirectory();
    }

    /**
     * Returns the directory where Java stubs for Groovy classes will be stored during Java/Groovy joint
     * compilation. Defaults to {@code null}, in which case a temporary directory will be used.
     * @since 1.0
     */
    @ReplacedBy("stubDirectory")
    @NotToBeReplacedByLazyProperty(because = "Bridge for backward compatibility, use getStubDirectory() instead", willBeDeprecated = true)
    public File getStubDir() {
        return getStubDirectory().isPresent() ? getStubDirectory().get().getAsFile() : null;
    }

    /**
     * Sets the directory where Java stubs for Groovy classes will be stored during Java/Groovy joint
     * compilation. Defaults to {@code null}, in which case a temporary directory will be used.
     * @since 1.0
     */
    public void setStubDir(File stubDir) {
        getStubDirectory().set(stubDir);
        getStubDirectory().convention(getObjectFactory().directoryProperty().fileValue(stubDir));
    }

    /**
     * Returns the list of acceptable source file extensions. Only takes effect when compiling against
     * Groovy 1.7 or higher. Defaults to {@code ImmutableList.of("java", "groovy")}.
     * @since 1.1
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.fileExtensions")
    public List<String> getFileExtensions() {
        ListProperty<String> fileExtensions = getOptionsParameters().getFileExtensions();
        return fileExtensions.isPresent() ? EagerPropertySupport.conventionKeepingView(fileExtensions) : null;
    }

    /**
     * Sets the list of acceptable source file extensions. Only takes effect when compiling against
     * Groovy 1.7 or higher. Defaults to {@code ImmutableList.of("java", "groovy")}.
     * @since 1.1
     */
    public void setFileExtensions(List<String> fileExtensions) {
        EagerPropertySupport.setEager(getOptionsParameters().getFileExtensions(), fileExtensions);
    }

    /**
     * Tells whether Java stubs for Groovy classes generated during Java/Groovy joint compilation
     * should be kept after compilation has completed. Useful for joint compilation debugging purposes.
     * Defaults to {@code false}.
     * @since 1.0
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.keepStubs")
    public boolean isKeepStubs() {
        return getOptionsParameters().getKeepStubs().get();
    }

    /**
     * Sets whether Java stubs for Groovy classes generated during Java/Groovy joint compilation
     * should be kept after compilation has completed. Useful for joint compilation debugging purposes.
     * Defaults to {@code false}.
     * @since 1.0
     */
    public void setKeepStubs(boolean keepStubs) {
        getOptionsParameters().getKeepStubs().set(keepStubs);
    }

}
