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
import org.gradle.api.internal.project.ProjectInternal;
import org.gradle.api.internal.project.ProjectState;
import org.gradle.api.internal.tasks.CachingTaskDependencyResolveContext;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.operations.BuildOperationContext;
import org.gradle.internal.operations.BuildOperationDescriptor;
import org.gradle.internal.operations.BuildOperationExecutor;
import org.gradle.internal.operations.MultipleBuildOperationFailures;
import org.gradle.internal.operations.RunnableBuildOperation;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.internal.work.WorkerLeaseService;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static com.google.common.collect.Sets.newIdentityHashSet;

/**
 * Computes the relationships of the nodes that the depth-first walk of {@link DefaultExecutionPlan} resolves, in parallel per project.
 * <p>
 * Works in rounds. In each round, one job per project computes the relationships of the nodes and resolves the deferred dependencies
 * owned by that project, while holding the lock of that project only. A job continues with the successors that its project owns.
 * A dependency owned by another project, or by the coordinating thread, becomes a {@link PlaceholderNode}, resolved in a later round
 * by its owner. Between rounds, the coordinating thread resolves what it owns, while holding the lock of every project.
 * <p>
 * Nothing is resolved twice. The result is a table that the depth-first walk applies instead of {@link Node#resolveDependencies}.
 * <p>
 * A job stops at its first failure, and no round starts after a round or coordinator step that failed. The phase then throws the
 * first failure of the coordinator demands in demand order, or else of the jobs of the round in project path order.
 */
@NullMarked
public class ParallelRelationshipResolver {

    private static final Logger LOGGER = Logging.getLogger(ParallelRelationshipResolver.class);

    /**
     * A unit of work of a round.
     */
    public interface Job {
        String getDisplayName();

        void run();
    }

    /**
     * Runs the jobs of a round and waits for all of them.
     * The caller holds the lock of every project of the build, and the executor releases these while it waits.
     */
    public interface JobExecutor {
        void runAll(List<? extends Job> jobs);

        /**
         * Runs the action without the project locks of the current thread. Used for fault injection only.
         */
        default void withoutProjectLocks(Runnable action) {
            action.run();
        }
    }

    private final TaskDependencyResolver resolver;
    private final Path buildPath;
    private final Function<Path, @Nullable ProjectState> projectLookup;
    private final Supplier<Collection<? extends ProjectState>> projectsOfBuild;
    private final JobExecutor executor;
    private final boolean strict;
    private final Set<String> faults;

    /**
     * @param projectLookup finds a project of any build of the build tree by its identity path
     * @param projectsOfBuild the projects of the build that the plan belongs to
     * @param strict whether an access to the state of a project without its lock fails, see {@link ProjectConfinement.Phase#isStrict()}
     * @param faults the protections to switch off, see {@link ProjectConfinement.Phase#hasFault}
     */
    public ParallelRelationshipResolver(
        TaskDependencyResolver resolver,
        Path buildPath,
        Function<Path, @Nullable ProjectState> projectLookup,
        Supplier<Collection<? extends ProjectState>> projectsOfBuild,
        JobExecutor executor,
        boolean strict,
        Set<String> faults
    ) {
        this.resolver = resolver;
        this.buildPath = buildPath;
        this.projectLookup = projectLookup;
        this.projectsOfBuild = projectsOfBuild;
        this.executor = executor;
        this.strict = strict;
        this.faults = faults;
    }

    public ParallelRelationshipResolver(
        TaskDependencyResolver resolver,
        Path buildPath,
        Function<Path, @Nullable ProjectState> projectLookup,
        Supplier<Collection<? extends ProjectState>> projectsOfBuild,
        JobExecutor executor,
        boolean strict
    ) {
        this(resolver, buildPath, projectLookup, projectsOfBuild, executor, strict, Collections.emptySet());
    }

    /**
     * Runs each job as a build operation, using the worker threads of the build.
     */
    public static JobExecutor buildOperationJobExecutor(WorkerLeaseService workerLeaseService, BuildOperationExecutor buildOperationExecutor) {
        return new JobExecutor() {
            @Override
            public void runAll(List<? extends Job> jobs) {
                try {
                    workerLeaseService.runAsIsolatedTask(() -> buildOperationExecutor.runAllWithAccessToProjectState(queue -> {
                        for (Job job : jobs) {
                            queue.add(new RunnableBuildOperation() {
                                @Override
                                public void run(BuildOperationContext context) {
                                    job.run();
                                }

                                @Override
                                public BuildOperationDescriptor.Builder description() {
                                    return BuildOperationDescriptor.displayName(job.getDisplayName());
                                }
                            });
                        }
                    }));
                } catch (MultipleBuildOperationFailures e) {
                    if (e.getCauses().size() == 1) {
                        throw UncheckedException.throwAsUncheckedException(e.getCauses().get(0));
                    }
                    throw e;
                }
            }

            @Override
            public void withoutProjectLocks(Runnable action) {
                workerLeaseService.runAsIsolatedTask(action);
            }
        };
    }

    /**
     * Whether the current thread can start the phase: it must hold the lock of every project of the build, as the depth-first walk does.
     */
    public boolean canRun() {
        for (ProjectState project : projectsOfBuild.get()) {
            if (!project.hasMutableState()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes the relationships of the given entry nodes and of every node that the depth-first walk reaches from them.
     *
     * @param filter the filter of the plan. A node that does not satisfy it is not resolved.
     */
    public ComputedRelationships computeRelationships(Collection<? extends Node> entryNodes, Predicate<? super Node> filter) {
        return new Phase(filter).run(entryNodes);
    }

    /**
     * The relationships of nodes, computed ahead of the depth-first walk.
     */
    public static final class ComputedRelationships {
        private final Map<Node, NodeRelationships> relationships;
        private final int rounds;
        private final int jobs;

        private ComputedRelationships(Map<Node, NodeRelationships> relationships, int rounds, int jobs) {
            this.relationships = relationships;
            this.rounds = rounds;
            this.jobs = jobs;
        }

        int getRounds() {
            return rounds;
        }

        int getJobs() {
            return jobs;
        }

        void applyTo(Node node) {
            NodeRelationships relationships = this.relationships.get(node);
            if (relationships == null) {
                throw new IllegalStateException("The relationships of " + node + " were not computed ahead of the depth-first walk.");
            }
            // Nodes created during the phase are numbered here, in the order of the depth-first walk, as the sequential walk creates them
            for (ImmutableSet<Node> successors : relationships.inResolveOrder()) {
                for (Node successor : successors) {
                    if (successor instanceof CreationOrderedNode) {
                        ((CreationOrderedNode) successor).assignCreationOrder();
                    }
                }
            }
            node.applyRelationships(relationships);
        }

        /**
         * The nodes whose relationships were computed, in the order in which they were computed.
         */
        Set<Node> getNodes() {
            return relationships.keySet();
        }

        /**
         * The relationships of the node, or {@code null} when they were not computed.
         */
        @Nullable
        NodeRelationships getRelationships(Node node) {
            return relationships.get(node);
        }
    }

    private static final class PlaceholderDemand {
        final PlaceholderNode placeholder;
        final boolean traverse;
        final @Nullable Task requester;

        PlaceholderDemand(PlaceholderNode placeholder, boolean traverse, @Nullable Task requester) {
            this.placeholder = placeholder;
            this.traverse = traverse;
            this.requester = requester;
        }
    }

    private final class Phase implements ProjectConfinement.Phase {
        private final Thread coordinatingThread = Thread.currentThread();
        private final Predicate<? super Node> filter;
        private final Set<String> reported = ConcurrentHashMap.newKeySet();
        private final long startStamp = ProjectConfinement.startStamp();
        private final Predicate<Path> isProjectOfBuild = this::isProjectOfBuild;
        private final TaskDependencyResolver coordinatorResolver;
        private int rounds;
        private int jobCount;

        // Used by the coordinating thread only
        private final LinkedHashMap<Node, NodeRelationships> computed = new LinkedHashMap<>();
        private final Set<Node> decidedByCoordinator = newIdentityHashSet();
        private final ArrayDeque<Object> coordinatorDemands = new ArrayDeque<>();
        private final TreeMap<Path, List<Object>> projectDemands = new TreeMap<>();
        // true when the nodes of the placeholder are traversed, false when they are only used for ordering
        private final Map<PlaceholderNode, Boolean> placeholderTraversal = new HashMap<>();
        // The task of the first node, in the order of demands, that uses the placeholder. Its owner resolves the placeholder for this task
        private final Map<PlaceholderNode, Optional<Task>> placeholderRequester = new HashMap<>();
        // The nodes of a project whose scheduling test ran. Used by the job of the project during a round, and by the coordinating thread between rounds
        private final Map<Path, Set<Node>> decidedByProject = new HashMap<>();

        Phase(Predicate<? super Node> filter) {
            this.filter = filter;
            this.coordinatorResolver = resolver.forCoordinator(buildPath, isProjectOfBuild, faults);
        }

        ComputedRelationships run(Collection<? extends Node> entryNodes) {
            ComputedRelationships[] result = new ComputedRelationships[1];
            ProjectConfinement.runAsCoordinator(this, () -> {
                for (Node entryNode : entryNodes) {
                    demandNode(entryNode);
                }
                while (true) {
                    if (hasFault(ProjectConfinement.FAULT_NO_ALL_LOCKS)) {
                        executor.withoutProjectLocks(this::resolveCoordinatorDemands);
                    } else {
                        resolveCoordinatorDemands();
                    }
                    if (projectDemands.isEmpty()) {
                        break;
                    }
                    runRound();
                }
                result[0] = substitutePlaceholders();
            });
            return Objects.requireNonNull(result[0]);
        }

        // region Demands

        private void demandSuccessor(Node successor, boolean traverse, @Nullable Task requester) {
            if (successor instanceof PlaceholderNode) {
                demandPlaceholder((PlaceholderNode) successor, traverse, requester);
            } else if (traverse) {
                demandNode(successor);
            }
        }

        private void demandNode(Node node) {
            ProjectState owner = ownerOf(node);
            if (owner == null) {
                if (decidedByCoordinator.add(node)) {
                    node.prepareForScheduling();
                    if (shouldResolve(node)) {
                        coordinatorDemands.add(node);
                    }
                }
            } else {
                if (decidedBy(owner.getIdentityPath()).add(node) && shouldResolve(node)) {
                    projectDemands.computeIfAbsent(owner.getIdentityPath(), path -> new ArrayList<>()).add(node);
                }
            }
        }

        private void demandPlaceholder(PlaceholderNode placeholder, boolean traverse, @Nullable Task requester) {
            Boolean current = placeholderTraversal.get(placeholder);
            if (current == null) {
                placeholderTraversal.put(placeholder, traverse);
                placeholderRequester.put(placeholder, Optional.ofNullable(requester));
                if (placeholder.isResolved()) {
                    demandResultOf(placeholder, traverse);
                } else {
                    ProjectState owner = ownerOf(placeholder.getKey());
                    if (owner == null) {
                        coordinatorDemands.add(placeholder);
                    } else {
                        projectDemands.computeIfAbsent(owner.getIdentityPath(), path -> new ArrayList<>()).add(placeholder);
                    }
                }
            } else if (traverse && !current) {
                placeholderTraversal.put(placeholder, true);
                if (placeholder.isResolved()) {
                    demandResultOf(placeholder, true);
                }
                // Otherwise, the result is traversed when it arrives
            }
        }

        private void demandResultOf(PlaceholderNode placeholder, boolean traverse) {
            Task requester = requesterOf(placeholder);
            for (Node node : Objects.requireNonNull(placeholder.getResolvedNodes())) {
                demandSuccessor(node, traverse, requester);
            }
        }

        @Nullable
        private Task requesterOf(PlaceholderNode placeholder) {
            Optional<Task> requester = placeholderRequester.get(placeholder);
            return requester == null ? null : requester.orElse(null);
        }

        private void demandSuccessorsOf(Node node, NodeRelationships relationships) {
            Task requester = node.getRelationshipsTask();
            // The successors that the depth-first walk follows
            for (Node successor : relationships.getDependencies()) {
                demandSuccessor(successor, true, requester);
            }
            for (Node successor : relationships.getFinalizedBy()) {
                demandSuccessor(successor, true, requester);
            }
            // Only used for ordering, but their placeholders must be resolved
            for (Node successor : relationships.getLifecycleDependencies()) {
                demandSuccessor(successor, false, requester);
            }
            for (Node successor : relationships.getMustRunAfter()) {
                demandSuccessor(successor, false, requester);
            }
            for (Node successor : relationships.getShouldRunAfter()) {
                demandSuccessor(successor, false, requester);
            }
        }

        /**
         * The scheduling test of the depth-first walk. Its result does not change during the phase, as only the walk changes the state of nodes.
         */
        boolean shouldResolve(Node node) {
            return !node.getDependenciesProcessed() && !node.isCannotRunInAnyPlan() && filter.test(node);
        }

        private Set<Node> decidedBy(Path projectIdentityPath) {
            return decidedByProject.computeIfAbsent(projectIdentityPath, path -> newIdentityHashSet());
        }

        // endregion

        private void resolveCoordinatorDemands() {
            while (!coordinatorDemands.isEmpty()) {
                Object demand = coordinatorDemands.removeFirst();
                if (demand instanceof PlaceholderNode) {
                    PlaceholderNode placeholder = (PlaceholderNode) demand;
                    placeholder.resolvedTo(resolvePlaceholder(coordinatorResolver, placeholder.getKey().getTask(), requesterOf(placeholder), placeholder.getKey()));
                    demandResultOf(placeholder, placeholderTraversal.get(placeholder));
                } else {
                    Node node = (Node) demand;
                    NodeRelationships relationships = node.computeRelationships(coordinatorResolver);
                    computed.put(node, relationships);
                    demandSuccessorsOf(node, relationships);
                }
            }
        }

        private void runRound() {
            List<ProjectJob> jobs = new ArrayList<>(projectDemands.size());
            for (Map.Entry<Path, List<Object>> entry : projectDemands.entrySet()) {
                ProjectState project = projectLookup.apply(entry.getKey());
                if (project == null) {
                    throw new IllegalStateException("Project " + entry.getKey() + " not found.");
                }
                List<Object> demands = new ArrayList<>(entry.getValue().size());
                for (Object demand : entry.getValue()) {
                    if (demand instanceof PlaceholderNode) {
                        PlaceholderNode placeholder = (PlaceholderNode) demand;
                        demands.add(new PlaceholderDemand(placeholder, placeholderTraversal.get(placeholder), requesterOf(placeholder)));
                    } else {
                        demands.add(demand);
                    }
                }
                jobs.add(new ProjectJob(this, project, resolver.forProject(project.getIdentityPath(), buildPath, isProjectOfBuild, faults), demands, decidedBy(project.getIdentityPath())));
            }
            projectDemands.clear();
            rounds++;
            jobCount += jobs.size();

            executor.runAll(jobs);

            // In the order of the project paths, not in the order in which the jobs completed
            for (ProjectJob job : jobs) {
                if (job.failure != null) {
                    throw Failures.rethrow(job.failure);
                }
            }
            for (ProjectJob job : jobs) {
                computed.putAll(job.nodeRelationships);
                job.placeholderResults.forEach(PlaceholderNode::resolvedTo);
            }
            for (ProjectJob job : jobs) {
                job.nodeRelationships.forEach(this::demandSuccessorsOf);
                for (PlaceholderNode placeholder : job.placeholderResults.keySet()) {
                    demandResultOf(placeholder, placeholderTraversal.get(placeholder));
                }
            }
        }

        // region Substitution

        private ComputedRelationships substitutePlaceholders() {
            Map<Node, NodeRelationships> table = new LinkedHashMap<>(computed.size());
            computed.forEach((node, relationships) -> table.put(node, relationships.map(ParallelRelationshipResolver::expandPlaceholders)));
            return new ComputedRelationships(table, rounds, jobCount);
        }

        // endregion

        // region ProjectConfinement.Phase

        @Override
        public Thread getCoordinatingThread() {
            return coordinatingThread;
        }

        @Override
        public boolean isStrict() {
            return strict;
        }

        @Override
        public boolean hasFault(String fault) {
            return faults.contains(fault);
        }

        @Override
        public boolean runWithLockOf(Path projectIdentityPath, Runnable action) {
            ProjectState project = projectOfBuild(projectIdentityPath);
            if (project == null) {
                return false;
            }
            project.runWithModelLock(() -> {
                action.run();
                return null;
            });
            return true;
        }

        @Override
        public boolean holdsLockOf(Path projectIdentityPath) {
            ProjectState project = projectOfBuild(projectIdentityPath);
            return project == null || project.hasMutableState();
        }

        @Override
        public boolean isFirstReport(String key) {
            return reported.add(key);
        }

        @Override
        public long getStartStamp() {
            return startStamp;
        }

        @Override
        public void violation(String rule, String message) {
            throw new IllegalStateException(message + " To build the task graph sequentially, disable '" + ParallelTaskGraphOptions.PARALLEL_TASK_GRAPH.getPropertyName() + "'.");
        }

        @Override
        public boolean isProjectOfBuild(Path projectIdentityPath) {
            return projectOfBuild(projectIdentityPath) != null;
        }

        @Nullable
        private ProjectState projectOfBuild(Path projectIdentityPath) {
            ProjectState project = projectLookup.apply(projectIdentityPath);
            return project == null ? null : inThisBuild(project);
        }

        // endregion
    }

    /**
     * Expands the placeholders of a set, keeping the order.
     */
    private static ImmutableSet<Node> expandPlaceholders(ImmutableSet<Node> nodes) {
        if (nodes.stream().noneMatch(PlaceholderNode.class::isInstance)) {
            return nodes;
        }
        Set<Node> result = new LinkedHashSet<>();
        Set<PlaceholderNode> visited = newIdentityHashSet();
        for (Node node : nodes) {
            expandInto(node, result, visited);
        }
        return ImmutableSet.copyOf(result);
    }

    private static void expandInto(Node node, Set<Node> result, Set<PlaceholderNode> visited) {
        if (!(node instanceof PlaceholderNode)) {
            result.add(node);
            return;
        }
        PlaceholderNode placeholder = (PlaceholderNode) node;
        if (!visited.add(placeholder)) {
            return;
        }
        ImmutableSet<Node> resolved = placeholder.getResolvedNodes();
        if (resolved == null) {
            throw new IllegalStateException("The " + placeholder.getKey() + " were not resolved.");
        }
        for (Node resolvedNode : resolved) {
            expandInto(resolvedNode, result, visited);
        }
    }

    /**
     * Runs the demands of one project, while holding the lock of that project.
     */
    private final class ProjectJob implements Job {
        private final Phase phase;
        private final ProjectState project;
        private final TaskDependencyResolver projectResolver;
        private final List<Object> demands;
        private final Set<Node> decided;
        private final LinkedHashMap<Node, NodeRelationships> nodeRelationships = new LinkedHashMap<>();
        private final LinkedHashMap<PlaceholderNode, ImmutableSet<Node>> placeholderResults = new LinkedHashMap<>();
        private @Nullable Throwable failure;

        ProjectJob(Phase phase, ProjectState project, TaskDependencyResolver projectResolver, List<Object> demands, Set<Node> decided) {
            this.phase = phase;
            this.project = project;
            this.projectResolver = projectResolver;
            this.demands = demands;
            this.decided = decided;
        }

        @Override
        public String getDisplayName() {
            return "Resolve task graph relationships of " + project.getDisplayName().getDisplayName();
        }

        @Override
        public void run() {
            LOGGER.info("Resolving task graph relationships of {} on thread '{}'.", project.getDisplayName().getDisplayName(), Thread.currentThread().getName());
            if (phase.hasFault(ProjectConfinement.FAULT_NO_PROJECT_LOCK)) {
                ProjectConfinement.runAsJob(phase, this::resolveDemands);
                return;
            }
            project.runWithModelLock(() -> {
                ProjectConfinement.runAsJob(phase, this::resolveDemands);
                return null;
            });
        }

        private void resolveDemands() {
            try {
                ArrayDeque<Object> queue = new ArrayDeque<>(demands);
                while (!queue.isEmpty()) {
                    Object demand = queue.removeFirst();
                    if (demand instanceof PlaceholderDemand) {
                        PlaceholderDemand placeholderDemand = (PlaceholderDemand) demand;
                        ImmutableSet<Node> nodes = resolvePlaceholder(projectResolver, placeholderDemand.requester, placeholderDemand.requester, placeholderDemand.placeholder.getKey());
                        placeholderResults.put(placeholderDemand.placeholder, nodes);
                        if (placeholderDemand.traverse) {
                            continueWith(nodes, queue);
                        }
                    } else {
                        Node node = (Node) demand;
                        NodeRelationships relationships = node.computeRelationships(projectResolver);
                        nodeRelationships.put(node, relationships);
                        continueWith(relationships.getDependencies(), queue);
                        continueWith(relationships.getFinalizedBy(), queue);
                    }
                }
            } catch (Throwable t) {
                if (Failures.isFatal(t)) {
                    throw t;
                }
                failure = t;
            }
        }

        private void continueWith(Collection<Node> successors, ArrayDeque<Object> queue) {
            for (Node successor : successors) {
                if (successor instanceof PlaceholderNode) {
                    continue;
                }
                ProjectState owner = ownerOf(successor);
                if (owner != null && owner.getIdentityPath().equals(project.getIdentityPath()) && decided.add(successor) && phase.shouldResolve(successor)) {
                    queue.add(successor);
                }
            }
        }
    }

    // region Helpers used by jobs and by the coordinating thread

    /**
     * Resolves the dependencies of the placeholder for the given task. A failure is wrapped as the walk of the requester would wrap it.
     */
    private static ImmutableSet<Node> resolvePlaceholder(TaskDependencyResolver placeholderResolver, @Nullable Task task, @Nullable Task requester, PlaceholderNode.Key key) {
        try {
            return ImmutableSet.copyOf(placeholderResolver.resolveDependenciesWithoutWrappingFailure(task, key.getDependencies()));
        } catch (Exception failure) {
            throw CachingTaskDependencyResolveContext.wrapFailure(requester, failure);
        }
    }

    @Nullable
    private ProjectState ownerOf(Node node) {
        ProjectInternal project = node.getRelationshipsOwner();
        if (project == null) {
            return null;
        }
        return inThisBuild(project.getOwner());
    }

    @Nullable
    private ProjectState ownerOf(PlaceholderNode.Key key) {
        Path owner = key.getOwner();
        if (owner == null) {
            return null;
        }
        ProjectState project = projectLookup.apply(owner);
        return project == null ? null : inThisBuild(project);
    }

    @Nullable
    private ProjectState inThisBuild(ProjectState project) {
        return project.getIdentity().getBuildPath().equals(buildPath) ? project : null;
    }

    // endregion
}
