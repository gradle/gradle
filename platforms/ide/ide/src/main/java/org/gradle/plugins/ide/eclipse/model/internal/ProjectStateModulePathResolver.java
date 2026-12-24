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

package org.gradle.plugins.ide.eclipse.model.internal;

import org.gradle.api.Project;
import org.gradle.api.internal.project.ProjectInternal;
import org.gradle.api.internal.project.ProjectStateRegistry;
import org.jspecify.annotations.NullMarked;

/**
 * Reads the flag from the depended-upon project, holding the lock of that project.
 *
 * <p>This is what the {@code eclipse} tasks use. Only the identity is read from the given project. The
 * flag is read from the project that {@link ProjectStateRegistry} holds for that identity, so no
 * cross-project access is reported with Isolated Projects enabled. The lock is needed because the other
 * project may be configured, or its configuration cache state stored, in parallel.
 */
@NullMarked
public class ProjectStateModulePathResolver implements ProjectModulePathResolver {

    private final ProjectStateRegistry projectStateRegistry;

    public ProjectStateModulePathResolver(ProjectStateRegistry projectStateRegistry) {
        this.projectStateRegistry = projectStateRegistry;
    }

    /**
     * Returns a resolver that uses the services of the given project, which is the project whose classpath is built.
     */
    public static ProjectModulePathResolver forProject(Project project) {
        return new ProjectStateModulePathResolver(((ProjectInternal) project).getServices().get(ProjectStateRegistry.class));
    }

    @Override
    public boolean isInferModulePath(Project project) {
        return projectStateRegistry.stateFor(((ProjectInternal) project).getProjectIdentity().getBuildTreePath())
            .fromMutableState(EclipseClassPathUtil::isInferModulePath);
    }
}
