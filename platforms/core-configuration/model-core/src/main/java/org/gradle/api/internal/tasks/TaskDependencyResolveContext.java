/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.api.internal.tasks;

import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.internal.artifacts.transform.TransformNodeDependency;
import org.gradle.util.Path;
import org.jspecify.annotations.Nullable;

public interface TaskDependencyResolveContext extends Action<Task> {
    @Override
    default void execute(Task task) {
        add(task);
    }

    /**
     * Adds an object that can contribute tasks to the result. Supported types:
     *
     * <ul>
     *
     * <li>{@link org.gradle.api.Task}</li>
     *
     * <li>{@link org.gradle.api.tasks.TaskDependency}</li>
     *
     * <li>{@link org.gradle.api.internal.tasks.TaskDependencyContainer}</li>
     *
     * <li>{@link org.gradle.api.Buildable}</li>
     *
     * <li>{@link TransformNodeDependency}</li>
     *
     * <li>{@link WorkNodeAction}</li>
     *
     * </ul>
     */
    void add(Object dependency);

    /**
     * Visits a failure to visit the dependencies of an object.
     */
    void visitFailure(Throwable failure);

    /**
     * Returns the task whose dependencies are being visited.
     */
    @Nullable
    Task getTask();

    /**
     * Adds a dependency that belongs to the given project, such as the build dependencies of an artifact that the project produces.
     * <p>
     * A context that resolves the dependencies of a single project can leave such a dependency to a thread that holds the lock of its owner.
     * Other contexts add it in the usual way. When the current thread runs a job of the parallel task graph phase and does not hold
     * the lock of the owner, they visit the dependency while holding that lock instead.
     *
     * @param projectIdentityPath the build tree path of the project that owns the dependency
     */
    default void addOwnedByProject(Path projectIdentityPath, Object dependency) {
        TaskDependencyLeafCollector.addWithLockOfOwner(this, projectIdentityPath, dependency);
    }

    /**
     * Adds dependencies that only the thread that coordinates the task graph may visit, for example because they look up the tasks of another project.
     * <p>
     * A context that resolves the dependencies of a single project can leave them to the coordinating thread. Other contexts visit them right away.
     */
    default void addFromCoordinator(TaskDependencyContainer dependencies) {
        dependencies.visitDependencies(this);
    }

    /**
     * Whether this context leaves dependencies of other projects or of the coordinating thread to others.
     * A context that delegates to such a context must forward {@link #addOwnedByProject} and {@link #addFromCoordinator}.
     */
    default boolean isDeferring() {
        return false;
    }
}
