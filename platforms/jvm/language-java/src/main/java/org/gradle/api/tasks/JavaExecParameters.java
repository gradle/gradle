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

package org.gradle.api.tasks;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.jvm.ModularitySpec;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.process.BaseExecParameters;
import org.gradle.process.JavaForkParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link JavaExec} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JavaExecParameters extends TaskParameters, JavaForkParameters, BaseExecParameters {

    /**
     * The extra arguments of the JVM. The arguments are applied when the process starts.
     *
     * <p>On {@link JavaExec} an argument such as {@code -Xmx1g} stays in this list, also when it is added with
     * {@link JavaExec#jvmArgs(Object...)}. It does not change {@link #getMaxHeapSize()}.</p>
     *
     * @see JavaExec#getJvmArgs()
     * @since 10.0.0
     */
    @Override
    ListProperty<String> getJvmArgs();

    /**
     * A second name for {@link #getJvmArgs()}, because {@link JavaExec} has both names.
     *
     * @see JavaExec#getJvmArguments()
     * @since 10.0.0
     */
    default ListProperty<String> getJvmArguments() {
        return getJvmArgs();
    }

    /**
     * The classpath of the main class.
     *
     * @see JavaExec#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * The fully qualified name of the main class.
     *
     * <p>The same object as {@link JavaExec#getMainClass()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getMainClass();

    /**
     * The name of the main module.
     *
     * <p>The same object as {@link JavaExec#getMainModule()}.</p>
     *
     * @since 10.0.0
     */
    Property<String> getMainModule();

    // @Nested only makes Gradle create the object: the parameters object is not walked for inputs
    /**
     * The module path handling.
     *
     * <p>The same object as {@link JavaExec#getModularity()}.</p>
     *
     * @since 10.0.0
     */
    @Nested
    ModularitySpec getModularity();

    /**
     * Configures the module path handling.
     *
     * @since 10.0.0
     */
    default void modularity(Action<? super ModularitySpec> action) {
        action.execute(getModularity());
    }

    /**
     * The Java launcher that starts the process.
     *
     * <p>The same object as {@link JavaExec#getJavaLauncher()}.</p>
     *
     * @since 10.0.0
     */
    Property<JavaLauncher> getJavaLauncher();
}
