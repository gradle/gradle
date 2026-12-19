/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.api.plugins.antlr;

import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.FileType;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.internal.file.UnsetAwareFileCollection;
import org.gradle.api.plugins.antlr.internal.AntlrExecuter;
import org.gradle.api.plugins.antlr.internal.AntlrResult;
import org.gradle.api.plugins.antlr.internal.AntlrSourceGenerationException;
import org.gradle.api.plugins.antlr.internal.AntlrSpec;
import org.gradle.api.plugins.antlr.internal.AntlrSpecFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.SourceTask;
import org.gradle.api.tasks.TaskAction;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.file.Deleter;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.process.internal.JavaExecHandleBuilder;
import org.gradle.process.internal.worker.MultiRequestClient;
import org.gradle.process.internal.worker.MultiRequestWorkerProcessBuilder;
import org.gradle.process.internal.worker.WorkerProcessFactory;
import org.gradle.work.ChangeType;
import org.gradle.work.FileChange;
import org.gradle.work.InputChanges;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Generates parsers from Antlr grammars.
 * @since 0.9
 */
@SuppressWarnings("this-escape")
@NullMarked
@CacheableTask
public abstract class AntlrTask extends SourceTask {
    private FileCollection sourceSetDirectories;
    private final FileCollection stableSources = getProject().files((Callable<Object>) this::getSource);

    /**
     * Creates a new {@code AntlrTask}.
     *
     * @since 0.9
     */
    public AntlrTask() {
        getTrace().convention(false);
        getTraceLexer().convention(false);
        getTraceParser().convention(false);
        getTraceTreeWalker().convention(false);
        getArguments().convention(Collections.emptyList());
    }

    /**
     * Specifies that all rules call {@code traceIn}/{@code traceOut}.
     * @since 0.9
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getTrace();

    /**
     * Same as {@link #getTrace()}. Kept so that Kotlin {@code isTrace = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsTrace() {
        return getTrace();
    }

    /**
     * Sets the trace.
     *
     * @since 0.9
     */
    public void setTrace(boolean trace) {
        getTrace().set(trace);
    }

    /**
     * Specifies that all lexer rules call {@code traceIn}/{@code traceOut}.
     * @since 0.9
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getTraceLexer();

    /**
     * Same as {@link #getTraceLexer()}. Kept so that Kotlin {@code isTraceLexer = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsTraceLexer() {
        return getTraceLexer();
    }

    /**
     * Sets the trace lexer.
     *
     * @since 0.9
     */
    public void setTraceLexer(boolean traceLexer) {
        getTraceLexer().set(traceLexer);
    }

    /**
     * Specifies that all parser rules call {@code traceIn}/{@code traceOut}.
     * @since 0.9
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getTraceParser();

    /**
     * Same as {@link #getTraceParser()}. Kept so that Kotlin {@code isTraceParser = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsTraceParser() {
        return getTraceParser();
    }

    /**
     * Sets the trace parser.
     *
     * @since 0.9
     */
    public void setTraceParser(boolean traceParser) {
        getTraceParser().set(traceParser);
    }

    /**
     * Specifies that all tree walker rules call {@code traceIn}/{@code traceOut}.
     * @since 0.9
     */
    @Input
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getTraceTreeWalker();

    /**
     * Same as {@link #getTraceTreeWalker()}. Kept so that Kotlin {@code isTraceTreeWalker = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public Property<Boolean> getIsTraceTreeWalker() {
        return getTraceTreeWalker();
    }

    /**
     * Sets the trace tree walker.
     *
     * @since 0.9
     */
    public void setTraceTreeWalker(boolean traceTreeWalker) {
        getTraceTreeWalker().set(traceTreeWalker);
    }

    /**
     * The maximum heap size for the forked antlr process (ex: '1g').
     * @since 2.3
     */
    @Internal
    @ReplacesEagerProperty
    public abstract Property<String> getMaxHeapSize();

    /**
     * Sets the max heap size.
     *
     * @since 2.3
     */
    public void setMaxHeapSize(String maxHeapSize) {
        getMaxHeapSize().set(maxHeapSize);
    }

    /**
     * Sets the arguments.
     *
     * @since 2.3
     */
    public void setArguments(List<String> arguments) {
        if (arguments != null) {
            getArguments().set(arguments);
        }
    }


    /**
     * List of command-line arguments passed to the antlr process
     *
     * @return The antlr command-line arguments
     * @since 2.3
     */
    @Input
    @ReplacesEagerProperty
    public abstract ListProperty<String> getArguments();

    /**
     * Returns the directory to generate the parser source files into.
     *
     * @return The output directory.
     * @since 0.9
     */
    @OutputDirectory
    @ReplacesEagerProperty
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * Specifies the directory to generate the parser source files into.
     *
     * @param outputDirectory The output directory. Must not be null.
     * @since 0.9
     */
    public void setOutputDirectory(File outputDirectory) {
        getOutputDirectory().fileValue(outputDirectory);
    }

    /**
     * Returns the classpath containing the Ant ANTLR task implementation.
     *
     * @return The Ant task implementation classpath.
     * @since 0.9
     */
    @Classpath
    @ReplacesEagerProperty(adapter = AntlrClasspathAdapter.class)
    public abstract ConfigurableFileCollection getAntlrClasspath();

    static class AntlrClasspathAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getAntlrClasspath(AntlrTask self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getAntlrClasspath());
        }
    }

    /**
     * Specifies the classpath containing the Ant ANTLR task implementation.
     *
     * @param antlrClasspath The Ant task implementation classpath. Must not be null.
     * @since 0.9
     */
    protected void setAntlrClasspath(FileCollection antlrClasspath) {
        if (antlrClasspath == null) {
            getAntlrClasspath().setFrom();
        } else {
            getAntlrClasspath().setFrom(antlrClasspath);
        }
    }

    @Inject
    protected abstract WorkerProcessFactory getWorkerProcessBuilderFactory();

    @Inject
    protected abstract ProjectLayout getProjectLayout();

    /**
     * Generate the parsers.
     *
     * @since 6.0
     */
    @TaskAction
    public void execute(InputChanges inputChanges) {
        Set<File> grammarFiles = new HashSet<>();
        FileCollection stableSources = getStableSources();
        if (inputChanges.isIncremental()) {
            boolean rebuildRequired = false;
            for (FileChange fileChange : inputChanges.getFileChanges(stableSources)) {
                if (fileChange.getFileType() == FileType.FILE) {
                    if (fileChange.getChangeType() == ChangeType.REMOVED) {
                        rebuildRequired = true;
                        break;
                    }
                    grammarFiles.add(fileChange.getFile());
                }
            }
            if (rebuildRequired) {
                try {
                    getDeleter().ensureEmptyDirectory(getOutputDirectory().getAsFile().get());
                } catch (IOException ex) {
                    throw UncheckedException.throwAsUncheckedException(ex);
                }
                grammarFiles.addAll(stableSources.getFiles());
            }
        } else {
            grammarFiles.addAll(stableSources.getFiles());
        }

        AntlrSpec spec = new AntlrSpecFactory().create(this, grammarFiles, sourceSetDirectories);
        MultiRequestClient<AntlrSpec, AntlrResult> client = getAntlrWorkerClient(spec);

        AntlrResult result;
        try {
            client.start();
            result = client.run(spec);
        } finally {
            client.stop();
        }

        evaluate(result);
    }

    private MultiRequestClient<AntlrSpec, AntlrResult> getAntlrWorkerClient(AntlrSpec spec) {
        MultiRequestWorkerProcessBuilder<AntlrSpec, AntlrResult> builder =
            getWorkerProcessBuilderFactory().multiRequestWorker(AntlrExecuter.class);

        builder.setBaseName("Gradle ANTLR Worker");
        builder.applicationClasspath(getAntlrClasspath());
        builder.sharedPackages("antlr", "org.antlr");

        JavaExecHandleBuilder javaCommand = builder.getJavaCommand();
        javaCommand.getWorkingDirectory().set(projectDir());
        javaCommand.setMaxHeapSize(spec.getMaxHeapSize());
        javaCommand.systemProperty("ANTLR_DO_NOT_EXIT", "true");
        javaCommand.redirectErrorStream();

        return builder.build();
    }

    private void evaluate(AntlrResult result) {
        int errorCount = result.getErrorCount();
        if (errorCount < 0) {
            throw new AntlrSourceGenerationException("There were errors during grammar generation", result.getException());
        } else if (errorCount == 1) {
            throw new AntlrSourceGenerationException("There was 1 error during grammar generation", result.getException());
        } else if (errorCount > 1) {
            throw new AntlrSourceGenerationException("There were "
                + errorCount
                + " errors during grammar generation", result.getException());
        }
    }

    private File projectDir() {
        return getProjectLayout().getProjectDirectory().getAsFile();
    }

    /**
     * Sets the source for this task. Delegates to {@link #setSource(Object)}.
     *
     * If the source is of type {@link SourceDirectorySet}, then the relative path of each source grammar files
     * is used to determine the relative output path of the generated source
     * If the source is not of type {@link SourceDirectorySet}, then the generated source files end up
     * flattened in the specified output directory.
     *
     * @param source The source.
     * @since 4.0
     */
    @Override
    public void setSource(FileTree source) {
        setSource((Object) source);
    }

    /**
     * Sets the source for this task. Delegates to {@link SourceTask#setSource(Object)}.
     *
     * If the source is of type {@link SourceDirectorySet}, then the relative path of each source grammar files
     * is used to determine the relative output path of the generated source
     * If the source is not of type {@link SourceDirectorySet}, then the generated source files end up
     * flattened in the specified output directory.
     *
     * @param source The source.
     */
    @Override
    public void setSource(Object source) {
        super.setSource(source);
        if (source instanceof SourceDirectorySet) {
            this.sourceSetDirectories = ((SourceDirectorySet) source).getSourceDirectories();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Internal("tracked via stableSources")
    @NotToBeReplacedByLazyProperty(because = "Read-only FileTree view of the source")
    public FileTree getSource() {
        return super.getSource();
    }

    /**
     * The sources for incremental change detection.
     *
     * @since 6.0
     */
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    @InputFiles
    protected FileCollection getStableSources() {
        return stableSources;
    }

    @Inject
    protected abstract Deleter getDeleter();

    /**
     * Sets the package to be used when generating the parser source files.  Supported only when using Antlr 4.
     *
     * This will add a "-package" argument to the ANTLR command line as well as adjust the target directory to generate sources into a package-specific subdirectory of {@link #getOutputDirectory()}.
     *
     * For example, if the package name is set to "com.foo.bar" and the output directory is set to "path/to/output", the sources will be generated into "path/to/output/com/foo/bar".
     *
     * @since 9.1.0
     */
    @Input
    @Optional
    @Incubating
    abstract public Property<String> getPackageName();
}
