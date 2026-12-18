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

import org.gradle.internal.serialize.codecs.core.IndexedGroup
import org.gradle.internal.serialize.codecs.core.IndexedNode
import org.gradle.internal.serialize.codecs.core.IndexedNodeKind
import org.gradle.internal.serialize.codecs.core.SuccessorKind
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex
import org.gradle.util.Path


/**
 * What the stored work graph says about the nodes of the projects to update.
 */
internal
class StoredProjectWork(
    val projectPaths: Set<String>,
    /** The paths of the projects' tasks that nodes of other projects depend on, directly or through a resolve artifact node. */
    val requiredTaskPaths: Set<String>,
    /** The task paths of the entry nodes of the stored graph. */
    val entryTaskPaths: List<String>,
    /** The paths of the projects' tasks that tasks of other projects must or should run after, but that were not scheduled. */
    val unscheduledOrderingTargets: Set<String> = emptySet(),
    /**
     * The ids of the nodes of other projects that each finalizer of the projects finalizes, by finalizer path.
     * The finalized tasks declare the relationship, so it holds as long as the finalizer exists.
     */
    val finalizedNodesOfOtherProjects: Map<String, IntArray> = emptyMap()
)


/**
 * What a patch of a graph with several task arguments needs to place the nodes in the ordinals of a full run.
 */
internal
class PatchOrdinals(
    /** The ordinal of each entry task of the patched graph, by task path. */
    val entryOrdinals: Map<String, Int>,
    val kindOf: (String) -> TaskKind,
    /** Unscheduled nodes for the ordinal nodes that the stored graph does not have. */
    val newOrdinalNodes: List<IndexedNode>
)


internal
sealed class Analysis {
    class Possible(val work: StoredProjectWork) : Analysis()
    class NotPossible(val reason: String) : Analysis()
}


internal
object WorkGraphPatch {

    /**
     * Checks that the stored nodes of [projectPaths] can be replaced without changing the nodes of other projects.
     * The edges of the stored nodes to other projects are not checked: the new nodes have their own.
     */
    @Suppress("CyclomaticComplexMethod", "ReturnCount")
    fun analyze(index: WorkGraphIndex, projectPaths: Set<String>): Analysis {
        val nodesById = index.nodes.associateBy { it.id }
        if (index.nodes.any { it.kind == IndexedNodeKind.TASK_IN_ANOTHER_BUILD }) {
            return notPossible("the work graph contains tasks of other builds")
        }
        val projectNodes = index.nodes.filter { it.ownerProject in projectPaths }
        projectPaths.firstOrNull { path -> projectNodes.none { it.ownerProject == path } }?.let {
            return notPossible("project '$it' had no work in the stored work graph")
        }
        val projectIds = projectNodes.mapTo(HashSet()) { it.id }
        val requiredTaskPaths = LinkedHashSet<String>()
        val finalizedNodesOfOtherProjects = LinkedHashMap<String, IntArray>()
        for (node in projectNodes) {
            if (SuccessorKind.FINALIZING.ordinal >= node.successors.size) {
                continue
            }
            val finalized = node.successorsOf(SuccessorKind.FINALIZING).filter { it !in projectIds }
            if (finalized.isNotEmpty()) {
                // Scheduling the projects alone does not schedule the finalized tasks, so the finalizer is scheduled on its own
                requiredTaskPaths.add(node.label)
                finalizedNodesOfOtherProjects[node.label] = finalized.toIntArray()
            }
        }

        for (node in index.nodes) {
            if (node.id in projectIds) {
                continue
            }
            for (kind in SuccessorKind.entries) {
                if (kind.ordinal >= node.successors.size) {
                    continue
                }
                for (successorId in node.successorsOf(kind)) {
                    if (successorId !in projectIds) {
                        continue
                    }
                    val successor = nodesById.getValue(successorId)
                    when (kind) {
                        SuccessorKind.FINALIZING ->
                            // Only scheduling would tell whether the edited task still declares the finalizer
                            return notPossible("node '${node.label}' of another project finalizes '${successor.label}'")
                        SuccessorKind.DEPENDENCY, SuccessorKind.LIFECYCLE -> {
                            val targets = requiredTasksThrough(successor, nodesById)
                                ?: return notPossible("node '${node.label}' depends on '${successor.label}', which cannot be matched to a task")
                            requiredTaskPaths.addAll(targets)
                        }

                        SuccessorKind.SHOULD, SuccessorKind.MUST ->
                            if (successor.kind != IndexedNodeKind.TASK) {
                                return notPossible("node '${node.label}' must run after '${successor.label}', which is not a task")
                            }
                    }
                }
            }
        }

        val entryTaskPaths = index.entryNodeIds.map { id ->
            val entryNode = nodesById.getValue(id)
            if (entryNode.kind != IndexedNodeKind.TASK) {
                return notPossible("entry node '${entryNode.label}' is not a task")
            }
            entryNode.label
        }
        val unscheduledOrderingTargets = index.nodes
            .filter { it.id !in projectIds }
            .flatMap { it.unscheduledOrderingTargets }
            .filterTo(HashSet()) { Path.path(it).parent?.asString() in projectPaths }
        return Analysis.Possible(
            StoredProjectWork(projectPaths, requiredTaskPaths, entryTaskPaths, unscheduledOrderingTargets, finalizedNodesOfOtherProjects)
        )
    }

    /**
     * Replaces the stored nodes of the projects by [newNodes], keeping the nodes of all other projects, and relinks the graph.
     *
     * Edges from other projects to tasks of the projects are matched by task path. Edges to resolve artifact nodes are replaced
     * by edges to the tasks the resolve node depended on. Must-run-after and should-run-after edges to tasks that are no longer
     * scheduled are dropped. Finalizer edges from the projects to other projects come from the stored graph.
     * [newNodes] may depend on kept nodes. Kept and new nodes that the entry nodes no longer reach are removed, see [withoutUnreachableNodes].
     * Groups and order are recomputed by [WorkGraphRelink], with the new nodes where the old nodes of the projects were.
     * With [ordinals], the ordinal nodes and the edges to them are recomputed by [OrdinalNodes] for the new groups.
     *
     * @throws org.gradle.api.CircularReferenceException when the patched graph has a cycle
     */
    fun patch(
        index: WorkGraphIndex,
        work: StoredProjectWork,
        newNodes: List<IndexedNode>,
        newEntryNodeIds: List<Int>,
        nextNodeId: Int,
        ordinals: PatchOrdinals? = null
    ): WorkGraphIndex {
        val storedOrdinalNodes = index.nodes.filter(OrdinalNodes::isOrdinalNode)
        return patchWithoutOrdinalNodes(OrdinalNodes.withoutOrdinalNodes(index), work, newNodes, newEntryNodeIds, nextNodeId, ordinals, storedOrdinalNodes)
    }

    @Suppress("LongParameterList")
    private
    fun patchWithoutOrdinalNodes(
        index: WorkGraphIndex,
        work: StoredProjectWork,
        newNodes: List<IndexedNode>,
        newEntryNodeIds: List<Int>,
        nextNodeId: Int,
        ordinals: PatchOrdinals?,
        storedOrdinalNodes: List<IndexedNode>
    ): WorkGraphIndex {
        val nodesById = index.nodes.associateBy { it.id }
        val oldProjectIds = index.nodes.filter { it.ownerProject in work.projectPaths }.mapTo(HashSet()) { it.id }
        val newIdByTaskPath = newNodes.filter { it.kind == IndexedNodeKind.TASK }.associate { it.label to it.id }

        val otherNodes = index.nodes.filter { it.id !in oldProjectIds }.map { node ->
            val droppedOrderingTargets = mutableListOf<String>()
            val successors = node.successors.mapIndexed { kindIndex, successorIds ->
                retarget(SuccessorKind.entries[kindIndex], successorIds, oldProjectIds, nodesById, newIdByTaskPath, droppedOrderingTargets)
            }
            node.withSuccessors(successors, (node.unscheduledOrderingTargets + droppedOrderingTargets).distinct())
        }

        val projectOwnerFiles = newNodes.map { it.ownerFile }.distinct()
        val oldProjectOwnerFiles = index.nodes.filter { it.id in oldProjectIds }.map { it.ownerFile }.toSet()
        val ownerFiles = index.ownerFiles.filter { it !in oldProjectOwnerFiles } + projectOwnerFiles

        val entryNodeIds = entryNodeIdsOf(index.entryNodeIds, oldProjectIds, nodesById, newEntryNodeIds, newNodes.associateBy { it.id })

        val newNodesWithFinalizedNodes = newNodes.map { node ->
            val finalized = work.finalizedNodesOfOtherProjects[node.label]
            if (finalized == null) {
                node
            } else {
                val successors = node.successors.toMutableList()
                successors[SuccessorKind.FINALIZING.ordinal] = (successors[SuccessorKind.FINALIZING.ordinal] + finalized).distinct().toIntArray()
                node.withSuccessors(successors)
            }
        }
        val otherNodesById = otherNodes.associateBy { it.id }
        val nodes = ArrayList<IndexedNode>(newNodes.size + otherNodes.size)
        var isNewNodesAdded = false
        for (node in index.nodes) {
            if (node.id !in oldProjectIds) {
                nodes.add(otherNodesById.getValue(node.id))
            } else if (!isNewNodesAdded) {
                nodes.addAll(newNodesWithFinalizedNodes)
                isNewNodesAdded = true
            }
        }
        // New nodes scheduled only because the old graph required their tasks may no longer be needed either
        val newNodeIds = newNodesWithFinalizedNodes.mapTo(HashSet()) { it.id }
        val candidates = keptNodesReachedFrom(index.nodes.filter { it.id in oldProjectIds }, oldProjectIds, nodesById) +
            keptNodesReachedFrom(newNodesWithFinalizedNodes, newNodeIds, nodes.associateBy { it.id }) +
            newNodeIds
        val pruned = withoutUnreachableNodes(WorkGraphIndex(ownerFiles, nodes, entryNodeIds, nextNodeId), candidates)
        if (ordinals == null) {
            return WorkGraphRelink.relink(pruned)
        }
        val labels = pruned.nodes.associate { it.id to it.label }
        val entryOrdinals = pruned.entryNodeIds.associateWith { id ->
            checkNotNull(ordinals.entryOrdinals[labels.getValue(id)]) { "Incremental configuration has no ordinal for entry task '${labels.getValue(id)}'." }
        }
        val classificationOrdinals = WorkGraphRelink.relinked(pruned, entryOrdinals).classificationOrdinals
        val available = (ordinals.newOrdinalNodes + storedOrdinalNodes).associateBy(OrdinalNodes::keyOf)
        return WorkGraphRelink.relink(OrdinalNodes.withOrdinalNodes(pruned, classificationOrdinals, ordinals.kindOf, available), entryOrdinals)
    }

    /**
     * The nodes other than [excludedIds] that [startNodes] reach, with the finalizers of these nodes and what they reach.
     */
    private
    fun keptNodesReachedFrom(startNodes: List<IndexedNode>, excludedIds: Set<Int>, nodesById: Map<Int, IndexedNode>): Set<Int> {
        val finalizersOf = HashMap<Int, MutableList<Int>>()
        for (node in nodesById.values) {
            for (finalized in node.successorsOrEmpty(SuccessorKind.FINALIZING)) {
                finalizersOf.getOrPut(finalized) { mutableListOf() }.add(node.id)
            }
        }
        val reached = HashSet<Int>()
        val queue = ArrayDeque<Int>()
        startNodes.forEach { node -> REACHING_KINDS.forEach { queue.addAll(node.successorsOrEmpty(it).asList()) } }
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (id in excludedIds || !reached.add(id)) {
                continue
            }
            val node = nodesById.getValue(id)
            REACHING_KINDS.forEach { queue.addAll(node.successorsOrEmpty(it).asList()) }
            finalizersOf[id]?.let(queue::addAll)
        }
        return reached
    }

    /**
     * Removes the [candidates] that the entry nodes no longer reach through dependencies and finalizers, and the edges to them.
     * A finalizer is reached when a node it finalizes is reached.
     */
    fun withoutUnreachableNodes(index: WorkGraphIndex, candidates: Set<Int>): WorkGraphIndex {
        if (candidates.isEmpty()) {
            return index
        }
        val nodesById = index.nodes.associateBy { it.id }
        val finalizersOf = HashMap<Int, MutableList<Int>>()
        for (node in index.nodes) {
            for (finalized in node.successorsOrEmpty(SuccessorKind.FINALIZING)) {
                finalizersOf.getOrPut(finalized) { mutableListOf() }.add(node.id)
            }
        }
        val reached = HashSet<Int>()
        val queue = ArrayDeque(index.entryNodeIds)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (reached.add(id)) {
                val node = nodesById.getValue(id)
                REACHING_KINDS.forEach { queue.addAll(node.successorsOrEmpty(it).asList()) }
                finalizersOf[id]?.let(queue::addAll)
            }
        }
        val removed = candidates.filterTo(HashSet()) { it !in reached }
        if (removed.isEmpty()) {
            return index
        }
        val nodes = index.nodes.filter { it.id !in removed }.map { node ->
            val droppedOrderingTargets = mutableListOf<String>()
            val successors = node.successors.mapIndexed { kindIndex, ids ->
                if (ids.none { it in removed }) {
                    ids
                } else {
                    val kind = SuccessorKind.entries[kindIndex]
                    if (kind == SuccessorKind.SHOULD || kind == SuccessorKind.MUST) {
                        ids.filter { it in removed }.map(nodesById::getValue).filter { it.kind == IndexedNodeKind.TASK }.mapTo(droppedOrderingTargets) { it.label }
                    }
                    ids.filter { it !in removed }.toIntArray()
                }
            }
            if (successors.withIndex().all { (i, ids) -> ids === node.successors[i] }) node
            else node.withSuccessors(successors, (node.unscheduledOrderingTargets + droppedOrderingTargets).distinct())
        }
        val ownerFiles = index.ownerFiles.filter { file -> nodes.any { it.ownerFile == file } }
        return WorkGraphIndex(ownerFiles, nodes, index.entryNodeIds, index.nextNodeId)
    }

    private
    val REACHING_KINDS = listOf(SuccessorKind.DEPENDENCY, SuccessorKind.LIFECYCLE)

    private
    fun IndexedNode.successorsOrEmpty(kind: SuccessorKind): IntArray =
        if (kind.ordinal < successors.size) successorsOf(kind) else IntArray(0)

    /**
     * A new entry node takes the place of the old entry node with the same label. Other new entry nodes follow the last entry node of their project,
     * or take the place of the first old entry node.
     */
    private
    fun entryNodeIdsOf(
        oldEntryNodeIds: List<Int>,
        oldProjectIds: Set<Int>,
        nodesById: Map<Int, IndexedNode>,
        newEntryNodeIds: List<Int>,
        newNodesById: Map<Int, IndexedNode>
    ): List<Int> {
        val newEntryByLabel = newEntryNodeIds.associateBy { newNodesById.getValue(it).label }
        val result = mutableListOf<Int>()
        var firstOldEntryIndex = -1
        for (id in oldEntryNodeIds) {
            if (id !in oldProjectIds) {
                result.add(id)
            } else {
                if (firstOldEntryIndex < 0) {
                    firstOldEntryIndex = result.size
                }
                newEntryByLabel[nodesById.getValue(id).label]?.takeIf { it !in result }?.let(result::add)
            }
        }
        val labelOf = { id: Int -> (newNodesById[id] ?: nodesById.getValue(id)).label }
        for (id in newEntryNodeIds.filter { it !in result }) {
            val project = Path.path(labelOf(id)).parent
            val lastOfProject = result.indexOfLast { Path.path(labelOf(it)).parent == project }
            val position = when {
                lastOfProject >= 0 -> lastOfProject + 1
                firstOldEntryIndex >= 0 -> firstOldEntryIndex
                else -> result.size
            }
            result.add(position, id)
            if (firstOldEntryIndex >= position) {
                firstOldEntryIndex++
            }
        }
        return result
    }

    private
    fun retarget(
        kind: SuccessorKind,
        successorIds: IntArray,
        oldProjectIds: Set<Int>,
        nodesById: Map<Int, IndexedNode>,
        newIdByTaskPath: Map<String, Int>,
        droppedOrderingTargets: MutableList<String>
    ): IntArray {
        val result = LinkedHashSet<Int>()
        for (id in successorIds) {
            if (id !in oldProjectIds) {
                result.add(id)
                continue
            }
            val successor = nodesById.getValue(id)
            when (kind) {
                SuccessorKind.DEPENDENCY, SuccessorKind.LIFECYCLE ->
                    requiredTasksThrough(successor, nodesById)!!.forEach { taskPath ->
                        result.add(requireNotNull(newIdByTaskPath[taskPath]) { "Task '$taskPath' is not scheduled." })
                    }

                SuccessorKind.SHOULD, SuccessorKind.MUST ->
                    when (val newId = newIdByTaskPath[successor.label]) {
                        null -> droppedOrderingTargets.add(successor.label)
                        else -> result.add(newId)
                    }

                SuccessorKind.FINALIZING -> error("Cannot retarget finalizer edge to '${successor.label}'.")
            }
        }
        return result.toIntArray()
    }

    /**
     * The tasks that an edge to [node] stands for, or `null` when it does not stand for tasks only.
     */
    private
    fun requiredTasksThrough(node: IndexedNode, nodesById: Map<Int, IndexedNode>): Set<String>? =
        when (node.kind) {
            IndexedNodeKind.TASK -> setOf(node.label)
            IndexedNodeKind.RESOLVE_ARTIFACT -> {
                val result = LinkedHashSet<String>()
                for (id in node.successorsOf(SuccessorKind.DEPENDENCY)) {
                    result.addAll(requiredTasksThrough(nodesById.getValue(id), nodesById) ?: return null)
                }
                result
            }

            else -> null
        }

    fun hasSingleOrdinal(group: IndexedGroup): Boolean {
        var isSingle = true
        group.visit {
            when (it) {
                is IndexedGroup.Ordinal -> if (it.ordinal != 0) isSingle = false
                is IndexedGroup.Finalizer -> if (it.ordinal != null && it.ordinal != 0) isSingle = false
                else -> {}
            }
        }
        return isSingle
    }

    private
    fun notPossible(reason: String) = Analysis.NotPossible(reason)
}
