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

package org.gradle.api.internal.tasks.compile;

import com.google.common.collect.ImmutableList;
import org.gradle.api.JavaVersion;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.internal.TaskInternal;
import org.gradle.api.internal.file.FileOperations;
import org.gradle.api.internal.file.FileTreeInternal;
import org.gradle.api.internal.tasks.compile.incremental.IncrementalCompilerFactory;
import org.gradle.api.internal.tasks.compile.incremental.recomp.JavaRecompilationSpecProvider;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.WorkResult;
import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.api.tasks.compile.ForkOptions;
import org.gradle.internal.file.Deleter;
import org.gradle.internal.jvm.JavaModuleDetector;
import org.gradle.internal.operations.BuildOperationRunner;
import org.gradle.internal.service.ServiceRegistry;
import org.gradle.jvm.toolchain.JavaCompiler;
import org.gradle.jvm.toolchain.JavaInstallationMetadata;
import org.gradle.jvm.toolchain.internal.DefaultToolchainJavaCompiler;
import org.gradle.jvm.toolchain.internal.JavaExecutableUtils;
import org.gradle.language.base.internal.compile.CompileSpec;
import org.gradle.language.base.internal.compile.Compiler;
import org.gradle.work.InputChanges;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.List;

/**
 * The action of both {@code JavaCompile} task types.
 */
@NullMarked
public class JavaCompileWork {
    private final TaskInternal task;
    private final ServiceRegistry services;
    private final FileCollection stableSources;
    private final @Nullable FileCollection classpath;
    private final @Nullable String sourceCompatibility;
    private final @Nullable String targetCompatibility;
    private final DirectoryProperty destinationDirectory;
    private final Property<JavaCompiler> javaCompiler;
    private final ModularitySpec modularity;
    private final CompileOptions options;
    private final File previousCompilationData;

    public JavaCompileWork(
        TaskInternal task,
        ServiceRegistry services,
        FileCollection stableSources,
        @Nullable FileCollection classpath,
        @Nullable String sourceCompatibility,
        @Nullable String targetCompatibility,
        DirectoryProperty destinationDirectory,
        Property<JavaCompiler> javaCompiler,
        ModularitySpec modularity,
        CompileOptions options,
        File previousCompilationData
    ) {
        this.task = task;
        this.services = services;
        this.stableSources = stableSources;
        this.classpath = classpath;
        this.sourceCompatibility = sourceCompatibility;
        this.targetCompatibility = targetCompatibility;
        this.destinationDirectory = destinationDirectory;
        this.javaCompiler = javaCompiler;
        this.modularity = modularity;
        this.options = options;
        this.previousCompilationData = previousCompilationData;
    }

    public void compile(InputChanges inputs) {
        DefaultJavaCompileSpec spec = createSpec();
        if (!options.isIncremental()) {
            performFullCompilation(spec);
        } else {
            performIncrementalCompilation(inputs, spec);
        }
    }

    private void performIncrementalCompilation(InputChanges inputs, DefaultJavaCompileSpec spec) {
        boolean isUsingCliCompiler = isUsingCliCompiler(spec);
        if (isUsingCliCompiler) {
            spec.getCompileOptions().setSupportsIncrementalCompilationAfterFailure(false);
        }
        spec.getCompileOptions().setSupportsCompilerApi(!isUsingCliCompiler);
        spec.getCompileOptions().setSupportsConstantAnalysis(!isUsingCliCompiler);
        spec.getCompileOptions().setPreviousCompilationDataFile(previousCompilationData);

        performCompilation(spec, makeIncremental(inputs, createCompiler()));
    }

    private Compiler<JavaCompileSpec> makeIncremental(InputChanges inputs, CleaningJavaCompiler<JavaCompileSpec> compiler) {
        FileTree sources = stableSources.getAsFileTree();
        return services.get(IncrementalCompilerFactory.class).makeIncremental(
            compiler,
            sources,
            createRecompilationSpec(inputs, sources)
        );
    }

    private JavaRecompilationSpecProvider createRecompilationSpec(InputChanges inputs, FileTree sources) {
        return new JavaRecompilationSpecProvider(
            services.get(Deleter.class),
            services.get(FileOperations.class),
            sources,
            inputs.isIncremental(),
            () -> inputs.getFileChanges(stableSources).iterator()
        );
    }

    private static boolean isUsingCliCompiler(DefaultJavaCompileSpec spec) {
        return spec instanceof CommandLineJavaCompileSpec;
    }

    private void performFullCompilation(DefaultJavaCompileSpec spec) {
        spec.setSourceFiles(stableSources);
        performCompilation(spec, createCompiler());
    }

    private CleaningJavaCompiler<JavaCompileSpec> createCompiler() {
        return new CleaningJavaCompiler<>(createToolchainCompiler(), task.getOutputs(), services.get(Deleter.class));
    }

    private <T extends CompileSpec> Compiler<T> createToolchainCompiler() {
        return spec -> {
            DefaultToolchainJavaCompiler compiler = (DefaultToolchainJavaCompiler) javaCompiler.get();
            return compiler.execute(spec);
        };
    }

    private void performCompilation(JavaCompileSpec spec, Compiler<JavaCompileSpec> compiler) {
        WorkResult result = new CompileJavaBuildOperationReportingCompiler(task, compiler, services.get(BuildOperationRunner.class)).execute(spec);
        task.setDidWork(result.getDidWork());
    }

    public DefaultJavaCompileSpec createSpec() {
        validateForkOptionsMatchToolchain();
        List<File> sourcesRoots = CompilationSourceDirs.inferSourceRoots((FileTreeInternal) stableSources.getAsFileTree());
        JavaModuleDetector javaModuleDetector = services.get(JavaModuleDetector.class);
        boolean isModule = JavaModuleDetector.isModuleSource(modularity.getInferModulePath().get(), sourcesRoots);
        boolean isSourcepathUserDefined = options.getSourcepath() != null && !options.getSourcepath().isEmpty();

        DefaultJavaCompileSpec spec = new DefaultJavaCompileSpecFactory(options, getToolchain()).create();

        spec.setDestinationDir(destinationDirectory.getAsFile().get());
        spec.setWorkingDir(services.get(ProjectLayout.class).getProjectDirectory().getAsFile());
        spec.setTempDir(task.getTemporaryDir());
        spec.setCompileClasspath(ImmutableList.copyOf(javaModuleDetector.inferClasspath(isModule, classpath)));
        spec.setModulePath(ImmutableList.copyOf(javaModuleDetector.inferModulePath(isModule, classpath)));

        spec.setAnnotationProcessorPath(options.getAnnotationProcessorPath() == null ? ImmutableList.of() : ImmutableList.copyOf(options.getAnnotationProcessorPath()));
        configureCompileOptions(spec);
        if (isModule && !isSourcepathUserDefined) {
            spec.getCompileOptions().setSourcepath(sourcesRoots);
        }
        spec.setSourcesRoots(sourcesRoots);

        if (!getToolchain().getLanguageVersion().canCompileOrRun(8)) {
            spec.getCompileOptions().setHeaderOutputDirectory(null);
        }
        return spec;
    }

    private void validateForkOptionsMatchToolchain() {
        if (!options.isFork()) {
            return;
        }

        File toolchainJavaHome = getToolchain().getInstallationPath().getAsFile();

        ForkOptions forkOptions = options.getForkOptions();
        @SuppressWarnings("deprecation")
        File customJavaHome = forkOptions.getJavaHome();
        if (customJavaHome != null) {
            JavaExecutableUtils.validateMatchingFiles(
                customJavaHome, "Toolchain from `javaHome` property on `ForkOptions`",
                toolchainJavaHome, "toolchain from `javaCompiler` property"
            );
        }

        String customExecutablePath = forkOptions.getExecutable();
        if (customExecutablePath != null) {
            // We do not match the custom executable against the compiler executable from the toolchain (javac),
            // because the custom executable can be set to the path of another tool in the toolchain such as a launcher (java).
            File customExecutableJavaHome = JavaExecutableUtils.resolveJavaHomeOfExecutable(customExecutablePath);
            JavaExecutableUtils.validateMatchingFiles(
                customExecutableJavaHome, "Toolchain from `executable` property on `ForkOptions`",
                toolchainJavaHome, "toolchain from `javaCompiler` property"
            );
        }
    }

    private void configureCompileOptions(DefaultJavaCompileSpec spec) {
        if (options.getRelease().isPresent()) {
            spec.setRelease(options.getRelease().get());
        } else {
            // Compatibility can be null if no convention was configured, e.g. when JavaBasePlugin is not applied
            String source = sourceCompatibility == null
                ? JavaVersion.toVersion(getToolchain().getLanguageVersion().asInt()).toString()
                : sourceCompatibility;
            spec.setSourceCompatibility(source);
            spec.setTargetCompatibility(targetCompatibility == null ? source : targetCompatibility);
        }
        spec.setCompileOptions(options);
    }

    private JavaInstallationMetadata getToolchain() {
        return javaCompiler.get().getMetadata();
    }
}
