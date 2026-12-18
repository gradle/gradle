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
import java.util.LinkedList
import java.util.PriorityQueue


/**
 * Computes the node groups and the node order of a work graph from its edges, its entry nodes and the ordinal of each entry node,
 * the way the execution plan computes them for live nodes.
 *
 * - Ordinals: each task argument is an ordinal, and its entry nodes are added in argument order, as `DefaultExecutionPlan.doAddEntryNodes` does.
 *   An entry node takes the ordinal of its argument unless it has a lower one, and `discoverNodeRelationships` passes the ordinal of each node
 *   it visits to its hard successors the same way (`Node.maybeInheritOrdinalAsDependency`). A node visited for an earlier argument is not visited again.
 * - Finalizer groups: `DetermineExecutionPlanAction.updateFinalizerGroups`, over the finalizers that all arguments found.
 * - Order: `DetermineExecutionPlanAction.processNodeQueue`, a depth-first walk from the entry nodes in argument order. Then, in that order,
 *   `Node.maybeUpdateOrdinalGroup` takes the highest ordinal of the hard successors, and the ordinal nodes a node depends on come just before it,
 *   as `createOrdinalRelationshipsAndCollectNodes` schedules them.
 * - Ordinal nodes (see [OrdinalNodes]) keep the ordinal of their group, and no group or ordinal follows their edges, which the execution plan
 *   only adds after it computed the groups.
 *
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
    fun relink(index: WorkGraphIndex, entryOrdinals: Map<Int, Int> = emptyMap()): WorkGraphIndex =
        relinked(index, entryOrdinals).index

    /**
     * Like [relink], with the ordinal of each task node at the point where the execution plan classifies it as a producer or destroyer, see [OrdinalNodes].
     */
    fun relinked(index: WorkGraphIndex, entryOrdinals: Map<Int, Int>): Relinked {
        val graph = Graph(index, entryOrdinals)
        val walk = graph.walkOrder()
        val groups = graph.groups(walk)
        val order = graph.order(graph.withOrdinalNodes(walk))
        val toIndexed = IdentityHashMap<Group, IndexedGroup>()
        val nodes = order.map { i ->
            val node = graph.nodes[i]
            val successors = node.successors.toMutableList()
            if (SuccessorKind.SHOULD.ordinal < successors.size) {
                successors[SuccessorKind.SHOULD.ordinal] = graph.should[i].map { graph.nodes[it].id }.toIntArray()
            }
            node.withSuccessors(successors).withGroup(indexedGroupOf(groups.groups[i], graph, toIndexed))
        }
        val position = order.withIndex().associate { (k, i) -> graph.nodes[i].id to k }
        val entryNodeIds = index.entryNodeIds.filter { it in position }.sortedBy { position.getValue(it) }
        val classificationOrdinals = graph.nodes.indices.mapNotNull { i -> groups.classificationOrdinals[i]?.let { graph.nodes[i].id to it } }.toMap()
        return Relinked(WorkGraphIndex(index.ownerFiles, nodes, entryNodeIds, index.nextNodeId), classificationOrdinals)
    }

    class Relinked(
        val index: WorkGraphIndex,
        /** The ordinal of each task node right after `Node.maybeUpdateOrdinalGroup`, by node id; nodes without an ordinal are missing. */
        val classificationOrdinals: Map<Int, Int>
    )

    /**
     * Checks that relinking reproduces the groups and the order of a graph that the execution plan computed, and returns the differences.
     */
    fun differencesFromStoredGroups(index: WorkGraphIndex, entryOrdinals: Map<Int, Int> = emptyMap()): List<String> {
        val stored = describeGroups(index)
        val relinkedIndex = relink(index, entryOrdinals)
        val relinked = describeGroups(relinkedIndex)
        val differences = mutableListOf<String>()
        val storedOrder = index.nodes.map { it.label }
        val relinkedOrder = relinkedIndex.nodes.map { it.label }
        storedOrder.indices.firstOrNull { storedOrder[it] != relinkedOrder.getOrNull(it) }?.let {
            differences.add("order at position $it: stored '${storedOrder[it]}', relinked '${relinkedOrder.getOrNull(it)}'")
        }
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
    class Groups(val groups: Array<Group>, val classificationOrdinals: Array<Int?>)

    private
    class Graph(index: WorkGraphIndex, entryOrdinals: Map<Int, Int>) {
        val nodes: List<IndexedNode> = index.nodes
        private
        val positionOf = HashMap<Int, Int>(nodes.size * 2).apply { nodes.forEachIndexed { i, node -> put(node.id, i) } }

        /** Sorting compares each node many times, and parsing its path each time dominated a partial update. */
        private
        val paths = arrayOfNulls<Path>(nodes.size)

        private
        fun pathAt(position: Int): Path =
            paths[position] ?: Path.path(nodes[position].label).also { paths[position] = it }

        private
        val comparator = Comparator<Int> { a, b -> compareNodes(nodes[a], nodes[b], a, b, ::pathAt) }

        private
        val isOrdinalNode = BooleanArray(nodes.size) { OrdinalNodes.isOrdinalNode(nodes[it]) }

        private
        val allDependencies = successorsOf(SuccessorKind.DEPENDENCY)

        /** Dependencies without the edges to ordinal nodes, which the execution plan adds after it computed the groups. */
        val dependencies = List(nodes.size) { i -> if (isOrdinalNode[i]) emptyList() else allDependencies[i].filter { !isOrdinalNode[it] } }
        val should = successorsOf(SuccessorKind.SHOULD).map { it.toMutableList() }
        val must = successorsOf(SuccessorKind.MUST)
        val finalizing = successorsOf(SuccessorKind.FINALIZING)
        private
        val dependencyPredecessors = predecessorsOf(dependencies)
        private
        val finalizers = predecessorsOf(finalizing)

        /** The entry nodes in the order the execution plan adds them: by ordinal, then in `NodeComparator` order. */
        private
        val entryNodes: List<Pair<Int, Int>> = run {
            val fallbackOrdinal = index.entryNodeIds.firstNotNullOfOrNull { id -> (positionOf[id]?.let { nodes[it].group } as? IndexedGroup.Ordinal)?.ordinal } ?: 0
            index.entryNodeIds.mapNotNull { id -> positionOf[id]?.let { it to (entryOrdinals[id] ?: fallbackOrdinal) } }
                .sortedWith(compareBy<Pair<Int, Int>> { it.second }.thenComparator { a, b -> comparator.compare(a.first, b.first) })
        }

        private
        val ordinalGroups = HashMap<Int, OrdinalGroup>()

        private
        fun ordinalGroup(ordinal: Int) = ordinalGroups.getOrPut(ordinal) { OrdinalGroup(ordinal) }

        /** `TaskNode.getHardSuccessors`: finalized nodes, must-run-after, dependencies. */
        fun hardSuccessors(i: Int): Sequence<Int> =
            finalizing[i].asSequence() + must[i].asSequence() + dependencies[i].asSequence()

        private
        fun successorsOf(kind: SuccessorKind): List<List<Int>> =
            nodes.map { node ->
                if (kind.ordinal < node.successors.size) node.successorsOf(kind).asList().mapNotNull { positionOf[it] }.sortedWith(comparator) else emptyList()
            }

        private
        fun predecessorsOf(successors: List<List<Int>>): List<List<Int>> {
            val result = List(nodes.size) { mutableListOf<Int>() }
            successors.forEachIndexed { from, targets -> targets.forEach { result[it].add(from) } }
            return result.map { predecessors -> predecessors.distinct().sortedWith(comparator) }
        }

        /**
         * `DetermineExecutionPlanAction.processNodeQueue`: a depth-first walk from the entry nodes that adds a node after its successors,
         * and queues the finalizers of a node behind it. A should-run-after edge to a node on the walked path is dropped.
         */
        fun walkOrder(): List<Int> {
            val walked = walk()
            val placed = BooleanArray(nodes.size)
            walked?.forEach { placed[it] = true }
            // Nodes the walk did not reach, or all nodes after a cycle, keep the index order
            return (walked ?: emptyList()) + nodes.indices.filter { !placed[it] && !isOrdinalNode[it] }
        }

        private
        class Visit(val node: Int, val segment: Int)

        /**
         * Returns `null` when the walk meets a cycle that no walked should-run-after edge closes, where the execution plan fails.
         *
         * A cycle through a walked should-run-after edge drops that edge and rewinds the walk to the node the edge starts from,
         * as `restorePath`, `restoreQueue` and `restoreExecutionPlan` do.
         */
        @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "ReturnCount")
        private
        fun walk(): List<Int>? {
            val queue = LinkedList<Visit>()
            var segments = 0
            entryNodes.forEach { (node, _) -> queue.add(Visit(node, segments++)) }
            val visiting = HashMap<Int, MutableSet<Int>>()
            val isMapped = BooleanArray(nodes.size)
            val result = ArrayList<Int>(nodes.size)
            val path = ArrayDeque<Int>()
            val walkedShouldEdges = ArrayDeque<Pair<Int, Int>>()
            val resultSizeBeforeVisiting = HashMap<Int, Int>()
            fun isVisiting(node: Int, segment: Int) = visiting[node]?.contains(segment) == true
            fun forgetWalkedShouldEdgeTo(node: Int) {
                if (walkedShouldEdges.lastOrNull()?.second == node) {
                    walkedShouldEdges.removeLast()
                }
            }
            while (queue.isNotEmpty()) {
                val visit = queue.peekFirst()
                val node = visit.node
                if (isMapped[node]) {
                    queue.removeFirst()
                    visiting[node]?.remove(visit.segment)
                    forgetWalkedShouldEdgeTo(node)
                    continue
                }
                if (visiting.getOrPut(node) { HashSet() }.add(visit.segment)) {
                    path.lastOrNull()?.let { previous ->
                        if (node in should[previous]) {
                            walkedShouldEdges.addLast(previous to node)
                        }
                    }
                    should[node].removeIf { isVisiting(it, visit.segment) }
                    if (should[node].isNotEmpty()) {
                        resultSizeBeforeVisiting[node] = result.size
                    }
                    for (finalizer in finalizers[node]) {
                        addFinalizerToQueue(queue, Visit(finalizer, segments++))
                    }
                    val successors = (should[node].asSequence() + finalizing[node].asSequence() + must[node].asSequence() + dependencies[node].asSequence()).toList()
                    val buffer = ArrayList<Visit>()
                    for (successor in successors) {
                        if (isVisiting(successor, visit.segment)) {
                            val (from, to) = walkedShouldEdges.removeLastOrNull() ?: return null
                            should[from].remove(to)
                            queue.addAll(0, buffer)
                            buffer.clear()
                            do {
                                val removed = path.removeLast()
                            } while (removed != from)
                            while (true) {
                                val next = queue.peekFirst()
                                visiting[next.node]?.remove(next.segment)
                                if (next.node == from) {
                                    break
                                }
                                queue.removeFirst()
                            }
                            val size = resultSizeBeforeVisiting.getValue(from)
                            while (result.size > size) {
                                isMapped[result.removeAt(result.size - 1)] = false
                            }
                            break
                        }
                        buffer.add(Visit(successor, visit.segment))
                    }
                    queue.addAll(0, buffer)
                    path.addLast(node)
                } else {
                    queue.removeFirst()
                    forgetWalkedShouldEdgeTo(node)
                    visiting[node]?.remove(visit.segment)
                    path.removeLast()
                    isMapped[node] = true
                    result.add(node)
                }
            }
            return result
        }

        /** `DetermineExecutionPlanAction.addFinalizerToQueue`: behind the current node, or behind the last queued node it finalizes. */
        private
        fun addFinalizerToQueue(queue: LinkedList<Visit>, finalizer: Visit) {
            var insertPosition = 1
            for ((position, visit) in queue.withIndex()) {
                if (visit.node == finalizer.node) {
                    return
                }
                if (visit.node in finalizing[finalizer.node] && position > insertPosition) {
                    insertPosition = position
                }
            }
            queue.add(insertPosition, finalizer)
        }

        /** The node order with each ordinal node just before the first node that depends on it, see [WorkGraphRelink]. */
        fun withOrdinalNodes(order: List<Int>): List<Int> {
            val result = ArrayList<Int>(nodes.size)
            val isAdded = BooleanArray(nodes.size)
            fun addOrdinalNode(i: Int) {
                if (isAdded[i]) {
                    return
                }
                isAdded[i] = true
                allDependencies[i].filter { isOrdinalNode[it] }.forEach(::addOrdinalNode)
                result.add(i)
            }
            for (i in order) {
                allDependencies[i].filter { isOrdinalNode[it] }.forEach(::addOrdinalNode)
                result.add(i)
                isAdded[i] = true
            }
            nodes.indices.filter { isOrdinalNode[it] }.forEach(::addOrdinalNode)
            return result
        }

        /**
         * A topological order that follows [preferred] where it can; should-run-after edges are dropped where they close a cycle.
         */
        fun order(preferred: List<Int>): List<Int> {
            val n = nodes.size
            val rank = IntArray(n)
            preferred.forEachIndexed { k, i -> rank[i] = k }
            val predecessors = List(n) { mutableListOf<Int>() }
            val remaining = IntArray(n)
            fun successorsForOrder(i: Int) = (hardSuccessors(i) + allDependencies[i].asSequence() + should[i].asSequence()).distinct().filter { it != i }
            for (i in 0 until n) {
                successorsForOrder(i).forEach { successor ->
                    predecessors[successor].add(i)
                    remaining[i]++
                }
            }
            val ready = PriorityQueue<Int>(compareBy { rank[it] })
            (0 until n).filterTo(ready) { remaining[it] == 0 }
            val placed = BooleanArray(n)
            val result = ArrayList<Int>(n)
            while (result.size < n) {
                if (ready.isEmpty()) {
                    val (from, to) = shouldEdgeClosingACycle(placed)
                    should[from].remove(to)
                    if (to !in hardSuccessors(from) && to !in allDependencies[from]) {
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

        /** The groups, with [order] as the order in which the execution plan updates the ordinal of each node. */
        fun groups(order: List<Int>): Groups {
            val groups = Array<Group>(nodes.size) { DefaultGroup }
            val finalizerNodes = discoverOrdinals(groups)
            inheritFinalizerGroups(groups, finalizerNodes)
            val classificationOrdinals = arrayOfNulls<Int>(nodes.size)
            for (i in order) {
                updateOrdinalGroup(groups, i)
                classificationOrdinals[i] = asOrdinal(groups[i])?.ordinal
            }
            for (i in nodes.indices) {
                if (isOrdinalNode[i]) {
                    groups[i] = ordinalGroup(OrdinalNodes.ordinalOf(nodes[i]))
                }
            }
            return Groups(groups, classificationOrdinals)
        }

        /** `DefaultExecutionPlan.doAddEntryNodes` and `discoverNodeRelationships` for each ordinal in turn; returns the finalizers in the order they were found. */
        private
        fun discoverOrdinals(groups: Array<Group>): Set<Int> {
            fun inheritOrdinal(i: Int, candidate: OrdinalGroup?) {
                if (candidate == null || groups[i] === candidate) {
                    return
                }
                val current = asOrdinal(groups[i])
                if (current == null || candidate.ordinal < current.ordinal) {
                    groups[i] = reachableFrom(groups[i], candidate)
                }
            }

            val processed = BooleanArray(nodes.size)
            val finalizerNodes = LinkedHashSet<Int>()
            for ((ordinal, entries) in entryNodes.groupBy({ it.second }, { it.first }).toSortedMap()) {
                val queue = ArrayDeque<Int>()
                for (entry in entries) {
                    inheritOrdinal(entry, ordinalGroup(ordinal))
                    queue.addLast(entry)
                }
                val visiting = BooleanArray(nodes.size)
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
