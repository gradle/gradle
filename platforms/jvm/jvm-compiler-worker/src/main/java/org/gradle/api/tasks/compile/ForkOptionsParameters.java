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

package org.gradle.api.tasks.compile;

import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of {@link ForkOptions}.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface ForkOptionsParameters extends ProviderAwareCompilerDaemonForkOptionsParameters {

    /**
     * The compiler executable to be used.
     *
     * @see ForkOptions#getExecutable()
     * @since 10.0.0
     */
    Property<String> getExecutable();

    /**
     * The directory used for temporary files that may be created to pass command line arguments to the compiler process.
     *
     * @see ForkOptions#getTempDir()
     * @since 10.0.0
     */
    Property<String> getTempDir();

    /**
     * The Java home which contains the compiler to use.
     *
     * @see ForkOptions#getJavaHome()
     * @since 10.0.0
     */
    DirectoryProperty getJavaHome();
}
