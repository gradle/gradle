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

import org.gradle.api.Task;
import org.gradle.api.internal.TaskInternal;
import org.gradle.api.internal.tasks.CachingTaskDependencyResolveContext;
import org.gradle.api.internal.tasks.TaskDependencyContainer;
import org.gradle.api.internal.tasks.TaskDependencyResolveContext;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Resolves dependencies on behalf of one project, by a thread that holds the lock of that project only,
 * or on behalf of the coordinating thread, which holds the locks of all projects of the build.
 * <p>
 * Dependencies owned by another project, and dependencies that only the coordinating thread may resolve, become a {@link PlaceholderNode}.
 * A failed visit is remembered: a later walk that reaches the same object fails with the same exception, without visiting it again.
 * <p>
 * Records the placeholders of the walks since {@link #startRecording()}, in visit order, so that a failure can be ordered after
 * the failures of the placeholders that the walks reached before it.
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
    private final Map<Object, StickyFailure> failures = new HashMap<>();
    private final List<Object> visitedByCurrentWalk = new ArrayList<>();
    private final Set<PlaceholderNode> placeholdersOfCurrentWalk = new LinkedHashSet<>();
    private final Set<PlaceholderNode> recordedPlaceholders = new LinkedHashSet<>();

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
            PlaceholderNode.FromCoordinator key = new PlaceholderNode.FromCoordinator(dependencies, getTask());
            // A sequential walk visits these right away, not when the walk reaches them
            placeholdersOfCurrentWalk.add(placeholders.apply(key));
            add(key);
        }
    }

    void startRecording() {
        recordedPlaceholders.clear();
    }

    /**
     * The placeholders of the walks since {@link #startRecording()}, in the order in which the walks reached them.
     * A completed walk contributes all placeholders of its result, a failed walk those it reached before it failed.
     */
    List<PlaceholderNode> getRecordedPlaceholders() {
        return new ArrayList<>(recordedPlaceholders);
    }

    @Override
    public Set<Node> getDependenciesWithoutWrappingFailure(@Nullable Task task, TaskDependencyContainer dependencies) {
        visitedByCurrentWalk.clear();
        placeholdersOfCurrentWalk.clear();
        try {
            Set<Node> result = super.getDependenciesWithoutWrappingFailure(task, dependencies);
            recordedPlaceholders.addAll(placeholdersOfCurrentWalk);
            // Placeholders of objects that an earlier walk visited come from the cache
            for (Node node : result) {
                if (node instanceof PlaceholderNode) {
                    recordedPlaceholders.add((PlaceholderNode) node);
                }
            }
            return result;
        } catch (Throwable failure) {
            recordedPlaceholders.addAll(placeholdersOfCurrentWalk);
            if (!faults.contains(ProjectConfinement.FAULT_NO_STICKY_FAILURE)) {
                // The walk caches what it finished. What it did not finish failed, or is waiting for something that failed
                StickyFailure stickyFailure = new StickyFailure(failure, new ArrayList<>(placeholdersOfCurrentWalk));
                for (Object visited : visitedByCurrentWalk) {
                    failures.putIfAbsent(visited, stickyFailure);
                }
            }
            throw failure;
        } finally {
            visitedByCurrentWalk.clear();
            placeholdersOfCurrentWalk.clear();
        }
    }

    @Override
    protected void getNodeValues(Object node, Collection<? super Node> values, Collection<? super Object> connectedNodes) {
        StickyFailure stickyFailure = failures.get(node);
        if (stickyFailure != null) {
            // A sequential walk would visit the object again, and reach the same placeholders before the failure
            placeholdersOfCurrentWalk.addAll(stickyFailure.placeholders);
            throw Failures.rethrow(stickyFailure.failure);
        }
        visitedByCurrentWalk.add(node);
        if (node instanceof PlaceholderNode.Key) {
            addPlaceholder(values, (PlaceholderNode.Key) node);
        } else if (projectIdentityPath != null && node instanceof TaskInternal && !isInThisBuild((TaskInternal) node)) {
            // Creating the node of a task of another build uses the work graph of that build
            addPlaceholder(values, new PlaceholderNode.FromCoordinator(new SingleTask((TaskInternal) node), null));
        } else {
            super.getNodeValues(node, values, connectedNodes);
        }
    }

    private void addPlaceholder(Collection<? super Node> values, PlaceholderNode.Key key) {
        PlaceholderNode placeholder = placeholders.apply(key);
        placeholdersOfCurrentWalk.add(placeholder);
        values.add(placeholder);
    }

    private static final class StickyFailure {
        final Throwable failure;
        final List<PlaceholderNode> placeholders;

        StickyFailure(Throwable failure, List<PlaceholderNode> placeholders) {
            this.failure = failure;
            this.placeholders = placeholders;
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
