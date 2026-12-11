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

import org.gradle.api.Incubating;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the {@link ProcessForkOptions} of a task that starts a process.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface ProcessForkParameters {

    /**
     * The name of the executable to use.
     *
     * @see ProcessForkOptions#getExecutable()
     * @since 10.0.0
     */
    Property<String> getExecutable();

    /**
     * The working directory for the process.
     *
     * <p>The same object as {@link ProcessForkOptions#getWorkingDirectory()} of the task.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getWorkingDirectory();

    /**
     * The environment variables to use for the process.
     *
     * @see ProcessForkOptions#getEnvironment()
     * @since 10.0.0
     */
    MapProperty<String, Object> getEnvironment();
}
