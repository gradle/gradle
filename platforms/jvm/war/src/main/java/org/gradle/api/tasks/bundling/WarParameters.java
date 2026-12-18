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

package org.gradle.api.tasks.bundling;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.CopySpec;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ManagedType;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.gradle.jvm.tasks.JarParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link War} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface WarParameters extends JarParameters {

    /**
     * The classpath to include in the archive.
     *
     * @see War#getClasspath()
     * @since 10.0.0
     */
    ConfigurableFileCollection getClasspath();

    /**
     * The {@code web.xml} file to include in the archive.
     *
     * <p>The same object as {@link War#getWebXmlFile()}. {@link War#getWebXml()} reads it too.</p>
     *
     * @since 10.0.0
     */
    RegularFileProperty getWebXmlFile();

    /**
     * The app directory of the task.
     *
     * <p>The same object as {@link War#getWebAppDirectory()}.</p>
     *
     * @since 10.0.0
     */
    DirectoryProperty getWebAppDirectory();

    /**
     * The content of the {@code WEB-INF} directory of the archive.
     *
     * <p>Behaves as {@link War#getWebInf()}: each call adds and returns a new child {@code CopySpec} of the {@code WEB-INF} directory.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    CopySpec getWebInf();

    /**
     * Adds content to the {@code WEB-INF} directory of the archive.
     *
     * @see War#webInf(Action)
     * @since 10.0.0
     */
    default void webInf(Action<? super CopySpec> action) {
        action.execute(getWebInf());
    }
}
