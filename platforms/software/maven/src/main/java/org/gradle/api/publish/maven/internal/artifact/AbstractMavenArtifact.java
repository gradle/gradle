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

package org.gradle.api.publish.maven.internal.artifact;

import com.google.common.base.Strings;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.DefaultProvider;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.internal.tasks.DefaultTaskDependency;
import org.gradle.api.internal.tasks.TaskDependencyFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.publish.internal.PublicationArtifactInternal;
import org.gradle.api.publish.maven.MavenArtifact;
import org.gradle.api.tasks.TaskDependency;
import org.jspecify.annotations.Nullable;

import java.io.File;

public abstract class AbstractMavenArtifact implements MavenArtifact, PublicationArtifactInternal {
    private final TaskDependency allBuildDependencies;
    private final DefaultTaskDependency additionalBuildDependencies;
    private final Property<String> extension = new DefaultProperty<>(PropertyHost.NO_OP, String.class);
    private final Property<String> classifier = new DefaultProperty<>(PropertyHost.NO_OP, String.class);

    @SuppressWarnings("this-escape")
    protected AbstractMavenArtifact(TaskDependencyFactory taskDependencyFactory) {
        this.additionalBuildDependencies = new DefaultTaskDependency();
        this.allBuildDependencies = taskDependencyFactory.visitingDependencies(context -> {
            context.add(getDefaultBuildDependencies());
            additionalBuildDependencies.visitDependencies(context);
        });
        extension.convention(new DefaultProvider<>(this::getDefaultExtension));
        classifier.convention(new DefaultProvider<>(() -> Strings.emptyToNull(getDefaultClassifier())));
    }

    @Override
    public abstract File getFile();

    @Override
    public final Property<String> getExtension() {
        return extension;
    }

    protected abstract @Nullable String getDefaultExtension();

    @Override
    public final void setExtension(String extension) {
        this.extension.set(Strings.nullToEmpty(extension));
    }

    /**
     * An empty value means that the artifact has no classifier. The setter stores {@code null} as an empty value,
     * so that it does not fall back to the default classifier.
     */
    @Override
    public final Property<String> getClassifier() {
        return classifier;
    }

    protected abstract @Nullable String getDefaultClassifier();

    @Override
    public final void setClassifier(@Nullable String classifier) {
        this.classifier.set(Strings.nullToEmpty(classifier));
    }

    @Override
    public final void builtBy(Object... tasks) {
        additionalBuildDependencies.add(tasks);
    }

    @Override
    public final TaskDependency getBuildDependencies() {
        return allBuildDependencies;
    }

    protected abstract TaskDependency getDefaultBuildDependencies();

    @Override
    public final String toString() {
        return getClass().getSimpleName() + " " + extension.getOrNull() + ":" + Strings.emptyToNull(classifier.getOrNull());
    }

}
