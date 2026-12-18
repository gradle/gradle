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

package org.gradle.execution.plan;

import org.gradle.api.internal.TaskInternal;
import org.gradle.api.internal.tasks.CachingTaskDependencyResolveContext;
import org.gradle.api.internal.tasks.TaskDependencyContainer;
import org.gradle.api.internal.tasks.TaskDependencyResolveContext;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Resolves dependencies on behalf of one project, by a thread that holds the lock of that project only,
 * or on behalf of the coordinating thread, which holds the locks of all projects of the build.
 * <p>
 * Dependencies owned by another project, and dependencies that only the coordinating thread may resolve, become a {@link PlaceholderNode}.
 * <p>
 * Must be used by one thread at a time.
 */
@NullMarked
final class ProjectTaskDependencyResolveContext extends CachingTaskDependencyResolveContext<Node> {

    // null for the context of the coordinating thread
    private final @Nullable Path projectIdentityPath;
    private final Path buildPath;
    private final Predicate<Path> isProjectOfBuild;
    private final Function<PlaceholderNode.Key, PlaceholderNode> placeholders;
    private final Set<String> faults;

    ProjectTaskDependencyResolveContext(
        List<? extends DependencyResolver> dependencyResolvers,
        @Nullable Path projectIdentityPath,
        Path buildPath,
        Predicate<Path> isProjectOfBuild,
        Function<PlaceholderNode.Key, PlaceholderNode> placeholders,
        Set<String> faults
    ) {
        super(dependencyResolvers);
        this.projectIdentityPath = projectIdentityPath;
        this.buildPath = buildPath;
        this.isProjectOfBuild = isProjectOfBuild;
        this.placeholders = placeholders;
        this.faults = faults;
    }

    @Override
    public boolean isDeferring() {
        return true;
    }

    @Override
    public void addOwnedByProject(Path projectIdentityPath, Object dependency) {
        if (projectIdentityPath.equals(this.projectIdentityPath)) {
            add(dependency);
        } else if (this.projectIdentityPath == null) {
            // The coordinating thread defers too, so that a dependency is resolved once, by its owner, also when a project needs it
            if (isProjectOfBuild.test(projectIdentityPath)) {
                add(new PlaceholderNode.OwnedByProject(projectIdentityPath, dependency));
            } else {
                add(dependency);
            }
        } else if (faults.contains(ProjectConfinement.FAULT_NO_ARTIFACT_DEFERRAL)) {
            add(dependency);
        } else {
            add(new PlaceholderNode.OwnedByProject(projectIdentityPath, dependency));
        }
    }

    @Override
    public void addFromCoordinator(TaskDependencyContainer dependencies) {
        if (projectIdentityPath == null || faults.contains(ProjectConfinement.FAULT_NO_PATH_DEFERRAL)) {
            dependencies.visitDependencies(this);
        } else {
            add(new PlaceholderNode.FromCoordinator(dependencies, getTask()));
        }
    }

    @Override
    protected void getNodeValues(Object node, Collection<? super Node> values, Collection<? super Object> connectedNodes) {
        if (node instanceof PlaceholderNode.Key) {
            values.add(placeholders.apply((PlaceholderNode.Key) node));
        } else if (projectIdentityPath != null && node instanceof TaskInternal && !isInThisBuild((TaskInternal) node)) {
            // Creating the node of a task of another build uses the work graph of that build
            values.add(placeholders.apply(new PlaceholderNode.FromCoordinator(new SingleTask((TaskInternal) node), null)));
        } else {
            super.getNodeValues(node, values, connectedNodes);
        }
    }

    private boolean isInThisBuild(TaskInternal task) {
        return task.getTaskIdentity().getProjectIdentity().getBuildPath().equals(buildPath);
    }

    private static final class SingleTask implements TaskDependencyContainer {
        private final TaskInternal task;

        SingleTask(TaskInternal task) {
            this.task = task;
        }

        @Override
        public void visitDependencies(TaskDependencyResolveContext context) {
            context.add(task);
        }

        @Override
        @SuppressWarnings("ReferenceEquality")
        public boolean equals(@Nullable Object o) {
            return o instanceof SingleTask && ((SingleTask) o).task == task;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(task);
        }

        @Override
        public String toString() {
            return task.toString();
        }
    }
}
