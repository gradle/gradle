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

import com.google.common.collect.ImmutableSet;
import org.gradle.api.Task;
import org.gradle.api.internal.tasks.NodeExecutionContext;
import org.gradle.api.internal.tasks.TaskDependencyContainer;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Stands in for the nodes that a dependency resolves to, while the dependency waits to be resolved by its owner.
 * <p>
 * Only exists while the relationships of nodes are computed in parallel. It never becomes part of a work graph.
 * There is one placeholder per {@link Key}, so that each deferred dependency is resolved once.
 */
@NullMarked
final class PlaceholderNode extends Node {

    private final Key key;
    // Written and read by the coordinating thread only
    private @Nullable ImmutableSet<Node> resolvedNodes;

    PlaceholderNode(Key key) {
        this.key = key;
    }

    Key getKey() {
        return key;
    }

    boolean isResolved() {
        return resolvedNodes != null;
    }

    void resolvedTo(ImmutableSet<Node> nodes) {
        this.resolvedNodes = nodes;
    }

    /**
     * The nodes that the dependency resolved to, or {@code null} when it was not resolved.
     */
    @Nullable ImmutableSet<Node> getResolvedNodes() {
        return resolvedNodes;
    }

    @Override
    public @Nullable Throwable getNodeFailure() {
        return null;
    }

    @Override
    public void execute(NodeExecutionContext context) {
        throw new UnsupportedOperationException(this + " cannot be executed.");
    }

    @Override
    public void resolveDependencies(TaskDependencyResolver dependencyResolver) {
        throw new UnsupportedOperationException(this + " cannot be part of a work graph.");
    }

    @Override
    public String getDisplayName() {
        return "placeholder for " + key;
    }

    /**
     * Identifies a deferred dependency. Equal keys are resolved once.
     */
    abstract static class Key {
        /**
         * The project that owns the dependency, or {@code null} when only the coordinating thread may resolve it.
         */
        abstract @Nullable Path getOwner();

        /**
         * The task to resolve the dependency for.
         */
        abstract @Nullable Task getTask();

        abstract TaskDependencyContainer getDependencies();
    }

    /**
     * A dependency owned by a project, resolved by that project without a task.
     */
    static final class OwnedByProject extends Key {
        private final Path owner;
        private final Object dependency;

        OwnedByProject(Path owner, Object dependency) {
            this.owner = owner;
            this.dependency = dependency;
        }

        @Override
        Path getOwner() {
            return owner;
        }

        @Override
        @Nullable Task getTask() {
            return null;
        }

        @Override
        TaskDependencyContainer getDependencies() {
            return context -> context.add(dependency);
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (!(o instanceof OwnedByProject)) {
                return false;
            }
            OwnedByProject other = (OwnedByProject) o;
            return owner.equals(other.owner) && dependency.equals(other.dependency);
        }

        @Override
        public int hashCode() {
            return owner.hashCode() * 31 + dependency.hashCode();
        }

        @Override
        public String toString() {
            return "dependencies owned by " + owner;
        }
    }

    /**
     * Dependencies that only the coordinating thread may resolve, resolved for the task that asked for them.
     */
    static final class FromCoordinator extends Key {
        private final TaskDependencyContainer dependencies;
        private final @Nullable Task task;

        FromCoordinator(TaskDependencyContainer dependencies, @Nullable Task task) {
            this.dependencies = dependencies;
            this.task = task;
        }

        @Override
        @Nullable Path getOwner() {
            return null;
        }

        @Override
        @Nullable Task getTask() {
            return task;
        }

        @Override
        TaskDependencyContainer getDependencies() {
            return context -> context.add(dependencies);
        }

        @Override
        @SuppressWarnings("ReferenceEquality")
        public boolean equals(@Nullable Object o) {
            if (!(o instanceof FromCoordinator)) {
                return false;
            }
            FromCoordinator other = (FromCoordinator) o;
            return dependencies.equals(other.dependencies) && task == other.task;
        }

        @Override
        public int hashCode() {
            return dependencies.hashCode() * 31 + Objects.hashCode(task);
        }

        @Override
        public String toString() {
            return "dependencies resolved by the coordinating thread" + (task == null ? "" : " for " + task);
        }
    }
}
