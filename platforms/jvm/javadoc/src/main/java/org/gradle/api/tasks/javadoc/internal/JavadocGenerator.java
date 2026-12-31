/*
 * Copyright 2014 the original author or authors.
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

package org.gradle.api.tasks.javadoc.internal;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.gradle.api.GradleException;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.internal.tasks.javadoc.JavadocToolExitException;
import org.gradle.api.internal.tasks.javadoc.JavadocWorkAction;
import org.gradle.api.tasks.WorkResult;
import org.gradle.api.tasks.WorkResults;
import org.gradle.external.javadoc.MinimalJavadocOptions;
import org.gradle.external.javadoc.internal.JavadocExecHandleBuilder;
import org.gradle.internal.jvm.SupportedJavaVersions;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.jvm.toolchain.internal.JavaToolchain;
import org.gradle.process.JavaForkOptions;
import org.gradle.process.ProcessExecutionException;
import org.gradle.process.internal.ExecAction;
import org.gradle.process.internal.ExecActionFactory;
import org.gradle.process.internal.util.MergeOptionsUtil;
import org.gradle.process.internal.worker.WorkerProcessException;
import org.gradle.util.internal.GFileUtils;
import org.gradle.workers.WorkQueue;
import org.gradle.workers.WorkerExecutionException;
import org.gradle.workers.WorkerExecutor;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * Runs the javadoc tool for a {@link JavadocSpec}.
 * <p>
 * Javadoc runs in a worker process of the Worker API, started from the java executable of the javadoc toolchain.
 * Later javadoc invocations of the build with compatible JVM options reuse the worker process.
 * <p>
 * Some invocations run the {@code javadoc} executable of the toolchain in a new process instead,
 * as before Gradle 10: see {@link #reasonToRunExternally}.
 */
@ServiceScope(Scope.Project.class)
public class JavadocGenerator {

    private final static Logger LOG = LoggerFactory.getLogger(JavadocGenerator.class);

    /**
     * Prefixes of {@code -J} flags that can become JVM arguments of a reusable worker.
     * <p>
     * Other flags keep running the javadoc launcher: some change what the launcher does, for example {@code -version},
     * and some would affect every later invocation that reuses the worker, for example {@code -Xlog} or {@code -javaagent}.
     */
    private static final List<String> WORKER_JVM_ARGUMENT_PREFIXES = ImmutableList.of(
        "-D",
        "-XX:",
        "-Xmx",
        "-Xms",
        "-Xss",
        "-ea",
        "-da",
        "-esa",
        "-dsa",
        "-enableassertions",
        "-disableassertions",
        "-enablesystemassertions",
        "-disablesystemassertions",
        "--add-opens",
        "--add-exports",
        "--add-reads",
        "--add-modules",
        "--enable-native-access"
    );

    /**
     * JVM options that can take their value as the next argument.
     */
    private static final Set<String> JVM_OPTIONS_WITH_SEPARATE_VALUE = ImmutableSet.of(
        "--add-opens",
        "--add-exports",
        "--add-reads",
        "--add-modules",
        "--enable-native-access"
    );

    private final ExecActionFactory execActionFactory;
    private final WorkerExecutor workerExecutor;

    public JavadocGenerator(ExecActionFactory execActionFactory, WorkerExecutor workerExecutor) {
        this.execActionFactory = execActionFactory;
        this.workerExecutor = workerExecutor;
    }

    public WorkResult execute(JavadocSpec spec, JavaToolchain toolchain) {
        writeOptionsFile(spec);

        String reasonToRunExternally = reasonToRunExternally(spec, toolchain);
        if (reasonToRunExternally == null) {
            return executeInWorker(spec, toolchain);
        }
        LOG.info("Running javadoc in a new process: {}.", reasonToRunExternally);
        return executeExternally(spec);
    }

    private static void writeOptionsFile(JavadocSpec spec) {
        MinimalJavadocOptions options = spec.getOptions();
        try {
            if (options instanceof TaskJavadocOptions) {
                // Write absolute paths, so that the options file works from any working directory
                ((TaskJavadocOptions) options).write(spec.getOptionsFile(), spec.getWorkingDir());
            } else {
                options.write(spec.getOptionsFile());
            }
        } catch (IOException e) {
            throw new GradleException("Failed to store javadoc options.", e);
        }
    }

    /**
     * Returns why the javadoc invocation cannot run in a reusable worker, or {@code null} if it can.
     */
    @Nullable
    private static String reasonToRunExternally(JavadocSpec spec, JavaToolchain toolchain) {
        if (!toolchain.getLanguageVersion().canCompileOrRun(SupportedJavaVersions.MINIMUM_WORKER_JAVA_VERSION)) {
            return "a Gradle worker process needs Java " + SupportedJavaVersions.MINIMUM_WORKER_JAVA_VERSION + " or later, but the javadoc tool is from Java " + toolchain.getLanguageVersion();
        }
        MinimalJavadocOptions options = spec.getOptions();
        if (!toolchain.getLanguageVersion().canCompileOrRun(9) && loadsDocletsOrTaglets(options)) {
            // Java 8 javadoc keeps them reachable after the run, and with them their jars open
            return "Java 8 javadoc does not release the doclet path and taglet path after the run";
        }
        if (!options.getOptionFiles().isEmpty()) {
            // Their content can have paths relative to the project directory, which is not the working directory of a worker
            return "additional option files are used";
        }
        return reasonJvmArgumentsCannotRunInWorker(options.getJFlags());
    }

    /**
     * Returns whether javadoc loads a doclet or taglets from a doclet path or a taglet path.
     */
    private static boolean loadsDocletsOrTaglets(MinimalJavadocOptions options) {
        if (options instanceof TaskJavadocOptions) {
            TaskJavadocOptions taskOptions = (TaskJavadocOptions) options;
            return taskOptions.hasValue("docletpath") || taskOptions.hasValue("tagletpath");
        }
        return !options.getDocletpath().isEmpty();
    }

    @Nullable
    private static String reasonJvmArgumentsCannotRunInWorker(List<String> jFlags) {
        boolean expectingValue = false;
        for (String flag : jFlags) {
            if (expectingValue && !flag.startsWith("-")) {
                expectingValue = false;
                continue;
            }
            expectingValue = false;
            if (WORKER_JVM_ARGUMENT_PREFIXES.stream().noneMatch(flag::startsWith) || isDiagnosticOutputOption(flag)) {
                return "the -J flag '" + flag + "' is not supported by javadoc workers";
            }
            if (JVM_OPTIONS_WITH_SEPARATE_VALUE.contains(flag)) {
                expectingValue = true;
            }
            if (flag.startsWith("-Xmx") || flag.startsWith("-Xms")) {
                try {
                    MergeOptionsUtil.getHeapSizeMb(flag.substring(4));
                } catch (InvalidUserDataException e) {
                    return "the heap size in the -J flag '" + flag + "' is not supported by javadoc workers";
                }
            }
        }
        return null;
    }

    /**
     * Returns whether the flag makes the JVM print diagnostics, which would show up in the output of later invocations.
     */
    private static boolean isDiagnosticOutputOption(String flag) {
        return flag.startsWith("-XX:+Print") || flag.startsWith("-XX:+Trace") || flag.startsWith("-XX:+Log") || flag.startsWith("-XX:+Verbose");
    }

    private WorkResult executeInWorker(JavadocSpec spec, JavaToolchain toolchain) {
        MinimalJavadocOptions options = spec.getOptions();
        List<String> jvmArguments = options.getJFlags();
        List<String> arguments = ImmutableList.of("@" + spec.getOptionsFile().getAbsolutePath());

        String commandLine = commandLine(spec.getExecutable(), jvmArguments, arguments);
        LOG.info("Running javadoc in a worker process with Java installation '{}'. Equivalent command line: {}", toolchain.getInstallationPath(), commandLine);

        WorkQueue workQueue = workerExecutor.processIsolation(worker -> {
            JavaForkOptions forkOptions = worker.getForkOptions();
            forkOptions.setExecutable(toolchain.findExecutable("java").getAsFile().getAbsolutePath());
            // A -J-Dfile.encoding flag in the JVM arguments still wins
            forkOptions.setDefaultCharacterEncoding(launcherDefaultCharacterEncoding(toolchain));
            forkOptions.jvmArgs(jvmArguments);
        });
        boolean loadsDocletsOrTaglets = loadsDocletsOrTaglets(options);
        workQueue.submit(JavadocWorkAction.class, parameters -> {
            parameters.getArguments().set(arguments);
            parameters.getLoadsDocletsOrTaglets().set(loadsDocletsOrTaglets);
        });
        try {
            workQueue.await();
        } catch (WorkerExecutionException e) {
            Throwable failure = workFailure(e);
            if (failure instanceof JavadocToolExitException && spec.isIgnoreFailures()) {
                return WorkResults.didWork(true);
            }
            throw javadocGenerationFailed(spec, commandLine, failure);
        }
        return WorkResults.didWork(true);
    }

    /**
     * Returns the failure of the javadoc work item, without the exceptions that the worker executor wraps it in.
     * <p>
     * They are contextual, and failure reports would show them in place of the javadoc failure.
     */
    private static Throwable workFailure(WorkerExecutionException e) {
        if (e.getCauses().size() != 1) {
            return e;
        }
        // "A failure occurred while executing ..."
        Throwable failure = e.getCauses().get(0);
        if (failure.getCause() != null) {
            failure = failure.getCause();
        }
        if (failure instanceof WorkerProcessException && failure.getCause() != null) {
            // The worker process failed, for example because a doclet called System.exit
            failure = failure.getCause();
        }
        return failure;
    }

    /**
     * Returns the default character encoding that the javadoc launcher of the toolchain would have.
     * <p>
     * A worker would otherwise get the default encoding of the Gradle daemon, which can differ, for example when the daemon runs on Java 18 or later and the toolchain is older.
     * Javadoc reads source files without an {@code -encoding} option, and the options file, with this encoding.
     */
    private static String launcherDefaultCharacterEncoding(JavaToolchain toolchain) {
        if (toolchain.getLanguageVersion().canCompileOrRun(18)) {
            // JEP 400: UTF-8 by default
            return StandardCharsets.UTF_8.name();
        }
        // The encoding of the platform, which the daemon, on Java 17 or later, knows
        String nativeEncoding = System.getProperty("native.encoding");
        return nativeEncoding != null ? nativeEncoding : Charset.defaultCharset().name();
    }

    private WorkResult executeExternally(JavadocSpec spec) {
        JavadocExecHandleBuilder javadocExecHandleBuilder = new JavadocExecHandleBuilder(execActionFactory);
        javadocExecHandleBuilder.setExecutable(spec.getExecutable());
        javadocExecHandleBuilder.execDirectory(spec.getWorkingDir()).options(spec.getOptions()).optionsFile(spec.getOptionsFile());

        ExecAction execAction = javadocExecHandleBuilder.getExecHandle();
        if (spec.isIgnoreFailures()) {
            execAction.setIgnoreExitValue(true);
        }

        try {
            execAction.execute();
        } catch (ProcessExecutionException e) {
            throw javadocGenerationFailed(spec, String.join(" ", execAction.getCommandLine()), e);
        }

        return WorkResults.didWork(true);
    }

    private static String commandLine(@Nullable String executable, List<String> jvmArguments, List<String> arguments) {
        StringBuilder commandLine = new StringBuilder(executable == null ? "javadoc" : executable);
        for (String jvmArgument : jvmArguments) {
            commandLine.append(" -J").append(jvmArgument);
        }
        for (String argument : arguments) {
            commandLine.append(' ').append(argument);
        }
        return commandLine.toString();
    }

    private static GradleException javadocGenerationFailed(JavadocSpec spec, String commandLine, Throwable cause) {
        LOG.info("Problems generating Javadoc."
            + "\n  Command line issued: " + commandLine
            + "\n  Generated Javadoc options file has following contents:\n------\n{}------", GFileUtils.readFileQuietly(spec.getOptionsFile()));
        return new GradleException(String.format("Javadoc generation failed. Generated Javadoc options file (useful for troubleshooting): '%s'", spec.getOptionsFile()), cause);
    }
}
