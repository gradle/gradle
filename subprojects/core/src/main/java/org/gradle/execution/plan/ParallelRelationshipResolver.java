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
import java.util.concurrent.ConcurrentMap;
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
 * A failure is the result of the node or of the placeholder that failed. Nothing is resolved twice.
 * The result is a table that the depth-first walk applies instead of {@link Node#resolveDependencies}.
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
         * Runs an action that waits for another thread of the phase, releasing the project locks of the current thread while it waits.
         */
        default void blocking(Runnable action) {
            action.run();
        }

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
            public void blocking(Runnable action) {
                workerLeaseService.blocking(action);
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
        private final Map<Node, Outcome> outcomes;
        private final int rounds;
        private final int jobs;

        private ComputedRelationships(Map<Node, Outcome> outcomes, int rounds, int jobs) {
            this.outcomes = outcomes;
            this.rounds = rounds;
            this.jobs = jobs;
        }

        int getRounds() {
            return rounds;
        }

        int getJobs() {
            return jobs;
        }

        /**
         * Applies the relationships of the node, or rethrows the exception that computing them threw.
         */
        void applyTo(Node node) {
            Outcome outcome = outcomes.get(node);
            if (outcome == null) {
                throw new IllegalStateException("The relationships of " + node + " were not computed ahead of the depth-first walk.");
            }
            if (outcome.failure != null) {
                throw Failures.rethrow(outcome.failure);
            }
            NodeRelationships relationships = outcome.getRelationships();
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
            return outcomes.keySet();
        }

        /**
         * The relationships of the node, or {@code null} when computing them failed or when they were not computed.
         */
        @Nullable
        NodeRelationships getRelationships(Node node) {
            Outcome outcome = outcomes.get(node);
            return outcome == null ? null : outcome.relationships;
        }

        /**
         * The failure of the node, or {@code null} when it did not fail or when it was not computed.
         */
        @Nullable
        Throwable getFailure(Node node) {
            Outcome outcome = outcomes.get(node);
            return outcome == null ? null : outcome.failure;
        }
    }

    private static final class Outcome {
        private final @Nullable NodeRelationships relationships;
        private final @Nullable Throwable failure;
        // The placeholders that the walks of the node reached, in the order in which a sequential walk would visit them. For a failure, those before the failure
        private final List<PlaceholderNode> walkPlaceholders;

        private Outcome(@Nullable NodeRelationships relationships, @Nullable Throwable failure, List<PlaceholderNode> walkPlaceholders) {
            this.relationships = relationships;
            this.failure = failure;
            this.walkPlaceholders = walkPlaceholders;
        }

        static Outcome success(NodeRelationships relationships) {
            return new Outcome(relationships, null, Collections.emptyList());
        }

        static Outcome failure(Throwable failure) {
            return new Outcome(null, failure, Collections.emptyList());
        }

        NodeRelationships getRelationships() {
            if (relationships == null) {
                throw new IllegalStateException("No relationships.");
            }
            return relationships;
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

    private static final class PlaceholderOutcome {
        final @Nullable ImmutableSet<Node> nodes;
        final @Nullable Throwable failure;
        final List<PlaceholderNode> walkPlaceholders;

        PlaceholderOutcome(@Nullable ImmutableSet<Node> nodes, @Nullable Throwable failure, List<PlaceholderNode> walkPlaceholders) {
            this.nodes = nodes;
            this.failure = failure;
            this.walkPlaceholders = walkPlaceholders;
        }
    }

    private final class Phase implements ProjectConfinement.Phase {
        private final Thread coordinatingThread = Thread.currentThread();
        private final Predicate<? super Node> filter;
        private final Set<String> reported = ConcurrentHashMap.newKeySet();
        private final ConcurrentMap<Thread, Object> creationWaits = new ConcurrentHashMap<>();
        private final Set<Object> finalizedDuringPhase = Collections.newSetFromMap(new ConcurrentHashMap<>());
        private final Predicate<Path> isProjectOfBuild = this::isProjectOfBuild;
        private final TaskDependencyResolver coordinatorResolver;
        private int rounds;
        private int jobCount;

        // Used by the coordinating thread only
        private final LinkedHashMap<Node, Outcome> outcomes = new LinkedHashMap<>();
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
            ImmutableSet<Node> nodes = placeholder.getResolvedNodes();
            if (nodes != null) {
                for (Node node : nodes) {
                    demandSuccessor(node, traverse, requester);
                }
            } else {
                // Their failures come before the failure of the placeholder
                for (PlaceholderNode preceding : placeholder.getWalkPlaceholders()) {
                    demandPlaceholder(preceding, false, requester);
                }
            }
        }

        @Nullable
        private Task requesterOf(PlaceholderNode placeholder) {
            Optional<Task> requester = placeholderRequester.get(placeholder);
            return requester == null ? null : requester.orElse(null);
        }

        private void demandSuccessorsOf(Node node, Outcome outcome) {
            Task requester = node.getRelationshipsTask();
            if (outcome.relationships == null) {
                // Their failures come before the failure of the node
                for (PlaceholderNode preceding : outcome.walkPlaceholders) {
                    demandPlaceholder(preceding, false, requester);
                }
                return;
            }
            NodeRelationships relationships = outcome.relationships;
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
                    PlaceholderNode.Key key = placeholder.getKey();
                    record(placeholder, resolvePlaceholder(coordinatorResolver, key.getTask(), key));
                    demandResultOf(placeholder, placeholderTraversal.get(placeholder));
                } else {
                    Node node = (Node) demand;
                    Outcome outcome = computeOutcome(node, coordinatorResolver);
                    outcomes.put(node, outcome);
                    demandSuccessorsOf(node, outcome);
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
                outcomes.putAll(job.nodeOutcomes);
                for (Map.Entry<PlaceholderNode, PlaceholderOutcome> entry : job.placeholderOutcomes.entrySet()) {
                    record(entry.getKey(), entry.getValue());
                }
            }
            for (ProjectJob job : jobs) {
                for (Map.Entry<Node, Outcome> entry : job.nodeOutcomes.entrySet()) {
                    demandSuccessorsOf(entry.getKey(), entry.getValue());
                }
                for (PlaceholderNode placeholder : job.placeholderOutcomes.keySet()) {
                    demandResultOf(placeholder, placeholderTraversal.get(placeholder));
                }
            }
        }

        private void record(PlaceholderNode placeholder, PlaceholderOutcome outcome) {
            if (outcome.failure != null) {
                placeholder.failedWith(outcome.failure, outcome.walkPlaceholders);
            } else {
                placeholder.resolvedTo(Objects.requireNonNull(outcome.nodes), outcome.walkPlaceholders);
            }
        }

        // region Substitution

        private ComputedRelationships substitutePlaceholders() {
            Map<Node, Outcome> table = new LinkedHashMap<>(outcomes.size());
            for (Map.Entry<Node, Outcome> entry : outcomes.entrySet()) {
                Node node = entry.getKey();
                Outcome outcome = entry.getValue();
                // A sequential walk visits each placeholder inline, so the first failed placeholder comes before anything that the walk does later
                Throwable placeholderFailure = firstFailureOf(outcome.walkPlaceholders);
                if (placeholderFailure != null) {
                    table.put(node, Outcome.failure(failureOf(node, placeholderFailure)));
                    continue;
                }
                if (outcome.relationships == null) {
                    table.put(node, outcome);
                    continue;
                }
                Substitution substitution = new Substitution();
                NodeRelationships relationships = outcome.relationships.map(substitution::expand);
                if (substitution.failure != null) {
                    table.put(node, Outcome.failure(failureOf(node, substitution.failure)));
                } else {
                    table.put(node, Outcome.success(relationships));
                }
            }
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
        public void blocking(Runnable action) {
            executor.blocking(action);
        }

        @Override
        public ConcurrentMap<Thread, Object> getCreationWaits() {
            return creationWaits;
        }

        @Override
        public void recordFinalizedDuringPhase(Object value) {
            finalizedDuringPhase.add(value);
        }

        @Override
        public boolean isFinalizedDuringPhase(Object value) {
            return finalizedDuringPhase.contains(value);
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
     * Expands the placeholders of a set, keeping the order. Remembers the first failed placeholder.
     */
    private static final class Substitution {
        private @Nullable Throwable failure;


        ImmutableSet<Node> expand(ImmutableSet<Node> nodes) {
            boolean hasPlaceholder = false;
            for (Node node : nodes) {
                if (node instanceof PlaceholderNode) {
                    hasPlaceholder = true;
                    break;
                }
            }
            if (!hasPlaceholder) {
                return nodes;
            }
            Set<Node> result = new LinkedHashSet<>();
            Set<PlaceholderNode> visited = newIdentityHashSet();
            for (Node node : nodes) {
                expandInto(node, result, visited);
            }
            return ImmutableSet.copyOf(result);
        }

        private void expandInto(Node node, Set<Node> result, Set<PlaceholderNode> visited) {
            if (!(node instanceof PlaceholderNode)) {
                result.add(node);
                return;
            }
            PlaceholderNode placeholder = (PlaceholderNode) node;
            if (!visited.add(placeholder)) {
                return;
            }
            if (!placeholder.isResolved()) {
                throw new IllegalStateException("The " + placeholder.getKey() + " were not resolved.");
            }
            Throwable placeholderFailure = placeholder.getFailure();
            if (placeholderFailure != null) {
                if (failure == null) {
                    failure = placeholderFailure;
                }
                return;
            }
            for (Node resolved : Objects.requireNonNull(placeholder.getResolvedNodes())) {
                expandInto(resolved, result, visited);
            }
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
        private final LinkedHashMap<Node, Outcome> nodeOutcomes = new LinkedHashMap<>();
        private final LinkedHashMap<PlaceholderNode, PlaceholderOutcome> placeholderOutcomes = new LinkedHashMap<>();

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
            ArrayDeque<Object> queue = new ArrayDeque<>(demands);
            while (!queue.isEmpty()) {
                Object demand = queue.removeFirst();
                if (demand instanceof PlaceholderDemand) {
                    PlaceholderDemand placeholderDemand = (PlaceholderDemand) demand;
                    PlaceholderOutcome outcome = resolvePlaceholder(projectResolver, placeholderDemand.requester, placeholderDemand.placeholder.getKey());
                    placeholderOutcomes.put(placeholderDemand.placeholder, outcome);
                    if (placeholderDemand.traverse && outcome.nodes != null) {
                        continueWith(outcome.nodes, queue);
                    }
                } else {
                    Node node = (Node) demand;
                    Outcome outcome = computeOutcome(node, projectResolver);
                    nodeOutcomes.put(node, outcome);
                    if (outcome.relationships != null) {
                        continueWith(outcome.relationships.getDependencies(), queue);
                        continueWith(outcome.relationships.getFinalizedBy(), queue);
                    }
                }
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

    private static Outcome computeOutcome(Node node, TaskDependencyResolver nodeResolver) {
        nodeResolver.startRecordingPlaceholders();
        try {
            NodeRelationships relationships = node.computeRelationships(nodeResolver);
            return new Outcome(relationships, null, nodeResolver.getRecordedPlaceholders());
        } catch (Throwable failure) {
            if (Failures.isFatal(failure)) {
                throw failure;
            }
            return new Outcome(null, failure, nodeResolver.getRecordedPlaceholders());
        }
    }

    private static PlaceholderOutcome resolvePlaceholder(TaskDependencyResolver placeholderResolver, @Nullable Task task, PlaceholderNode.Key key) {
        placeholderResolver.startRecordingPlaceholders();
        try {
            ImmutableSet<Node> nodes = ImmutableSet.copyOf(placeholderResolver.resolveDependenciesWithoutWrappingFailure(task, key.getDependencies()));
            return new PlaceholderOutcome(nodes, null, placeholderResolver.getRecordedPlaceholders());
        } catch (Throwable failure) {
            if (Failures.isFatal(failure)) {
                throw failure;
            }
            return new PlaceholderOutcome(null, failure, placeholderResolver.getRecordedPlaceholders());
        }
    }

    /**
     * The failure that a sequential walk would see first: the first of the placeholders that failed, where the nested placeholders of
     * each placeholder come before its own failure.
     */
    @Nullable
    private static Throwable firstFailureOf(List<PlaceholderNode> placeholders) {
        Set<PlaceholderNode> visited = newIdentityHashSet();
        for (PlaceholderNode placeholder : placeholders) {
            Throwable failure = firstFailureOf(placeholder, visited);
            if (failure != null) {
                return failure;
            }
        }
        return null;
    }

    @Nullable
    private static Throwable firstFailureOf(PlaceholderNode placeholder, Set<PlaceholderNode> visited) {
        if (!visited.add(placeholder)) {
            return null;
        }
        for (PlaceholderNode nested : placeholder.getWalkPlaceholders()) {
            Throwable failure = firstFailureOf(nested, visited);
            if (failure != null) {
                return failure;
            }
        }
        return placeholder.getFailure();
    }

    private static Throwable failureOf(Node node, Throwable placeholderFailure) {
        if (!(placeholderFailure instanceof Exception)) {
            return placeholderFailure;
        }
        // Wrap in the same way as the walk of the node would have done, had it visited the dependency itself
        return CachingTaskDependencyResolveContext.wrapFailure(node.getRelationshipsTask(), (Exception) placeholderFailure);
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
