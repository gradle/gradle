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

package org.gradle.process;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the {@link JavaForkOptions} of a task that starts a Java process.
 *
 * <p>{@link JavaForkOptions#getDebug()} is {@code debugOptions.enabled}.</p>
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JavaForkParameters extends ProcessForkParameters {

    /**
     * The system properties of the process, without those that have a property of their own, such as the default character encoding.
     *
     * @see JavaForkOptions#getSystemProperties()
     * @since 10.0.0
     */
    MapProperty<String, Object> getSystemProperties();

    /**
     * The default character encoding of the process.
     *
     * @see JavaForkOptions#getDefaultCharacterEncoding()
     * @since 10.0.0
     */
    Property<String> getDefaultCharacterEncoding();

    /**
     * The minimum heap size of the process.
     *
     * @see JavaForkOptions#getMinHeapSize()
     * @since 10.0.0
     */
    Property<String> getMinHeapSize();

    /**
     * The maximum heap size of the process.
     *
     * @see JavaForkOptions#getMaxHeapSize()
     * @since 10.0.0
     */
    Property<String> getMaxHeapSize();

    /**
     * The extra arguments of the JVM, without the arguments that have a property of their own.
     *
     * <p>An argument such as {@code -Xmx1g} that is added here is applied when the process starts. Unlike
     * {@link JavaForkOptions#jvmArgs(Object...)}, it does not change {@link #getMaxHeapSize()}.</p>
     *
     * @see JavaForkOptions#getJvmArgs()
     * @since 10.0.0
     */
    ListProperty<String> getJvmArgs();

    /**
     * The providers of extra arguments of the JVM.
     *
     * @see JavaForkOptions#getJvmArgumentProviders()
     * @since 10.0.0
     */
    ListProperty<CommandLineArgumentProvider> getJvmArgumentProviders();

    /**
     * The bootstrap classpath of the process.
     *
     * @see JavaForkOptions#getBootstrapClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getBootstrapClasspath();

    /**
     * Whether assertions are enabled in the process.
     *
     * @see JavaForkOptions#getEnableAssertions()
     * @since 10.0.0
     */
    Property<Boolean> getEnableAssertions();

    /**
     * The debug options of the process.
     *
     * <p>The same object as {@link JavaForkOptions#getDebugOptions()} of the task.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    JavaDebugOptions getDebugOptions();

    /**
     * Configures the debug options of the process.
     *
     * @see JavaForkOptions#debugOptions(Action)
     * @since 10.0.0
     */
    default void debugOptions(Action<? super JavaDebugOptions> action) {
        action.execute(getDebugOptions());
    }
}
