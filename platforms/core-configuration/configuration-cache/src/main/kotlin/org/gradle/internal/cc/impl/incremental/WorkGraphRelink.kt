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

package org.gradle.internal.cc.impl.incremental

import org.gradle.api.CircularReferenceException
import org.gradle.internal.serialize.codecs.core.IndexedGroup
import org.gradle.internal.serialize.codecs.core.IndexedNode
import org.gradle.internal.serialize.codecs.core.IndexedNodeKind
import org.gradle.internal.serialize.codecs.core.NodeComparatorKey
import org.gradle.internal.serialize.codecs.core.SuccessorKind
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex
import org.gradle.util.Path
import java.util.IdentityHashMap
import java.util.PriorityQueue


/**
 * Computes the node groups and a valid node order of a work graph with a single ordinal group from its edges and entry nodes,
 * the way the execution plan computes them for live nodes.
 *
 * Follows `DefaultExecutionPlan.discoverNodeRelationships` for the ordinal of each node, `DetermineExecutionPlanAction.updateFinalizerGroups`
 * for the finalizer groups and `Node.maybeUpdateOrdinalGroup` for the ordinals inherited from successors.
 * Sets of successors and predecessors are visited in the order of `NodeComparator`, from the keys the index keeps for each node.
 */
internal
object WorkGraphRelink {

    /**
     * Returns the graph with recomputed groups, ordered so that every node comes after its dependencies, must-run-after and finalized nodes,
     * keeping the order of [WorkGraphIndex.nodes] where possible. Should-run-after edges that close a cycle are dropped.
     *
     * @throws CircularReferenceException when dependencies, must-run-after or finalizer edges form a cycle
     */
    fun relink(index: WorkGraphIndex): WorkGraphIndex {
        val graph = Graph(index)
        val order = graph.order()
        val groups = graph.groups(order)
        val toIndexed = IdentityHashMap<Group, IndexedGroup>()
        val nodes = order.map { i ->
            val node = graph.nodes[i]
            val successors = node.successors.toMutableList()
            if (SuccessorKind.SHOULD.ordinal < successors.size) {
                successors[SuccessorKind.SHOULD.ordinal] = graph.should[i].map { graph.nodes[it].id }.toIntArray()
            }
            node.withSuccessors(successors).withGroup(indexedGroupOf(groups[i], graph, toIndexed))
        }
        return WorkGraphIndex(index.ownerFiles, nodes, index.entryNodeIds, index.nextNodeId)
    }

    /**
     * Checks that relinking reproduces the groups of a graph that the execution plan computed, and returns the differences.
     */
    fun differencesFromStoredGroups(index: WorkGraphIndex): List<String> {
        val stored = describeGroups(index)
        val relinked = describeGroups(relink(index))
        val differences = mutableListOf<String>()
        for (node in index.nodes) {
            val storedGroup = stored.nodeGroups.getValue(node.id)
            val relinkedGroup = relinked.nodeGroups.getValue(node.id)
            if (storedGroup != relinkedGroup) {
                differences.add("node '${node.label}': stored $storedGroup, relinked $relinkedGroup")
            }
        }
        for (finalizer in stored.finalizerGroups.keys + relinked.finalizerGroups.keys) {
            if (stored.finalizerGroups[finalizer] != relinked.finalizerGroups[finalizer]) {
                differences.add(
                    "finalizer group of '$finalizer': stored ${stored.finalizerGroups[finalizer]}, relinked ${relinked.finalizerGroups[finalizer]}"
                )
            }
        }
        return differences
    }

    class GroupDescription(
        /** The group of each node by node id, rendered by value. */
        val nodeGroups: Map<Int, String>,
        /** The delegate and ordinal of each finalizer group, by finalizer label. */
        val finalizerGroups: Map<String, String>
    )

    fun describeGroups(index: WorkGraphIndex): GroupDescription {
        val labels = index.nodes.associate { it.id to it.label }
        val finalizers = sortedMapOf<String, String>()
        val nodeGroups = index.nodes.associate { it.id to render(it.group, labels, finalizers) }
        return GroupDescription(nodeGroups, finalizers)
    }

    /**
     * Renders a group by value. Finalizer groups are named by their finalizer, and their content goes to [finalizers] once.
     */
    private
    fun render(group: IndexedGroup, labels: Map<Int, String>, finalizers: MutableMap<String, String>): String = when (group) {
        IndexedGroup.Default -> "default"
        is IndexedGroup.Ordinal -> "ordinal ${group.ordinal}"
        is IndexedGroup.Finalizer -> {
            val label = labels.getValue(group.finalizerNodeId)
            if (label !in finalizers) {
                finalizers[label] = "delegate (${render(group.delegate, labels, finalizers)}), ordinal ${group.ordinal}"
            }
            "finalizer '$label'"
        }

        is IndexedGroup.Composite -> {
            val members = group.finalizerGroups.map { render(it, labels, finalizers) }.sorted()
            "composite reachable ${group.isReachableFromEntryPoint}, ordinal group (${render(group.ordinalGroup, labels, finalizers)}), $members"
        }
    }

    private
    fun indexedGroupOf(group: Group, graph: Graph, toIndexed: IdentityHashMap<Group, IndexedGroup>): IndexedGroup =
        toIndexed[group] ?: when (group) {
            DefaultGroup -> IndexedGroup.Default
            is OrdinalGroup -> IndexedGroup.Ordinal(group.ordinal)
            is FinalizerGroup -> IndexedGroup.Finalizer(
                graph.nodes[group.node].id,
                indexedGroupOf(group.delegate, graph, toIndexed),
                group.ordinal?.ordinal
            )

            is CompositeGroup -> IndexedGroup.Composite(
                group.isReachableFromEntryPoint,
                indexedGroupOf(group.ordinalGroup, graph, toIndexed),
                group.finalizerGroups.map { indexedGroupOf(it, graph, toIndexed) }
            )
        }.also { toIndexed[group] = it }

    /**
     * Mirrors the node groups of the execution plan. Like there, a finalizer group is mutable and shared by its members.
     */
    private
    sealed class Group

    private
    object DefaultGroup : Group()

    private
    class OrdinalGroup(val ordinal: Int) : Group()

    private
    class FinalizerGroup(val node: Int, val delegate: Group, var ordinal: OrdinalGroup?) : Group()

    private
    class CompositeGroup(val isReachableFromEntryPoint: Boolean, val ordinalGroup: Group, val finalizerGroups: Set<FinalizerGroup>) : Group()

    private
    fun asOrdinal(group: Group): OrdinalGroup? = when (group) {
        DefaultGroup -> null
        is OrdinalGroup -> group
        is FinalizerGroup -> group.ordinal
        is CompositeGroup -> asOrdinal(group.ordinalGroup)
    }

    private
    fun isReachableFromEntryPoint(group: Group): Boolean = when (group) {
        DefaultGroup -> false
        is OrdinalGroup -> true
        is FinalizerGroup -> isReachableFromEntryPoint(group.delegate)
        is CompositeGroup -> group.isReachableFromEntryPoint
    }

    private
    fun hasFinalizers(group: Group) = group is FinalizerGroup || group is CompositeGroup

    private
    fun finalizerGroupsOf(group: Group): Set<FinalizerGroup> = when (group) {
        is FinalizerGroup -> setOf(group)
        is CompositeGroup -> group.finalizerGroups
        else -> emptySet()
    }

    private
    fun ordinalGroupOf(group: Group): Group = when (group) {
        is FinalizerGroup -> group.delegate
        is CompositeGroup -> group.ordinalGroup
        else -> group
    }

    /** `NodeGroup.withOrdinalGroup`. */
    private
    fun withOrdinalGroup(group: Group, ordinal: OrdinalGroup): Group = when (group) {
        DefaultGroup, is OrdinalGroup -> ordinal
        is FinalizerGroup -> group.also { it.ordinal = ordinal }
        is CompositeGroup -> CompositeGroup(group.isReachableFromEntryPoint, ordinal, group.finalizerGroups)
    }

    /** `NodeGroup.reachableFrom`. */
    private
    fun reachableFrom(group: Group, ordinal: OrdinalGroup): Group = when (group) {
        DefaultGroup, is OrdinalGroup -> ordinal
        is FinalizerGroup -> group.also { it.ordinal = ordinal }
        is CompositeGroup -> CompositeGroup(true, ordinal, group.finalizerGroups)
    }

    /** `Node.maybeInheritGroupAsFinalizerDependency` and `CompositeNodeGroup.mergeInto`. */
    private
    fun inheritAsFinalizerDependency(finalizers: Group, current: Group): Group = when {
        current === finalizers || current === DefaultGroup -> finalizers
        current is OrdinalGroup -> CompositeGroup(true, current, finalizerGroupsOf(finalizers))
        isReachableFromEntryPoint(current) == isReachableFromEntryPoint(finalizers) &&
            finalizerGroupsOf(current).containsAll(finalizerGroupsOf(finalizers)) -> current

        else -> CompositeGroup(
            isReachableFromEntryPoint(current) || isReachableFromEntryPoint(finalizers),
            ordinalGroupOf(current),
            LinkedHashSet(finalizerGroupsOf(current)).apply { addAll(finalizerGroupsOf(finalizers)) }
        )
    }

    private
    class Graph(index: WorkGraphIndex) {
        val nodes: List<IndexedNode> = index.nodes
        private
        val positionOf = HashMap<Int, Int>(nodes.size * 2).apply { nodes.forEachIndexed { i, node -> put(node.id, i) } }
        private
        val comparator = Comparator<Int> { a, b -> compareNodes(nodes[a], nodes[b], a, b, ::pathAt) }

        /** Sorting compares each node many times, and parsing its path each time dominated a partial update. */
        private
        val paths = arrayOfNulls<Path>(nodes.size)

        private
        fun pathAt(position: Int): Path =
            paths[position] ?: Path.path(nodes[position].label).also { paths[position] = it }

        val dependencies = successorsOf(SuccessorKind.DEPENDENCY)
        val should = successorsOf(SuccessorKind.SHOULD).map { it.toMutableList() }
        val must = successorsOf(SuccessorKind.MUST)
        val finalizing = successorsOf(SuccessorKind.FINALIZING)
        private
        val dependencyPredecessors = predecessorsOf(dependencies)
        private
        val finalizers = predecessorsOf(finalizing)
        private
        val entryNodes = index.entryNodeIds.mapNotNull { positionOf[it] }.sortedWith(comparator)

        /** `TaskNode.getHardSuccessors`: finalized nodes, must-run-after, dependencies. */
        fun hardSuccessors(i: Int): Sequence<Int> =
            finalizing[i].asSequence() + must[i].asSequence() + dependencies[i].asSequence()

        private
        fun successorsOf(kind: SuccessorKind): List<List<Int>> =
            nodes.map { node ->
                if (kind.ordinal < node.successors.size) node.successorsOf(kind).asList().mapNotNull { positionOf[it] } else emptyList()
            }

        private
        fun predecessorsOf(successors: List<List<Int>>): List<List<Int>> {
            val result = List(nodes.size) { mutableListOf<Int>() }
            successors.forEachIndexed { from, targets -> targets.forEach { result[it].add(from) } }
            return result.map { predecessors -> predecessors.distinct().sortedWith(comparator) }
        }

        /**
         * A topological order that keeps the index order where it can; should-run-after edges are dropped where they close a cycle.
         */
        fun order(): List<Int> {
            val n = nodes.size
            val predecessors = List(n) { mutableListOf<Int>() }
            val remaining = IntArray(n)
            fun successorsForOrder(i: Int) = (hardSuccessors(i) + should[i].asSequence()).distinct().filter { it != i }
            for (i in 0 until n) {
                successorsForOrder(i).forEach { successor ->
                    predecessors[successor].add(i)
                    remaining[i]++
                }
            }
            val ready = PriorityQueue<Int>()
            (0 until n).filterTo(ready) { remaining[it] == 0 }
            val placed = BooleanArray(n)
            val result = ArrayList<Int>(n)
            while (result.size < n) {
                if (ready.isEmpty()) {
                    val (from, to) = shouldEdgeClosingACycle(placed)
                    should[from].remove(to)
                    if (to !in hardSuccessors(from)) {
                        predecessors[to].remove(from)
                        if (--remaining[from] == 0) {
                            ready.add(from)
                        }
                    }
                    continue
                }
                val next = ready.poll()
                placed[next] = true
                result.add(next)
                for (predecessor in predecessors[next]) {
                    if (--remaining[predecessor] == 0) {
                        ready.add(predecessor)
                    }
                }
            }
            return result
        }

        /**
         * Finds a cycle among the nodes not placed yet and returns its last should-run-after edge, or fails when the cycle has none.
         */
        private
        fun shouldEdgeClosingACycle(placed: BooleanArray): Pair<Int, Int> {
            val state = IntArray(nodes.size) // 0 not seen, 1 on the path, 2 done
            val path = ArrayList<Int>()
            for (start in nodes.indices) {
                if (placed[start] || state[start] != 0) {
                    continue
                }
                val stack = ArrayDeque<Iterator<Int>>()
                state[start] = 1
                path.add(start)
                stack.addLast((hardSuccessors(start) + should[start].asSequence()).filter { !placed[it] }.iterator())
                while (stack.isNotEmpty()) {
                    val successors = stack.last()
                    if (!successors.hasNext()) {
                        stack.removeLast()
                        state[path.removeAt(path.size - 1)] = 2
                        continue
                    }
                    val next = successors.next()
                    when (state[next]) {
                        1 -> return lastShouldEdgeOf(path.subList(path.indexOf(next), path.size) + next)
                        0 -> {
                            state[next] = 1
                            path.add(next)
                            stack.addLast((hardSuccessors(next) + should[next].asSequence()).filter { !placed[it] }.iterator())
                        }
                    }
                }
            }
            error("Expected a cycle among the nodes that are not ordered yet.")
        }

        private
        fun lastShouldEdgeOf(cycle: List<Int>): Pair<Int, Int> {
            for (k in cycle.size - 2 downTo 0) {
                val from = cycle[k]
                val to = cycle[k + 1]
                if (to in should[from] && to !in hardSuccessors(from)) {
                    return from to to
                }
            }
            val tasks = cycle.dropLast(1).map { nodes[it] }.filter { it.kind == IndexedNodeKind.TASK }.map { it.label }
            throw CircularReferenceException(
                "Circular dependency between the following tasks: ${tasks.joinToString(", ")}. " +
                    "It was found while updating the configuration cache entry incrementally; the next build configures all projects."
            )
        }

        fun groups(order: List<Int>): Array<Group> {
            val groups = Array<Group>(nodes.size) { DefaultGroup }
            val ordinal = OrdinalGroup(entryOrdinal())
            val finalizerNodes = discoverOrdinals(groups, ordinal)
            inheritFinalizerGroups(groups, finalizerNodes)
            for (i in order) {
                updateOrdinalGroup(groups, i)
            }
            return groups
        }

        private
        fun entryOrdinal(): Int =
            entryNodes.firstNotNullOfOrNull { (nodes[it].group as? IndexedGroup.Ordinal)?.ordinal } ?: 0

        /** `DefaultExecutionPlan.doAddEntryNodes` and `discoverNodeRelationships`; returns the finalizers in the order they were found. */
        private
        fun discoverOrdinals(groups: Array<Group>, ordinal: OrdinalGroup): Set<Int> {
            fun inheritOrdinal(i: Int, candidate: OrdinalGroup?) {
                if (candidate == null || groups[i] === candidate) {
                    return
                }
                val current = asOrdinal(groups[i])
                if (current == null || candidate.ordinal < current.ordinal) {
                    groups[i] = reachableFrom(groups[i], candidate)
                }
            }

            val queue = ArrayDeque<Int>()
            for (entry in entryNodes) {
                inheritOrdinal(entry, ordinal)
                queue.addLast(entry)
            }
            val visiting = BooleanArray(nodes.size)
            val processed = BooleanArray(nodes.size)
            val finalizerNodes = LinkedHashSet<Int>()
            while (queue.isNotEmpty()) {
                val node = queue.first()
                if (processed[node]) {
                    queue.removeFirst()
                    continue
                }
                if (!visiting[node]) {
                    visiting[node] = true
                    val candidate = asOrdinal(groups[node])
                    hardSuccessors(node).forEach { inheritOrdinal(it, candidate) }
                    dependencies[node].filter { !visiting[it] }.asReversed().forEach { queue.addFirst(it) }
                } else {
                    queue.removeFirst()
                    visiting[node] = false
                    processed[node] = true
                    for (finalizer in finalizers[node]) {
                        finalizerNodes.add(finalizer)
                        if (!visiting[finalizer]) {
                            queue.addFirst(finalizer)
                        }
                    }
                }
            }
            return finalizerNodes
        }

        /** `DetermineExecutionPlanAction.updateFinalizerGroups`. */
        private
        fun inheritFinalizerGroups(groups: Array<Group>, finalizerNodes: Set<Int>) {
            val ordered = ArrayList<Int>()
            val visiting = BooleanArray(nodes.size)
            val visited = BooleanArray(nodes.size)
            val queue = ArrayDeque(finalizerNodes)
            while (queue.isNotEmpty()) {
                val node = queue.first()
                if (visited[node]) {
                    queue.removeFirst()
                } else if (!visiting[node]) {
                    visiting[node] = true
                    dependencies[node].forEach { queue.addFirst(it) }
                } else {
                    visiting[node] = false
                    visited[node] = true
                    ordered.add(node)
                }
            }
            for (node in ordered.asReversed()) {
                var group = groups[node]
                for (predecessor in dependencyPredecessors[node]) {
                    if (hasFinalizers(groups[predecessor])) {
                        group = inheritAsFinalizerDependency(groups[predecessor], group)
                    }
                }
                if (finalizing[node].isNotEmpty()) {
                    group = FinalizerGroup(node, group, asOrdinal(group))
                }
                groups[node] = group
            }
        }

        /** `Node.maybeUpdateOrdinalGroup`. */
        private
        fun updateOrdinalGroup(groups: Array<Group>, i: Int) {
            val ordinal = asOrdinal(groups[i])
            var newOrdinal = ordinal
            for (successor in hardSuccessors(i)) {
                val successorOrdinal = asOrdinal(groups[successor])
                if (successorOrdinal != null && (newOrdinal == null || successorOrdinal.ordinal > newOrdinal.ordinal)) {
                    newOrdinal = successorOrdinal
                }
            }
            if (newOrdinal !== ordinal) {
                groups[i] = withOrdinalGroup(groups[i], newOrdinal!!)
            }
        }
    }

    /** `NodeComparator`, with the index position for nodes it has no key for. */
    private
    fun compareNodes(a: IndexedNode, b: IndexedNode, positionA: Int, positionB: Int, pathAt: (Int) -> Path): Int {
        if (a.comparatorRank != b.comparatorRank) {
            return a.comparatorRank.compareTo(b.comparatorRank)
        }
        return when (a.comparatorRank) {
            NodeComparatorKey.LOCAL_TASK -> compareTaskPaths(a.label, b.label, pathAt(positionA), pathAt(positionB))
            NodeComparatorKey.TASK_IN_ANOTHER_BUILD -> pathAt(positionA).compareTo(pathAt(positionB))
            NodeComparatorKey.OTHER -> positionA.compareTo(positionB)
            else -> a.comparatorOrder.compareTo(b.comparatorOrder)
        }
    }

    /** `AbstractTask.compareTo`: by project depth, then project path, then task path. */
    private
    fun compareTaskPaths(a: String, b: String, pathA: Path, pathB: Path): Int {
        val projectA = pathA.parent ?: Path.ROOT
        val projectB = pathB.parent ?: Path.ROOT
        val depth = projectA.segmentCount().compareTo(projectB.segmentCount())
        if (depth != 0) {
            return depth
        }
        val project = projectA.compareTo(projectB)
        return if (project != 0) project else a.compareTo(b)
    }
}
