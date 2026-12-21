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

package org.gradle.api.internal.tasks.testing;

import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.tasks.testing.v2.Test;
import org.gradle.internal.file.PathToFileResolver;
import org.gradle.jvm.toolchain.JavaToolchainSpec;
import org.gradle.jvm.toolchain.internal.SpecificInstallationToolchainSpec;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.JavaDebugOptions;
import org.gradle.process.JavaForkOptions;
import org.gradle.process.internal.DefaultProcessForkOptions;
import org.gradle.process.internal.JvmOptions;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The eager JVM process options of a test task, on the lazy properties of {@link Test}.
 */
@NullMarked
public class TestForkOptionsAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(TestForkOptionsAdapter.class);

    public static JavaToolchainSpec toolchainSpecOf(String executable, PropertyFactory propertyFactory) {
        return SpecificInstallationToolchainSpec.fromJavaExecutable(propertyFactory, executable);
    }

    public static void workingDir(Test task, Object dir, PathToFileResolver resolver) {
        DefaultProcessForkOptions.setWorkingDirectory(task.getWorkingDirectory(), dir, resolver);
    }

    public static void executable(Test task, @Nullable Object executable) {
        task.getExecutable().set(executable == null ? null : executable.toString());
    }

    // MapProperty does not accept null values; a null system property becomes "-Dname"
    public static void systemProperty(Test task, String name, @Nullable Object value) {
        task.getSystemProperties().put(name, value == null ? "" : value);
    }

    public static void systemProperties(Test task, Map<String, ?> properties) {
        properties.forEach((name, value) -> systemProperty(task, name, value));
    }

    public static void jvmArgs(Test task, Iterable<?> arguments) {
        JvmOptions.parseJvmArgs(arguments, new JvmOptions.JvmArgumentsVisitor() {
            @Override
            public void enableAssertions(boolean enabled) {
                task.getEnableAssertions().set(enabled);
            }

            @Override
            public void minHeapSize(String heapSize) {
                task.getMinHeapSize().set(heapSize);
            }

            @Override
            public void maxHeapSize(String heapSize) {
                task.getMaxHeapSize().set(heapSize);
            }

            @Override
            public void bootstrapClasspath(Object... classpath) {
                task.getBootstrapClasspath().setFrom(classpath);
            }

            @Override
            public void systemProperty(String name, String value) {
                TestForkOptionsAdapter.systemProperty(task, name, value);
            }

            @Override
            public void jvmArg(String argument) {
                task.getJvmArgs().add(argument);
            }
        });
        // Reads the JVM arguments only when debugging is enabled, so that they stay lazy otherwise
        if (task.getDebug().get()) {
            List<String> debugArgs = JvmOptions.collectDebugArgs(task.getJvmArgs().get());
            if (!debugArgs.isEmpty()) {
                LOGGER.warn("Debug configuration ignored in favor of the supplied JVM arguments: " + debugArgs);
                task.getDebug().set(false);
            }
        }
    }

    public static void setJvmArgs(Test task, @Nullable Iterable<?> arguments) {
        task.getJvmArgs().empty();
        if (arguments != null) {
            jvmArgs(task, arguments);
        }
    }

    public static void setAllJvmArgs(Test task, Iterable<?> arguments) {
        task.getSystemProperties().empty();
        task.getMinHeapSize().set((String) null);
        task.getMaxHeapSize().set((String) null);
        task.getJvmArgs().empty();
        task.getEnableAssertions().set(false);
        task.getDebug().set(false);
        task.getJvmArgumentProviders().empty();
        jvmArgs(task, arguments);
    }

    /**
     * Copies the options of the task to the target, as {@code DefaultJavaForkOptions.copyTo} does. The executable is not copied.
     */
    public static void copyTo(Test task, JavaForkOptions target) {
        target.setWorkingDir(task.getWorkingDirectory().get().getAsFile());
        target.setEnvironment(task.getEnvironment().get());
        target.setJvmArgs(task.getJvmArgs().get());
        target.setSystemProperties(task.getSystemProperties().get());
        target.setDefaultCharacterEncoding(task.getDefaultCharacterEncoding().getOrNull());
        target.setMinHeapSize(task.getMinHeapSize().getOrNull());
        target.setMaxHeapSize(task.getMaxHeapSize().getOrNull());
        target.bootstrapClasspath(task.getBootstrapClasspath().getFiles());
        target.setEnableAssertions(task.getEnableAssertions().get());
        JavaDebugOptions from = task.getDebugOptions();
        JavaDebugOptions to = target.getDebugOptions();
        to.getEnabled().set(from.getEnabled().get());
        to.getHost().set(from.getHost().getOrNull());
        to.getPort().set(from.getPort().get());
        to.getServer().set(from.getServer().get());
        to.getSuspend().set(from.getSuspend().get());
        for (CommandLineArgumentProvider provider : task.getJvmArgumentProviders().get()) {
            target.jvmArgs(provider.asArguments());
        }
    }

    public static List<String> allJvmArgs(Test task, JavaForkOptions scratch) {
        copyTo(task, scratch);
        return new ArrayList<>(scratch.getAllJvmArgs());
    }

    public static List<String> jvmArgsView(Test task) {
        return EagerViews.get(task.getJvmArgs());
    }
}
