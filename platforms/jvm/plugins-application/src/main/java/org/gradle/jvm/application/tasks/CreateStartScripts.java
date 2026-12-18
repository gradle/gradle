/*
 * Copyright 2015 the original author or authors.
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

package org.gradle.jvm.application.tasks;

import com.google.common.collect.Lists;
import org.apache.commons.lang3.StringUtils;
import org.gradle.api.Incubating;
import org.gradle.api.Transformer;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.internal.ConventionTask;
import org.gradle.api.internal.plugins.AppEntryPoint;
import org.gradle.api.internal.plugins.MainClass;
import org.gradle.api.internal.plugins.MainModule;
import org.gradle.api.internal.plugins.StartScriptGenerator;
import org.gradle.api.internal.plugins.UnixStartScriptGenerator;
import org.gradle.api.internal.plugins.WindowsStartScriptGenerator;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.model.ReplacedBy;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.resources.TextResource;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.jvm.JavaModuleDetector;
import org.gradle.jvm.application.scripts.JavaAppStartScriptGenerationDetails;
import org.gradle.jvm.application.scripts.ScriptGenerator;
import org.gradle.jvm.application.scripts.TemplateBasedScriptGenerator;
import org.gradle.util.internal.GUtil;
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.util.Collections;
import java.util.stream.Collectors;

/**
 * Creates start scripts for launching JVM applications.
 * <p>
 * Example:
 * <pre class='autoTested'>
 * task createStartScripts(type: CreateStartScripts) {
 *   outputDir = file('build/sample')
 *   mainClass = 'org.gradle.test.Main'
 *   applicationName = 'myApp'
 *   classpath = files('path/to/some.jar')
 * }
 * </pre>
 * <p>
 * Note: the Gradle {@code "application"} plugin adds a pre-configured task of this type named {@code "startScripts"}.
 * <p>
 * The task generates separate scripts targeted at Microsoft Windows environments and UNIX-like environments (e.g. Linux, macOS).
 * The actual generation is implemented by the {@link #getWindowsStartScriptGenerator()} and {@link #getUnixStartScriptGenerator()} properties, of type {@link ScriptGenerator}.
 * <p>
 * Example:
 * <pre class='autoTested'>
 * task createStartScripts(type: CreateStartScripts) {
 *   unixStartScriptGenerator = new CustomUnixStartScriptGenerator()
 *   windowsStartScriptGenerator = new CustomWindowsStartScriptGenerator()
 * }
 *
 * class CustomUnixStartScriptGenerator implements ScriptGenerator {
 *   void generateScript(JavaAppStartScriptGenerationDetails details, Writer destination) {
 *     // implementation
 *   }
 * }
 *
 * class CustomWindowsStartScriptGenerator implements ScriptGenerator {
 *   void generateScript(JavaAppStartScriptGenerationDetails details, Writer destination) {
 *     // implementation
 *   }
 * }
 * </pre>
 * <p>
 * The default generators are of the type {@link TemplateBasedScriptGenerator}, with default templates.
 * This templates can be changed via the {@link TemplateBasedScriptGenerator#setTemplate(TextResource)} method.
 * <p>
 * The default implementations used by this task use <a href="https://docs.groovy-lang.org/latest/html/documentation/template-engines.html#_simpletemplateengine">Groovy's SimpleTemplateEngine</a>
 * to parse the template, with the following variables available:
 * <ul>
 * <li>{@code applicationName} - See {@link JavaAppStartScriptGenerationDetails#getApplicationName()}.</li>
 * <li>{@code gitRef} - See {@link JavaAppStartScriptGenerationDetails#getGitRef()}.</li>
 * <li>{@code optsEnvironmentVar} - See {@link JavaAppStartScriptGenerationDetails#getOptsEnvironmentVar()}.</li>
 * <li>{@code exitEnvironmentVar} - See {@link JavaAppStartScriptGenerationDetails#getExitEnvironmentVar()}.</li>
 * <li>{@code moduleEntryPoint} - The module entry point, or {@code null} if none. Will also include the main class name if present, in the form {@code [moduleName]/[className]}.</li>
 * <li>{@code mainClassName} - The main class name, or usually {@code ""} if none. For legacy reasons, this may be set to {@code --module [moduleEntryPoint]} when using a main module.
 * This behavior should not be relied upon and may be removed in a future release.</li>
 * <li>{@code entryPointArgs} - The arguments to be used on the command-line to enter the application, as a joined string. It should be inserted before the program arguments.</li>
 * <li>{@code defaultJvmOpts} - See {@link JavaAppStartScriptGenerationDetails#getDefaultJvmOpts()}.</li>
 * <li>{@code appNameSystemProperty} - See {@link JavaAppStartScriptGenerationDetails#getAppNameSystemProperty()}.</li>
 * <li>{@code appHomeRelativePath} - The path, relative to the script's own path, of the app home.</li>
 * <li>{@code classpath} - See {@link JavaAppStartScriptGenerationDetails#getClasspath()}. It is already encoded as a joined string.</li>
 * <li>{@code modulePath} (different capitalization) - See {@link JavaAppStartScriptGenerationDetails#getModulePath()}. It is already encoded as a joined string.</li>
 * </ul>
 * <p>
 * The encoded paths expect a variable named {@code APP_HOME} to be present in the script, set to the application home directory which can be resolved using {@code appHomeRelativePath}.
 * </p>
 * <p>
 * Example:
 * <pre>
 * task createStartScripts(type: CreateStartScripts) {
 *   unixStartScriptGenerator.template = resources.text.fromFile('customUnixStartScript.txt')
 *   windowsStartScriptGenerator.template = resources.text.fromFile('customWindowsStartScript.txt')
 * }
 * </pre>
 * @since 2.4
 */
@DisableCachingByDefault(because = "Not worth caching")
public abstract class CreateStartScripts extends ConventionTask {

    /**
     * Creates a new {@code CreateStartScripts}.
     *
     * @since 2.4
     */
    @SuppressWarnings("this-escape")
    public CreateStartScripts() {
        CreateStartScriptsParameters parameters = getParameters();
        parameters.getGitRef().convention("HEAD");
        parameters.getExecutableDir().convention("bin");
        parameters.getModularity().getInferModulePath().convention(true);
        parameters.getUnixStartScriptGenerator().convention(new UnixStartScriptGenerator());
        parameters.getWindowsStartScriptGenerator().convention(new WindowsStartScriptGenerator());
        // Built from the lazy property: a provider of the eager getter would query a name bound to a task output when the configuration cache stores the task
        parameters.getUnixScriptFile().convention(parameters.getOutputDirectory().file(parameters.getApplicationName()));
        parameters.getWindowsScriptFile().convention(parameters.getOutputDirectory().file(parameters.getApplicationName().map(new WindowsScriptFileName())));
    }

    /**
     * The configurable state of this task, in its lazy form.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public abstract CreateStartScriptsParameters getParameters();

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    @Inject
    protected abstract ProviderFactory getProviderFactory();

    @Inject
    protected abstract JavaModuleDetector getJavaModuleDetector();

    /**
     * The environment variable to use to provide additional options to the JVM.
     * @since 2.4
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.optsEnvironmentVar")
    public String getOptsEnvironmentVar() {
        String optsEnvironmentVar = getParameters().getOptsEnvironmentVar().getOrNull();
        if (GUtil.isTrue(optsEnvironmentVar)) {
            return optsEnvironmentVar;
        }

        if (!GUtil.isTrue(getApplicationName())) {
            return null;
        }

        return GUtil.toConstant(getApplicationName()) + "_OPTS";
    }

    /**
     * Returns the full path to the Unix script. The target directory is represented by the output directory, the file name is the application name without a file extension.
     *
     * @since 9.7.0
     */
    @Incubating
    @Internal
    public RegularFileProperty getUnixScriptFile() {
        return getParameters().getUnixScriptFile();
    }

    /**
     * Returns the full path to the Unix script. The target directory is represented by the output directory, the file name is the application name without a file extension.
     * @since 2.4
     */
    @ReplacedBy("unixScriptFile")
    @NotToBeReplacedByLazyProperty(because = "Bridge for backward compatibility, use getUnixScriptFile() instead", willBeDeprecated = true)
    public File getUnixScript() {
        return getUnixScriptFile().isPresent() ? getUnixScriptFile().get().getAsFile() : null;
    }

    /**
     * Returns the full path to the Windows script. The target directory is represented by the output directory, the file name is the application name plus the file extension .bat.
     *
     * @since 9.7.0
     */
    @Incubating
    @Internal
    public RegularFileProperty getWindowsScriptFile() {
        return getParameters().getWindowsScriptFile();
    }

    /**
     * Returns the full path to the Windows script. The target directory is represented by the output directory, the file name is the application name plus the file extension .bat.
     * @since 2.4
     */
    @ReplacedBy("windowsScriptFile")
    @NotToBeReplacedByLazyProperty(because = "Bridge for backward compatibility, use getWindowsScriptFile() instead", willBeDeprecated = true)
    public File getWindowsScript() {
        return getWindowsScriptFile().isPresent() ? getWindowsScriptFile().get().getAsFile() : null;
    }

    /**
     * The directory to write the scripts into.
     *
     * @since 9.7.0
     */
    @Incubating
    @OutputDirectory
    public DirectoryProperty getOutputDirectory() {
        return getParameters().getOutputDirectory();
    }

    /**
     * The directory to write the scripts into.
     * @since 2.4
     */
    @ReplacedBy("outputDirectory")
    @Nullable
    @NotToBeReplacedByLazyProperty(because = "Bridge for backward compatibility, use getOutputDirectory() instead", willBeDeprecated = true)
    public File getOutputDir() {
        return getOutputDirectory().isPresent() ? getOutputDirectory().get().getAsFile() : null;
    }

    /**
     * Sets the output dir.
     *
     * @since 2.4
     */
    public void setOutputDir(@Nullable File outputDir) {
        getOutputDirectory().set(outputDir);
        getOutputDirectory().convention(getObjectFactory().directoryProperty().fileValue(outputDir));
    }

    /**
     * The directory to write the scripts into in the distribution.
     *
     * @since 4.5
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.executableDir")
    public String getExecutableDir() {
        return getParameters().getExecutableDir().getOrNull();
    }

    /**
     * The directory to write the scripts into in the distribution.
     *
     * @since 4.5
     */
    public void setExecutableDir(String executableDir) {
        EagerPropertySupport.setEager(getParameters().getExecutableDir(), executableDir);
    }

    /**
     * The main module name used to start the modular Java application.
     *
     * @since 6.4
     */
    @Optional
    @Input
    public Property<String> getMainModule() {
        return getParameters().getMainModule();
    }

    /**
     * The main class name used to start the Java application.
     *
     * @since 6.4
     */
    @Optional
    @Input
    public Property<String> getMainClass() {
        return getParameters().getMainClass();
    }

    /**
     * The application's default JVM options. Defaults to an empty list.
     * @since 2.4
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.defaultJvmOpts")
    public Iterable<String> getDefaultJvmOpts() {
        ListProperty<String> defaultJvmOpts = getParameters().getDefaultJvmOpts();
        return defaultJvmOpts.isPresent() ? EagerPropertySupport.conventionKeepingView(defaultJvmOpts) : null;
    }

    /**
     * Sets the default jvm opts.
     *
     * @since 2.4
     */
    public void setDefaultJvmOpts(@Nullable Iterable<String> defaultJvmOpts) {
        EagerPropertySupport.setEager(getParameters().getDefaultJvmOpts(), defaultJvmOpts);
    }

    /**
     * The application's name.
     * @since 2.4
     */
    @Nullable
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.applicationName")
    public String getApplicationName() {
        return getParameters().getApplicationName().getOrNull();
    }

    /**
     * Sets the application name.
     *
     * @since 2.4
     */
    public void setApplicationName(@Nullable String applicationName) {
        EagerPropertySupport.setEager(getParameters().getApplicationName(), applicationName);
    }

    /**
     * The Git revision or tag.
     *
     * @since 9.4.0
     */
    @Incubating
    @Optional
    @Input
    public Property<String> getGitRef() {
        return getParameters().getGitRef();
    }

    /**
     * Sets the opts environment var.
     *
     * @since 2.4
     */
    public void setOptsEnvironmentVar(@Nullable String optsEnvironmentVar) {
        EagerPropertySupport.setEager(getParameters().getOptsEnvironmentVar(), optsEnvironmentVar);
    }

    /**
     * The class path for the application.
     * @since 2.4
     */
    @Nullable
    @Classpath
    @Optional
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.classpath")
    public FileCollection getClasspath() {
        return EagerPropertySupport.getEager(getParameters().getClasspath());
    }

    /**
     * Returns the module path handling for executing the main class.
     *
     * @since 6.4
     */
    @Nested
    public ModularitySpec getModularity() {
        return getParameters().getModularity();
    }

    /**
     * Sets the classpath.
     *
     * @since 2.4
     */
    public void setClasspath(@Nullable FileCollection classpath) {
        if (classpath == null) {
            getParameters().getClasspath().setFrom();
        } else {
            getParameters().getClasspath().setFrom(classpath);
        }
    }

    /**
     * The UNIX-like start script generator.
     * <p>
     * Defaults to an implementation of {@link TemplateBasedScriptGenerator}.
     * @since 2.4
     */
    @Nested
    @BackedByLazyProperty("parameters.unixStartScriptGenerator")
    public ScriptGenerator getUnixStartScriptGenerator() {
        return getParameters().getUnixStartScriptGenerator().getOrNull();
    }

    /**
     * Sets the unix start script generator.
     *
     * @since 2.4
     */
    public void setUnixStartScriptGenerator(ScriptGenerator unixStartScriptGenerator) {
        EagerPropertySupport.setEager(getParameters().getUnixStartScriptGenerator(), unixStartScriptGenerator);
    }

    /**
     * The Windows start script generator.
     * <p>
     * Defaults to an implementation of {@link TemplateBasedScriptGenerator}.
     * @since 2.4
     */
    @Nested
    @BackedByLazyProperty("parameters.windowsStartScriptGenerator")
    public ScriptGenerator getWindowsStartScriptGenerator() {
        return getParameters().getWindowsStartScriptGenerator().getOrNull();
    }

    /**
     * Sets the windows start script generator.
     *
     * @since 2.4
     */
    public void setWindowsStartScriptGenerator(ScriptGenerator windowsStartScriptGenerator) {
        EagerPropertySupport.setEager(getParameters().getWindowsStartScriptGenerator(), windowsStartScriptGenerator);
    }

    /**
     * Generate.
     *
     * @since 2.4
     */
    @TaskAction
    public void generate() {
        StartScriptGenerator generator = new StartScriptGenerator(getParameters().getUnixStartScriptGenerator().get(), getParameters().getWindowsStartScriptGenerator().get());
        JavaModuleDetector javaModuleDetector = getJavaModuleDetector();
        generator.setApplicationName(getApplicationName());
        generator.setGitRef(getGitRef().get());
        generator.setEntryPoint(getEntryPoint());
        generator.setDefaultJvmOpts(getDefaultJvmOpts());
        generator.setOptsEnvironmentVar(getOptsEnvironmentVar());
        // Custom templates can still reference this variable
        generator.setExitEnvironmentVar(computeExitEnvironmentVar());
        generator.setClasspath(getRelativePath(javaModuleDetector.inferClasspath(getMainModule().isPresent(), getClasspath())));
        generator.setModulePath(getRelativePath(javaModuleDetector.inferModulePath(getMainModule().isPresent(), getClasspath())));
        if (StringUtils.isEmpty(getExecutableDir())) {
            generator.setScriptRelPath(getUnixScriptFile().get().getAsFile().getName());
        } else {
            generator.setScriptRelPath(getExecutableDir() + "/" + getUnixScriptFile().get().getAsFile().getName());
        }
        generator.generateUnixScript(getUnixScriptFile().get().getAsFile());
        generator.generateWindowsScript(getWindowsScriptFile().get().getAsFile());
    }

    @Nullable
    private String computeExitEnvironmentVar() {
        if (!GUtil.isTrue(getApplicationName())) {
            return null;
        }

        return GUtil.toConstant(getApplicationName()) + "_EXIT_CONSOLE";
    }

    private AppEntryPoint getEntryPoint() {
        if (getMainModule().isPresent()) {
            return new MainModule(getMainModule().get(), getMainClass().getOrNull());
        }
        return new MainClass(getMainClass().getOrElse(""));
    }

    /**
     * Returns the relative classpath.
     *
     * @since 4.4
     */
    @Input
    @ToBeReplacedByLazyProperty(unreported = true, comment = "Skipped for report since method is protected")
    protected Iterable<String> getRelativeClasspath() {
        //a list instance is needed here, as org.gradle.internal.snapshot.ValueSnapshotter.processValue() does not support
        //serializing Iterators directly
        final FileCollection classpathNullable = getClasspath();
        if (classpathNullable == null) {
            return Collections.emptyList();
        }
        return getRelativePath(classpathNullable);
    }

    private Iterable<String> getRelativePath(FileCollection path) {
        return path.getFiles().stream().map(input -> "lib/" + input.getName()).collect(Collectors.toCollection(Lists::newArrayList));
    }


    // Not a lambda: the configuration cache must encode the class when the name is bound to a task output
    @NullMarked
    private static class WindowsScriptFileName implements Transformer<String, String> {
        @Override
        public String transform(String applicationName) {
            return applicationName + ".bat";
        }
    }
}
