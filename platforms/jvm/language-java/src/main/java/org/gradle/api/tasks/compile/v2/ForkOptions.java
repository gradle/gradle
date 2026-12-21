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

package org.gradle.api.tasks.compile.v2;

import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.internal.tasks.compile.CommandLineArguments;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.process.CommandLineArgumentProvider;

import java.util.List;

/**
 * Fork options for Java compilation. Only take effect if {@link CompileOptions#getFork()} is {@code true}.
 *
 * @since 10.0.0
 */
@Incubating
public abstract class ForkOptions {

    /**
     * The initial heap size for the compiler process. Without a value, the default of the JVM is used.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getMemoryInitialSize();

    /**
     * The maximum heap size for the compiler process. Without a value, the default of the JVM is used.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getMemoryMaximumSize();

    /**
     * Additional JVM arguments for the compiler process.
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract ListProperty<String> getJvmArgs();

    /**
     * Additional JVM argument providers for the compiler process.
     *
     * @since 10.0.0
     */
    @Nested
    @Optional
    public abstract ListProperty<CommandLineArgumentProvider> getJvmArgumentProviders();

    /**
     * The elements of {@link #getJvmArgs()} and {@link #getJvmArgumentProviders()}.
     *
     * @since 10.0.0
     */
    @Internal
    public Provider<List<String>> getAllJvmArgs() {
        return CommandLineArguments.concat(getJvmArgs(), getJvmArgumentProviders());
    }

    /**
     * The compiler executable to use. Setting the executable disables task output caching.
     *
     * @since 10.0.0
     */
    @Input
    @Optional
    public abstract Property<String> getExecutable();

    /**
     * The Java home that contains the compiler to use.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract DirectoryProperty getJavaHome();

    /**
     * The directory for temporary files that pass command line arguments to the compiler process.
     * Without a value, the directory is chosen automatically.
     *
     * @since 10.0.0
     */
    @Internal
    public abstract Property<String> getTempDir();
}
