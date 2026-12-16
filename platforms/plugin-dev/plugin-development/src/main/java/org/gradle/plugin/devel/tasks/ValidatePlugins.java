/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.plugin.devel.tasks;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.internal.DocumentationRegistry;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.problems.ProblemId;
import org.gradle.api.problems.ProblemReporter;
import org.gradle.api.problems.Problems;
import org.gradle.api.problems.internal.DefaultProblemId;
import org.gradle.api.problems.internal.ProblemInternal;
import org.gradle.api.problems.internal.ProblemsInternal;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.deprecation.Documentation;
import org.gradle.internal.execution.WorkValidationException;
import org.gradle.internal.execution.WorkValidationUtils;
import org.gradle.internal.jvm.SupportedJavaVersions;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.plugin.devel.tasks.internal.ValidateAction;
import org.gradle.plugin.devel.tasks.internal.ValidationProblemSerialization;
import org.gradle.problems.internal.rendering.ProblemWriter;
import org.gradle.workers.WorkerExecutor;

import javax.inject.Inject;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.Files.readAllBytes;

/**
 * Validates plugins by checking property annotations on work items like tasks and artifact transforms.
 *
 * This task should be used in Gradle plugin projects for doing static analysis on the plugin classes.
 *
 * The <a href="https://docs.gradle.org/current/userguide/java_gradle_plugin.html" target="_top">java-gradle-plugin</a> adds
 * a {@code validatePlugins} task, though if you cannot use this plugin then you need to register the task yourself.
 *
 * See the user guide for more information on
 * <a href="https://docs.gradle.org/current/userguide/incremental_build.html" target="_top">incremental build</a> and
 * <a href="https://docs.gradle.org/current/userguide/build_cache.html#sec:task_output_caching" target="_top">caching task outputs</a>.
 *
 * @since 6.0
 */
@CacheableTask
public abstract class ValidatePlugins extends DefaultTask {

    /**
     * Creates a new {@code ValidatePlugins}.
     *
     * @since 6.0
     */
    @SuppressWarnings("this-escape")
    public ValidatePlugins() {
        getEnableStricterValidation().convention(false);
        getIgnoreFailures().convention(false);
        getFailOnWarning().convention(true);

        JavaToolchainService toolchainService = getProject().getExtensions().findByType(JavaToolchainService.class);
        if (toolchainService != null) {
            JavaPluginExtension javaPlugin = getProject().getExtensions().findByType(JavaPluginExtension.class);
            if (javaPlugin != null) {
                createToolchainConvention(toolchainService, javaPlugin);
            } else {
                getLauncher().convention(toolchainService.launcherFor(spec -> {}));
            }
        }
    }

    private void createToolchainConvention(JavaToolchainService toolchainService, JavaPluginExtension javaPlugin) {
        getLauncher().convention(
            toolchainService.launcherFor(javaPlugin.getToolchain()).zip(toolchainService.launcherFor(spec -> {}), (project, current) -> {
                if (project.getMetadata().getLanguageVersion().canCompileOrRun(SupportedJavaVersions.MINIMUM_DAEMON_JAVA_VERSION)) {
                    // We use the project toolchain only if it is compatible with the minimum required version for the daemon
                    return project;
                } else {
                    // Otherwise we fall back to the daemon JVM
                    return current;
                }
            }));
    }

    /**
     * Validate task classes.
     *
     * @since 6.0
     */
    @TaskAction
    public void validateTaskClasses() throws IOException {
        getWorkerExecutor()
            .processIsolation(spec -> {
                if (getLauncher().isPresent()) {
                    JavaLauncher launcher = getLauncher().get();
                    if (!launcher.getMetadata().getLanguageVersion().canCompileOrRun(SupportedJavaVersions.MINIMUM_DAEMON_JAVA_VERSION)) {
                        Problems problems = getServices().get(Problems.class);
                        ProblemId problemId = problems.getGroups().getGradle().getBuildDefinition().problemId("Running task ValidatePlugins with an unsupported Java Toolchain");
                        ProblemReporter problemReporter = problems.getReporter();
                        GradleException exception = new GradleException("Running task ValidatePlugins with Java Toolchain lower than " + SupportedJavaVersions.MINIMUM_DAEMON_JAVA_VERSION + " is not supported.");
                        throw problemReporter.throwing(
                            exception,
                            problemReporter.create(problemId, problemSpec -> {
                                problemSpec.documentedAt(Documentation.upgradeMinorGuide(9, "validate_plugins_java_version").getUrl());
                                problemSpec.contextualLabel(exception.getMessage());
                            })
                        );

                    }
                    spec.getForkOptions().setExecutable(launcher.getExecutablePath());
                } else {
                    Problems problems = getServices().get(Problems.class);
                    ProblemId problemId = problems.getGroups().getGradle().getBuildDefinition().problemId("Using task ValidatePlugins without applying the Java Toolchain plugin");
                    ProblemReporter problemReporter = problems.getReporter();
                    GradleException exception = new GradleException("Using task ValidatePlugins without applying the Java Toolchain plugin is not supported.");
                    throw problemReporter.throwing(
                        exception,
                        problemReporter.create(problemId, problemSpec -> {
                            problemSpec.documentedAt(Documentation.upgradeMajorGuide(9, "validate_plugins_without_java_toolchain_90").getUrl());
                            problemSpec.contextualLabel(exception.getMessage());
                        })
                    );
                }
                // The classpath includes both the plugin classes and the dependencies:
                spec.getClasspath().setFrom(getClasspath());
            })
            .submit(ValidateAction.class, params -> {
                params.getClasses().setFrom(getClasses());
                params.getOutputFile().set(getOutputFile());
                params.getEnableStricterValidation().set(getEnableStricterValidation());
            });
        getWorkerExecutor().await();

        ValidationProblemSerialization.SerializationResult parsedProblems = ValidationProblemSerialization.deserialize(
            new String(readAllBytes(getOutputFile().get().getAsFile().toPath()), UTF_8),
            getServices().get(ProblemsInternal.class).getGroups()
        );
        List<? extends ProblemInternal> warnings = parsedProblems.getWarnings();
        List<ProblemInternal> errors = new ArrayList<>(parsedProblems.getErrors());
        if (getIgnoreFailures().get()) {
            // The task only logs errors, so log these with them, as Gradle 10 will
            errors.addAll(WorkValidationUtils.deduplicate(parsedProblems.getFutureErrors()));
        } else {
            nagAboutFutureErrors(parsedProblems.getFutureErrors());
        }

        if (errors.isEmpty() && warnings.isEmpty()) {
            getLogger().info("Plugin validation finished without warnings.");
        } else if (getFailOnWarning().get() || !errors.isEmpty()) {
            if (getIgnoreFailures().get()) {
                getLogger().warn("Plugin validation finished with errors. {}{}{}",
                    annotateTaskPropertiesDoc(),
                    System.lineSeparator(),
                    renderProblems(warnings, errors));
            } else {
                ProblemReporter reporter = getServices().get(ProblemsInternal.class).getReporter();
                List<ProblemInternal> reportedProblems = WorkValidationUtils.deduplicateAndTruncate(Stream.concat(warnings.stream(), errors.stream()).collect(toImmutableList()));
                WorkValidationException exception = WorkValidationException.withSummaryForPlugin(reportedProblems.size(), List.of(annotateTaskPropertiesDoc()));
                throw reporter.throwing(exception, reportedProblems);
            }
        } else {
            getLogger().warn("Plugin validation finished with warnings:{}{}",
                System.lineSeparator(),
                renderProblems(warnings, errors));
        }
    }

    /**
     * Nags about the problems that only stricter validation fails on in Gradle 9. Gradle 10 fails on them in all plugin builds.
     */
    private static void nagAboutFutureErrors(List<? extends ProblemInternal> futureErrors) {
        for (ProblemInternal problem : WorkValidationUtils.deduplicate(futureErrors)) {
            DeprecationLogger.deprecateBehaviour(WorkValidationUtils.singleLineWarning(problem) + ".")
                .withProblemName(DefaultProblemId.displayNameOf(problem.getDefinition().getId()))
                .willBecomeAnErrorInGradle10()
                .withUpgradeGuideSection(9, "deprecated_plugin_validation_without_stricter_checks")
                .nagUser();
        }
    }

    private static String renderProblems(List<? extends ProblemInternal> warnings, List<? extends ProblemInternal> errors) {
        List<ProblemInternal> all = Stream.concat(warnings.stream(), errors.stream()).collect(toImmutableList());
        StringWriter writer = new StringWriter();
        ProblemWriter.simple().write(all, writer);
        return writer.toString();
    }

    private String annotateTaskPropertiesDoc() {
        return getDocumentationRegistry().getDocumentationRecommendationFor("on how to annotate task properties", "incremental_build", "sec:task_input_output_annotations");
    }

    /**
     * The classes to validate.
     * @since 6.0
     */
    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getClasses();

    /**
     * The classpath used to load the classes under validation.
     * <p>
     * Includes the classes under validation and both the runtime-scoped dependencies and the compile-scoped ones.
     * @since 6.0
     */
    @Classpath
    public abstract ConfigurableFileCollection getClasspath();

    /**
     * The toolchain launcher used to execute workers when forking.
     *
     * @since 8.1.
     */
    @Nested
    @Optional
    @Incubating
    public abstract Property<JavaLauncher> getLauncher();

    /**
     * Specifies whether the build should break when plugin verifications fails.
     * @since 6.0
     */
    @Input
    public abstract Property<Boolean> getIgnoreFailures();

    /**
     * Returns whether the build should break when the verifications performed by this task detects a warning.
     * @since 6.0
     */
    @Input
    public abstract Property<Boolean> getFailOnWarning();

    /**
     * Enable the stricter validation for cacheable tasks for all tasks.
     * @since 6.0
     */
    @Input
    public abstract Property<Boolean> getEnableStricterValidation();

    /**
     * Returns the output file to store the report in.
     * @since 6.0
     */
    @OutputFile
    public abstract RegularFileProperty getOutputFile();

    @Inject
    abstract protected DocumentationRegistry getDocumentationRegistry();

    @Inject
    abstract protected WorkerExecutor getWorkerExecutor();
}
