/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.initialization;

import org.gradle.api.initialization.ProjectDescriptor;
import org.gradle.internal.project.BuildFileResolution;
import org.gradle.util.Path;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * Internal counterpart of {@link ProjectDescriptor}.
 */
public interface ProjectDescriptorInternal extends ProjectDescriptor {

    Path absolutePath(String path);

    boolean isExplicitName();

    /**
     * Resolves the build file, like {@link #getBuildFile()}, and keeps what Gradle learned while looking for it.
     */
    BuildFileResolution resolveBuildFile();

    @Override
    @Nullable
    ProjectDescriptorInternal getParent();

    Set<ProjectDescriptorInternal> children();

    void setPath(Path path);

    Path path();

}
