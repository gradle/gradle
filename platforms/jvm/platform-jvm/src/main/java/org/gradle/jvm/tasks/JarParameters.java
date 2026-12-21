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

package org.gradle.jvm.tasks;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.CopySpec;
import org.gradle.api.java.archives.Manifest;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.bundling.ZipParameters;
import org.gradle.internal.instrumentation.api.annotations.ProvidedByOwner;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * The lazy form of the configurable state of a {@link Jar} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JarParameters extends ZipParameters {

    /**
     * The character set used to encode the manifest content.
     *
     * <p>Unlike {@link Jar#setManifestContentCharset(String)}, setting this property does not check that the character set exists.</p>
     *
     * @see Jar#getManifestContentCharset()
     * @since 10.0.0
     */
    Property<String> getManifestContentCharset();

    /**
     * The content of the {@code META-INF} directory of the archive.
     *
     * <p>Behaves as {@link Jar#getMetaInf()}: each call adds and returns a new child {@code CopySpec} of the {@code META-INF} directory.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    CopySpec getMetaInf();

    /**
     * Adds content to the {@code META-INF} directory of the archive.
     *
     * @see Jar#metaInf(Action)
     * @since 10.0.0
     */
    default void metaInf(Action<? super CopySpec> action) {
        action.execute(getMetaInf());
    }

    /**
     * The manifest of the archive.
     *
     * <p>The same object as {@link Jar#getManifest()}. It follows {@link Jar#setManifest(Manifest)}.</p>
     *
     * @since 10.0.0
     */
    @ProvidedByOwner
    @Nullable
    Manifest getManifest();

    /**
     * Configures the manifest of the archive.
     *
     * @see Jar#manifest(Action)
     * @since 10.0.0
     */
    default void manifest(Action<? super Manifest> action) {
        Manifest manifest = getManifest();
        if (manifest == null) {
            throw new IllegalStateException("The manifest of the task was set to null. Set a manifest on the task first.");
        }
        action.execute(manifest);
    }
}
