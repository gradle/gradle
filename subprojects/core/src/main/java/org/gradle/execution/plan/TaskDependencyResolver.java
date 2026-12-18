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

package org.gradle.execution.plan;

import org.gradle.api.Task;
import org.gradle.api.internal.TaskInternal;
import org.gradle.api.internal.tasks.CachingTaskDependencyResolveContext;
import org.gradle.api.internal.tasks.TaskDependencyContainer;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Predicate;

@NullMarked
@ServiceScope(Scope.Build.class)
public class TaskDependencyResolver {

    private final List<DependencyResolver> dependencyResolvers;
    private CachingTaskDependencyResolveContext<Node> context;
    // Only used when the relationships of nodes are computed in parallel. Each project resolver is used by one thread at a time
    private final Map<Path, TaskDependencyResolver> projectResolvers = new HashMap<>();
    private final ConcurrentMap<PlaceholderNode.Key, PlaceholderNode> placeholders = new ConcurrentHashMap<>();
    private @Nullable TaskDependencyResolver coordinatorResolver;

    @Inject
    public TaskDependencyResolver(List<DependencyResolver> dependencyResolvers) {
        this.dependencyResolvers = dependencyResolvers;
        this.context = createTaskDependencyResolverContext(dependencyResolvers);
    }

    private TaskDependencyResolver(List<DependencyResolver> dependencyResolvers, CachingTaskDependencyResolveContext<Node> projectContext) {
        this.dependencyResolvers = dependencyResolvers;
        this.context = projectContext;
    }

    public void clear() {
        context = createTaskDependencyResolverContext(dependencyResolvers);
        projectResolvers.clear();
        coordinatorResolver = null;
        placeholders.clear();
    }

    private static CachingTaskDependencyResolveContext<Node> createTaskDependencyResolverContext(List<DependencyResolver> workResolvers) {
        return new CachingTaskDependencyResolveContext<Node>(workResolvers);
    }

    public Set<Node> resolveDependenciesFor(@Nullable TaskInternal task, TaskDependencyContainer dependencies) {
        return context.getDependencies(task, dependencies);
    }

    /**
     * Same as {@link #resolveDependenciesFor}, but rethrows a failure as it was thrown.
     */
    Set<Node> resolveDependenciesWithoutWrappingFailure(@Nullable Task task, TaskDependencyContainer dependencies) {
        return context.getDependenciesWithoutWrappingFailure(task, dependencies);
    }

    /**
     * Returns the resolver for nodes owned by the given project, which keeps its own cache until {@link #clear()}.
     * Must be called by the coordinating thread.
     */
    TaskDependencyResolver forProject(Path projectIdentityPath, Path buildPath, Predicate<Path> isProjectOfBuild, Set<String> faults) {
        return projectResolvers.computeIfAbsent(projectIdentityPath, path ->
            new TaskDependencyResolver(dependencyResolvers, new ProjectTaskDependencyResolveContext(dependencyResolvers, path, buildPath, isProjectOfBuild, this::placeholderFor, faults))
        );
    }

    /**
     * Returns the resolver that the coordinating thread uses during the parallel phase, which keeps its own cache until {@link #clear()}.
     */
    TaskDependencyResolver forCoordinator(Path buildPath, Predicate<Path> isProjectOfBuild, Set<String> faults) {
        if (coordinatorResolver == null) {
            coordinatorResolver = new TaskDependencyResolver(dependencyResolvers, new ProjectTaskDependencyResolveContext(dependencyResolvers, null, buildPath, isProjectOfBuild, this::placeholderFor, faults));
        }
        return coordinatorResolver;
    }

    void startRecordingPlaceholders() {
        if (context instanceof ProjectTaskDependencyResolveContext) {
            ((ProjectTaskDependencyResolveContext) context).startRecording();
        }
    }

    /**
     * The placeholders that the walks since {@link #startRecordingPlaceholders()} reached, in visit order.
     */
    List<PlaceholderNode> getRecordedPlaceholders() {
        if (context instanceof ProjectTaskDependencyResolveContext) {
            return ((ProjectTaskDependencyResolveContext) context).getRecordedPlaceholders();
        }
        return Collections.emptyList();
    }

    private PlaceholderNode placeholderFor(PlaceholderNode.Key key) {
        return placeholders.computeIfAbsent(key, PlaceholderNode::new);
    }
}
