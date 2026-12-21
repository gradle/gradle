/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.api.publish.ivy.internal.artifact;

import com.google.common.base.Strings;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.DefaultProvider;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskDependency;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.Serializable;

public class NormalizedIvyArtifact implements IvyArtifactInternal, Serializable {
    private final File file;
    private final String extension;
    @Nullable
    private final String classifier;
    private final String name;
    private final String type;
    @Nullable
    private final String conf;
    private final Provider<Boolean> shouldBePublished;

    public NormalizedIvyArtifact(IvyArtifactInternal artifact) {
        this.name = artifact.getName().get();
        this.type = artifact.getType().get();
        this.conf = Strings.emptyToNull(artifact.getConf().getOrNull());
        this.file = artifact.getFile();
        this.extension = artifact.getExtension().get();
        this.classifier = Strings.emptyToNull(artifact.getClassifier().getOrNull());
        this.shouldBePublished = new DefaultProvider<>(artifact::shouldBePublished);
    }

    @Override
    public Property<String> getName() {
        return fixedProperty(name);
    }

    @Override
    public void setName(String name) {
        throw new IllegalStateException();
    }

    @Override
    public Property<String> getType() {
        return fixedProperty(type);
    }

    @Override
    public void setType(String type) {
        throw new IllegalStateException();
    }

    @Override
    public Property<String> getConf() {
        return fixedProperty(conf);
    }

    @Override
    public void setConf(@Nullable String conf) {
        throw new IllegalStateException();
    }

    @Override
    public Property<String> getExtension() {
        return fixedProperty(extension);
    }

    @Override
    public void setExtension(String extension) {
        throw new IllegalStateException();
    }

    @Override
    public Property<String> getClassifier() {
        return fixedProperty(classifier);
    }

    @Override
    public void setClassifier(@Nullable String classifier) {
        throw new IllegalStateException();
    }

    @Override
    public File getFile() {
        return file;
    }

    @Override
    public void builtBy(Object... tasks) {
        throw new IllegalStateException();
    }

    @NonNull
    @Override
    public TaskDependency getBuildDependencies() {
        throw new IllegalStateException();
    }

    @Override
    public boolean shouldBePublished() {
        return shouldBePublished.get();
    }

    @Override
    public NormalizedIvyArtifact asNormalisedArtifact() {
        return this;
    }

    private static Property<String> fixedProperty(@Nullable String value) {
        Property<String> property = new DefaultProperty<>(PropertyHost.NO_OP, String.class);
        property.set(value);
        return property;
    }
}
