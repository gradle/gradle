/*
 * Copyright 2012 the original author or authors.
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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.gradle.api.Task;
import org.gradle.api.internal.tasks.TaskDependencyContainer;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.specs.Spec;
import org.gradle.api.specs.Specs;
import org.gradle.internal.resources.ResourceLockCoordinationService;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.AbstractCollection;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static com.google.common.collect.Sets.newIdentityHashSet;

/**
 * The mutation methods on this implementation are NOT threadsafe, and callers must synchronize access to these methods.
 */
@NullMarked
public class DefaultExecutionPlan implements ExecutionPlan, QueryableExecutionPlan {
    private static final Logger LOGGER = Logging.getLogger(DefaultExecutionPlan.class);
    private final Set<Node> entryNodes = new LinkedHashSet<>();
    private final NodeMapping nodeMapping = new NodeMapping();
    private final String displayName;
    private final TaskNodeFactory taskNodeFactory;
    private final TaskDependencyResolver dependencyResolver;
    private final ExecutionNodeAccessHierarchy outputHierarchy;
    private final ExecutionNodeAccessHierarchy destroyableHierarchy;
    private final ResourceLockCoordinationService lockCoordinator;
    private Spec<? super Task> filter = Specs.satisfyAll();
    private int order = 0;

    private final Set<Node> filteredNodes = newIdentityHashSet();
    private final Set<Node> finalizers = new LinkedHashSet<>();
    private final OrdinalNodeAccess ordinalNodeAccess;
    private final @Nullable ParallelRelationshipResolver parallelRelationshipResolver;
    private final @Nullable ExecutionPlanDump planDump;
    private final boolean graphTiming;
    private final boolean graphRulesReport;
    // The count of late creation orders when the parallel phase first ran for this plan, or -1
    private int lateOrdersAtFirstPhase = -1;
    // Only filled when the plan is dumped
    private final Map<Node, Integer> entryOrdinals = new LinkedHashMap<>();
    private Consumer<LocalTaskNode> completionHandler = localTaskNode -> {
    };

    private DefaultFinalizedExecutionPlan finalizedPlan;
    // An immutable copy of the final plan
    private ImmutableList<Node> scheduledNodes;

    public DefaultExecutionPlan(
        String displayName,
        TaskNodeFactory taskNodeFactory,
        OrdinalGroupFactory ordinalGroupFactory,
        TaskDependencyResolver dependencyResolver,
        ExecutionNodeAccessHierarchy outputHierarchy,
        ExecutionNodeAccessHierarchy destroyableHierarchy,
        ResourceLockCoordinationService lockCoordinator
    ) {
        this(displayName, taskNodeFactory, ordinalGroupFactory, dependencyResolver, outputHierarchy, destroyableHierarchy, lockCoordinator, null, null, false, false);
    }

    /**
     * @param parallelRelationshipResolver computes the relationships of nodes in parallel, when the current thread holds the lock of every project
     * @param planDump writes the plan to a file when it is finalized
     * @param graphTiming whether to log how long each discovery of nodes took
     * @param graphRulesReport whether to log the rule violations of the build when the relationships are computed sequentially
     */
    public DefaultExecutionPlan(
        String displayName,
        TaskNodeFactory taskNodeFactory,
        OrdinalGroupFactory ordinalGroupFactory,
        TaskDependencyResolver dependencyResolver,
        ExecutionNodeAccessHierarchy outputHierarchy,
        ExecutionNodeAccessHierarchy destroyableHierarchy,
        ResourceLockCoordinationService lockCoordinator,
        @Nullable ParallelRelationshipResolver parallelRelationshipResolver,
        @Nullable ExecutionPlanDump planDump,
        boolean graphTiming,
        boolean graphRulesReport
    ) {
        this.displayName = displayName;
        this.taskNodeFactory = taskNodeFactory;
        this.dependencyResolver = dependencyResolver;
        this.outputHierarchy = outputHierarchy;
        this.destroyableHierarchy = destroyableHierarchy;
        this.lockCoordinator = lockCoordinator;
        this.ordinalNodeAccess = new OrdinalNodeAccess(ordinalGroupFactory);
        this.parallelRelationshipResolver = parallelRelationshipResolver;
        this.planDump = planDump;
        this.graphTiming = graphTiming;
        this.graphRulesReport = graphRulesReport;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }

    @Override
    public QueryableExecutionPlan getContents() {
        return this;
    }

    @Override
    public TaskNode getNode(Task task) {
        return nodeMapping.get(task);
    }

    @Override
    public boolean contains(Node node) {
        return nodeMapping.contains(node);
    }

    @Override
    public void setScheduledWork(ScheduledWork work) {
        if (scheduledNodes != null) {
            throw new IllegalStateException("This execution plan already has nodes scheduled.");
        }
        scheduledNodes = work.getScheduledNodes();
        entryNodes.addAll(work.getEntryNodes());
        nodeMapping.addAll(scheduledNodes);
    }

    @Override
    public void addEntryTask(Task task) {
        addEntryTasks(Collections.singletonList(task));
    }

    @Override
    public void addEntryNode(Node node) {
        addEntryNodes(Collections.singletonList(node));
    }

    @Override
    public void addEntryTasks(Collection<? extends Task> tasks) {
        addEntryTasks(tasks, order++);
    }

    private void addEntryTasks(Collection<? extends Task> tasks, int ordinal) {
        SortedSet<Node> nodes = new TreeSet<>(NodeComparator.INSTANCE);
        for (Task task : tasks) {
            nodes.add(taskNodeFactory.getOrCreateNode(task));
        }
        doAddEntryNodes(nodes, ordinal);
    }

    @Override
    public void addEntryWork(TaskDependencyContainer dependencies) {
        Set<Node> nodes = dependencyResolver.resolveDependenciesFor(null, dependencies);
        addEntryNodes(nodes);
    }

    public void addEntryNodes(Collection<? extends Node> nodes) {
        addEntryNodes(nodes, order++);
    }

    private void addEntryNodes(Collection<? extends Node> nodes, int ordinal) {
        SortedSet<Node> sorted = new TreeSet<>(NodeComparator.INSTANCE);
        sorted.addAll(nodes);
        doAddEntryNodes(sorted, ordinal);
    }

    private void doAddEntryNodes(SortedSet<? extends Node> nodes, int ordinal) {
        scheduledNodes = null;
        ArrayDeque<Node> queue = new ArrayDeque<>();
        OrdinalGroup group = ordinalNodeAccess.group(ordinal);

        for (Node node : nodes) {
            node.maybeInheritOrdinalAsDependency(group);
            group.addEntryNode(node);
            entryNodes.add(node);
            queue.add(node);
            if (planDump != null) {
                entryOrdinals.putIfAbsent(node, ordinal);
            }
        }

        long start = graphTiming ? System.nanoTime() : 0;
        int nodesBefore = graphTiming ? nodeMapping.size() : 0;
        ParallelRelationshipResolver.ComputedRelationships computedRelationships = null;
        if (parallelRelationshipResolver != null && parallelRelationshipResolver.canRun()) {
            if (lateOrdersAtFirstPhase < 0) {
                lateOrdersAtFirstPhase = CreationOrderedNode.getLateOrderCount();
            }
            computedRelationships = parallelRelationshipResolver.computeRelationships(queue, this::nodeSatisfiesTaskFilter);
            long phaseEnd = graphTiming ? System.nanoTime() : 0;
            discoverNodeRelationships(queue, computedRelationships);
            if (graphTiming) {
                long end = System.nanoTime();
                LOGGER.lifecycle(
                    "Task graph discovery: total {} ms, parallel phase {} ms, rounds {}, jobs {}, link {} ms, nodes {}",
                    millis(end - start), millis(phaseEnd - start), computedRelationships.getRounds(), computedRelationships.getJobs(), millis(end - phaseEnd), nodeMapping.size() - nodesBefore
                );
            }
        } else if (graphRulesReport) {
            ProjectConfinement.runAsCoordinator(new ReportOnlyPhase(), () -> discoverNodeRelationships(queue, null));
        } else {
            discoverNodeRelationships(queue, null);
            if (graphTiming) {
                LOGGER.lifecycle("Task graph discovery: total {} ms, nodes {}", millis(System.nanoTime() - start), nodeMapping.size() - nodesBefore);
            }
        }
    }

    private static final class ReportOnlyPhase implements ProjectConfinement.Phase {
        private final Set<String> reported = new HashSet<>();

        @Override
        public void violation(String rule, String message) {
            if (reported.add(message)) {
                String line = "Task graph rule violated (" + rule + "): " + message;
                LOGGER.warn(line);
                LOGGER.info(line, new IllegalStateException(line));
            }
        }

        // The parallel planner checks isReportOnly() and skips this phase, so it never calls the methods that throw
        @Override
        public boolean isReportOnly() {
            return true;
        }

        @Override
        public boolean isProjectOfBuild(Path projectIdentityPath) {
            return true;
        }

        @Override
        public boolean hasFault(String fault) {
            return false;
        }

        @Override
        public Thread getCoordinatingThread() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isStrict() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean runWithLockOf(Path projectIdentityPath, Runnable action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean holdsLockOf(Path projectIdentityPath) {
            return true;
        }

        @Override
        public boolean isFirstReport(String key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long getStartStamp() {
            throw new UnsupportedOperationException();
        }
    }

    private static long millis(long nanos) {
        return TimeUnit.NANOSECONDS.toMillis(nanos);
    }

    /**
     * @param computedRelationships the relationships of the nodes that the walk resolves, computed ahead of time, or {@code null} to resolve each node during the walk
     */
    private void discoverNodeRelationships(Deque<Node> queue, ParallelRelationshipResolver.@Nullable ComputedRelationships computedRelationships) {
        Set<Node> visiting = new HashSet<>();
        HeadInsertBuffer<Node> successorBuffer = new HeadInsertBuffer<>();
        while (!queue.isEmpty()) {
            Node node = queue.getFirst();
            node.prepareForScheduling();
            if (node.getDependenciesProcessed() || node.isCannotRunInAnyPlan()) {
                // Have already visited this node or have already executed it - skip it
                queue.removeFirst();
                continue;
            }

            boolean filtered = !nodeSatisfiesTaskFilter(node);
            if (filtered) {
                // Task is not required - skip it
                queue.removeFirst();
                node.dependenciesProcessed();
                node.filtered();
                filteredNodes.add(node);
                continue;
            }
            node.require();

            if (visiting.add(node)) {
                // Have not seen this node before - add its dependencies to the head of the queue and leave this
                // node in the queue
                if (computedRelationships != null) {
                    computedRelationships.applyTo(node);
                } else {
                    node.resolveDependencies(dependencyResolver);
                }
                for (Node successor : node.getHardSuccessors()) {
                    successor.maybeInheritOrdinalAsDependency(node.getGroup().asOrdinal());
                }
                for (Node successor : node.getDependencySuccessors()) {
                    if (!visiting.contains(successor)) {
                        successorBuffer.add(successor);
                    }
                }
                successorBuffer.drainTo(queue);
            } else {
                // Have visited this node's dependencies - add it to the graph
                queue.removeFirst();
                visiting.remove(node);
                node.dependenciesProcessed();
                // Finalizers run immediately after the node
                for (Node finalizer : node.getFinalizers()) {
                    finalizers.add(finalizer);
                    if (!visiting.contains(finalizer)) {
                        queue.addFirst(finalizer);
                    }
                }
            }
        }
    }

    private boolean nodeSatisfiesTaskFilter(Node successor) {
        if (successor instanceof LocalTaskNode) {
            return filter.isSatisfiedBy(((LocalTaskNode) successor).getTask());
        }
        return true;
    }

    @Override
    public void determineExecutionPlan() {
        if (scheduledNodes == null) {
            scheduledNodes = new DetermineExecutionPlanAction(
                nodeMapping,
                ordinalNodeAccess,
                entryNodes,
                finalizers
            ).run();
            finalizers.clear();
            markProperlyDeclaredNodesDiscoveredInPlan();
        }
    }

    /**
     * Walks dependency successors transitively from every {@link LocalTaskNode} in the plan and
     * notifies each reachable {@link TaskDeclarationAware} node which task declared it.
     * <p>
     * The per-node {@link DependencyResolver} chain only attributes direct {@code DefaultTransformNodeDependency}
     * wrappers it encounters, so it misses cross-set relationships such as a chained or
     * {@code @InputArtifactDependencies}-fed transform that isn't surfaced through the resolver path.
     * This post-graph BFS captures the full transitive set after the work graph is fully constructed,
     * which is the only point at which all dependency edges are known.
     */
    private void markProperlyDeclaredNodesDiscoveredInPlan() {
        for (Node node : nodeMapping) {
            if (node instanceof LocalTaskNode) {
                LocalTaskNode taskNode = (LocalTaskNode) node;
                Task task = taskNode.getTask();

                // Mark every TaskDeclarationAware node reachable from this task's direct dependency
                // successors without crossing into another LocalTaskNode. Stopping at task boundaries
                // preserves per-task declaration semantics: when B dependsOn A, A's declarations
                // should not be transitively attributed to B.
                Set<Node> visited = new HashSet<>();
                visited.add(taskNode);

                Deque<Node> queue = new ArrayDeque<>(taskNode.getDependencySuccessors());
                while (!queue.isEmpty()) {
                    Node current = queue.poll();
                    // Nodes may be dependencies of multiple paths, so we could encounter them multiple times on this traversal
                    if (!visited.add(current)) {
                        continue;
                    }
                    // Crossing into another task's subgraph would falsely attribute that
                    // task's declarations to the starting task. Skip without enqueuing.
                    if (current instanceof LocalTaskNode) {
                        continue;
                    }
                    // The only things that are declaration aware are Artifact Transform nodes, notify them
                    if (current instanceof TaskDeclarationAware) {
                        ((TaskDeclarationAware) current).markDeclaredBy(task);
                    }
                    for (Node successor : current.getDependencySuccessors()) {
                        // This early contans check avoids clogging the queue with already-seen nodes
                        if (!visited.contains(successor)) {
                            queue.add(successor);
                        }
                    }
                }
            }
        }
    }

    @Override
    public FinalizedExecutionPlan finalizePlan(
        boolean continueOnFailure,
        boolean continueOnVerificationFailure
    ) {
        if (scheduledNodes == null) {
            throw new IllegalStateException("Nodes have not been scheduled yet.");
        }
        if (finalizedPlan == null) {
            if (planDump != null) {
                planDump.write(entryNodes, entryOrdinals, scheduledNodes, filteredNodes);
            }
            if (lateOrdersAtFirstPhase >= 0) {
                LOGGER.info("Nodes of {} numbered when their order was read, instead of when they were linked: {}.", displayName, CreationOrderedNode.getLateOrderCount() - lateOrdersAtFirstPhase);
            }
            dependencyResolver.clear();
            // Should make an immutable copy of the contents to pass to the finalized plan and also to use in this instance
            finalizedPlan = new DefaultFinalizedExecutionPlan(displayName, ordinalNodeAccess, outputHierarchy, destroyableHierarchy, lockCoordinator, scheduledNodes, continueOnFailure, continueOnVerificationFailure, this, completionHandler);
        }
        return finalizedPlan;
    }

    @Override
    public void close() {
        if (finalizedPlan != null) {
            finalizedPlan.close();
        }
        for (Node node : nodeMapping) {
            node.reset();
        }
        for (Node node : filteredNodes) {
            node.reset();
        }
        completionHandler = localTaskNode -> {
        };
        entryNodes.clear();
        entryOrdinals.clear();
        nodeMapping.clear();
        filteredNodes.clear();
        finalizers.clear();
        scheduledNodes = null;
        ordinalNodeAccess.reset();
        dependencyResolver.clear();
    }

    @Override
    public void onComplete(Consumer<LocalTaskNode> handler) {
        Consumer<LocalTaskNode> previous = this.completionHandler;
        this.completionHandler = node -> {
            previous.accept(node);
            handler.accept(node);
        };
    }

    @Override
    public Set<Task> getTasks() {
        return nodeMapping.getTasks();
    }

    @Override
    public Set<Task> getRequestedTasks() {
        ImmutableSet.Builder<Task> builder = ImmutableSet.builder();
        for (Node entryNode : entryNodes) {
            if (entryNode instanceof LocalTaskNode) {
                builder.add(((LocalTaskNode) entryNode).getTask());
            }
        }
        return builder.build();
    }

    @Override
    public ScheduledWork getScheduledNodes() {
        if (scheduledNodes == null) {
            throw new IllegalStateException("Nodes have not been scheduled yet.");
        }
        for (Node node : scheduledNodes) {
            if (node instanceof TaskNode) {
                // The task for a node can be attached lazily
                // Ensure the task is available if the caller happens to need it.
                // It would be better for callers to not touch nodes directly, but instead take some immutable snapshot here
                ((TaskNode) node).getTask();
            }
        }
        // We're not filtering entryNodes to only contain scheduled nodes here to avoid performance penalty for clients that
        // don't care about the entry nodes at all.
        return new ScheduledWork(scheduledNodes, ImmutableSet.copyOf(entryNodes));
    }

    @Override
    public Set<Task> getFilteredTasks() {
        ImmutableSet.Builder<Task> builder = ImmutableSet.builder();
        for (Node filteredNode : filteredNodes) {
            if (filteredNode instanceof LocalTaskNode) {
                builder.add(((LocalTaskNode) filteredNode).getTask());
            }
        }
        return builder.build();
    }

    @Override
    public void addFilter(Spec<? super Task> filter) {
        this.filter = Specs.intersect(this.filter, filter);
    }

    @Override
    public int size() {
        return nodeMapping.getNumberOfPublicNodes();
    }

    static class NodeMapping extends AbstractCollection<Node> {
        private final Map<Task, LocalTaskNode> taskMapping = new LinkedHashMap<>();
        private final Set<Node> nodes = new LinkedHashSet<>();

        @Override
        public boolean contains(Object o) {
            return nodes.contains(o);
        }

        @Override
        public boolean add(Node node) {
            if (!nodes.add(node)) {
                return false;
            }
            if (node instanceof LocalTaskNode) {
                LocalTaskNode taskNode = (LocalTaskNode) node;
                taskMapping.put(taskNode.getTask(), taskNode);
            }
            return true;
        }

        public LocalTaskNode get(Task task) {
            LocalTaskNode taskNode = taskMapping.get(task);
            if (taskNode == null) {
                throw new IllegalStateException("Task is not part of the execution plan, no dependency information is available.");
            }
            return taskNode;
        }

        public Set<Task> getTasks() {
            return taskMapping.keySet();
        }

        @Override
        public Iterator<Node> iterator() {
            return nodes.iterator();
        }

        @Override
        public void clear() {
            nodes.clear();
            taskMapping.clear();
        }

        @Override
        public int size() {
            return nodes.size();
        }

        public int getNumberOfPublicNodes() {
            int publicNodes = 0;
            for (Node node : this) {
                if (node.isPublicNode()) {
                    publicNodes++;
                }
            }
            return publicNodes;
        }

        public void retainFirst(int count) {
            Iterator<Node> executionPlanIterator = nodes.iterator();
            for (int i = 0; i < count; i++) {
                executionPlanIterator.next();
            }
            while (executionPlanIterator.hasNext()) {
                Node removedNode = executionPlanIterator.next();
                executionPlanIterator.remove();
                if (removedNode instanceof LocalTaskNode) {
                    taskMapping.remove(((LocalTaskNode) removedNode).getTask());
                }
            }
        }
    }
}
