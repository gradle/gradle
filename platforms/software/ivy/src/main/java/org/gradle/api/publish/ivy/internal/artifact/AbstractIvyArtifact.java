/*
 * Copyright 2018 the original author or authors.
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
import org.gradle.api.internal.tasks.DefaultTaskDependency;
import org.gradle.api.internal.tasks.TaskDependencyFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.TaskDependency;
import org.jspecify.annotations.Nullable;

public abstract class AbstractIvyArtifact implements IvyArtifactInternal {
    private final TaskDependency allBuildDependencies;
    private final DefaultTaskDependency additionalBuildDependencies;

    private final Property<String> name = new DefaultProperty<>(PropertyHost.NO_OP, String.class);
    private final Property<String> type = new DefaultProperty<>(PropertyHost.NO_OP, String.class);
    private final Property<String> extension = new DefaultProperty<>(PropertyHost.NO_OP, String.class);
    private final Property<String> classifier = new DefaultProperty<>(PropertyHost.NO_OP, String.class);
    private final Property<String> conf = new DefaultProperty<>(PropertyHost.NO_OP, String.class);

    @SuppressWarnings("this-escape")
    protected AbstractIvyArtifact(TaskDependencyFactory taskDependencyFactory) {
        this.additionalBuildDependencies = new DefaultTaskDependency();
        this.allBuildDependencies = taskDependencyFactory.visitingDependencies(context -> {
            context.add(getDefaultBuildDependencies());
            additionalBuildDependencies.visitDependencies(context);
        });
        name.convention(new DefaultProvider<>(this::getDefaultName));
        type.convention(new DefaultProvider<>(this::getDefaultType));
        extension.convention(new DefaultProvider<>(this::getDefaultExtension));
        classifier.convention(new DefaultProvider<>(() -> Strings.emptyToNull(getDefaultClassifier())));
        conf.convention(new DefaultProvider<>(() -> Strings.emptyToNull(getDefaultConf())));
    }

    @Override
    public Property<String> getName() {
        return name;
    }

    protected abstract String getDefaultName();

    @Override
    public void setName(String name) {
        this.name.set(Strings.nullToEmpty(name));
    }

    @Override
    public Property<String> getType() {
        return type;
    }

    protected abstract String getDefaultType();

    @Override
    public void setType(String type) {
        this.type.set(Strings.nullToEmpty(type));
    }

    @Override
    public Property<String> getExtension() {
        return extension;
    }

    protected abstract String getDefaultExtension();

    @Override
    public void setExtension(String extension) {
        this.extension.set(Strings.nullToEmpty(extension));
    }

    /**
     * An empty value means that the artifact has no classifier. The setter stores {@code null} as an empty value,
     * so that it does not fall back to the default classifier.
     */
    @Override
    public Property<String> getClassifier() {
        return classifier;
    }

    @Nullable
    protected abstract String getDefaultClassifier();

    @Override
    public void setClassifier(@Nullable String classifier) {
        this.classifier.set(Strings.nullToEmpty(classifier));
    }

    /**
     * An empty value means that the artifact has no conf. The setter stores {@code null} as an empty value,
     * so that it does not fall back to the default conf.
     */
    @Override
    public Property<String> getConf() {
        return conf;
    }

    @Nullable
    protected abstract String getDefaultConf();

    @Override
    public void setConf(@Nullable String conf) {
        this.conf.set(Strings.nullToEmpty(conf));
    }

    @Override
    public void builtBy(Object... tasks) {
        additionalBuildDependencies.add(tasks);
    }

    @Override
    public TaskDependency getBuildDependencies() {
        return allBuildDependencies;
    }

    protected abstract TaskDependency getDefaultBuildDependencies();

    @Override
    public String toString() {
        return String.format("%s %s:%s:%s:%s", getClass().getSimpleName(), name.getOrNull(), type.getOrNull(), extension.getOrNull(), Strings.emptyToNull(classifier.getOrNull()));
    }
}
