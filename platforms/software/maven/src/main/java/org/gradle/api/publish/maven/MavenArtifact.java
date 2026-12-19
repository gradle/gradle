/*
 * Copyright 2013 the original author or authors.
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
package org.gradle.api.publish.maven;

import org.gradle.api.provider.Property;
import org.gradle.api.publish.PublicationArtifact;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.jspecify.annotations.Nullable;

/**
 * An artifact published as part of a {@link MavenPublication}.
 * @since 1.5
 */
public interface MavenArtifact extends PublicationArtifact {
    /**
     * The extension used to publish the artifact file, never <code>null</code>.
     * For an artifact without an extension, this value will be an empty String.
     * @since 1.5
     */
    @ReplacesEagerProperty
    Property<String> getExtension();

    /**
     * Sets the extension used to publish the artifact file.
     * @param extension The extension.
     * @since 1.5
     */
    void setExtension(String extension);

    /**
     * The classifier used to publish the artifact file.
     * A <code>null</code> value (the default) indicates that this artifact will be published without a classifier.
     * @since 1.5
     */
    @ReplacesEagerProperty(adapter = MavenArtifactAdapters.ClassifierAdapter.class)
    Property<String> getClassifier();

    /**
     * Sets the classifier used to publish the artifact file.
     * @param classifier The classifier.
     * @since 1.5
     */
    void setClassifier(@Nullable String classifier);
}
