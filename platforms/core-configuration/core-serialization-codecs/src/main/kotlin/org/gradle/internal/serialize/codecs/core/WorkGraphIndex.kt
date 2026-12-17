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

package org.gradle.internal.serialize.codecs.core

import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import java.util.IdentityHashMap


/**
 * The structure of a stored work graph as plain data: node ids, owners, edges, groups and entry nodes.
 *
 * The nodes themselves live in one state file per owner. The index can be read, changed and written
 * without any live [org.gradle.execution.plan.Node]. Node ids do not need to form a dense range.
 */
class WorkGraphIndex(
    /** The paths of the node state files, see [NodeOwner]. */
    val ownerFiles: List<String>,
    /** All scheduled nodes, in the order they were scheduled. */
    val nodes: List<IndexedNode>,
    val entryNodeIds: List<Int>,
    /** The first id that is not used by any node of this graph, including prepare nodes. */
    val nextNodeId: Int
) {
    val baseNodeId: Int
        get() = nodes.minOf { node -> if (node.prepareNodeId >= 0) minOf(node.id, node.prepareNodeId) else node.id }
}


enum class IndexedNodeKind {
    TASK, TASK_IN_ANOTHER_BUILD, RESOLVE_ARTIFACT, OTHER
}


class IndexedNode(
    val id: Int,
    val kind: IndexedNodeKind,
    /** The task identity path for task nodes, a description for other nodes. */
    val label: String,
    /** The path of the state file that holds this node. */
    val ownerFile: String,
    /** The identity path of the owning project, or `null` if no project owns the node. */
    val ownerProject: String?,
    /** The id of the prepare node of a local task, or -1. */
    val prepareNodeId: Int,
    /** Successor ids by [SuccessorKind]; only task nodes have successors other than [SuccessorKind.DEPENDENCY]. */
    val successors: List<IntArray>,
    val group: IndexedGroup,
    /** The id of the target node of a task in another build, or -1. */
    val targetNodeId: Int,
    /**
     * The paths of the tasks this task must or should run after that were not scheduled.
     * The graph has no edge for them, so scheduling one of them later would lose the order.
     */
    val unscheduledOrderingTargets: List<String> = emptyList(),
    /** The rank of the node's type in [org.gradle.execution.plan.NodeComparator], see [NodeComparatorKey]. */
    val comparatorRank: Int = NodeComparatorKey.OTHER,
    /** For nodes that [org.gradle.execution.plan.NodeComparator] does not order by task path: the value it compares. */
    val comparatorOrder: Int = 0
) {
    fun successorsOf(kind: SuccessorKind): IntArray =
        successors[kind.ordinal]

    fun withSuccessors(successors: List<IntArray>, unscheduledOrderingTargets: List<String> = this.unscheduledOrderingTargets) =
        copy(successors = successors, unscheduledOrderingTargets = unscheduledOrderingTargets)

    fun withOwnerFile(ownerFile: String) =
        copy(ownerFile = ownerFile)

    fun withGroup(group: IndexedGroup) =
        copy(group = group)

    private
    fun copy(
        ownerFile: String = this.ownerFile,
        successors: List<IntArray> = this.successors,
        group: IndexedGroup = this.group,
        unscheduledOrderingTargets: List<String> = this.unscheduledOrderingTargets
    ) = IndexedNode(
        id, kind, label, ownerFile, ownerProject, prepareNodeId, successors, group, targetNodeId, unscheduledOrderingTargets, comparatorRank, comparatorOrder
    )
}


/**
 * The ranks of node types in [org.gradle.execution.plan.NodeComparator], which orders the successor and predecessor sets of nodes.
 */
object NodeComparatorKey {
    const val ORDINAL = 0
    const val RESOLVE_MUTATIONS = 1
    const val CREATION_ORDERED = 2
    const val LOCAL_TASK = 3
    const val ACTION = 4
    const val TASK_IN_ANOTHER_BUILD = 5
    const val OTHER = 6
}


/**
 * The order of the constants matches the order in which [WorkNodeCodec] restores the successors.
 */
enum class SuccessorKind {
    DEPENDENCY, SHOULD, MUST, FINALIZING, LIFECYCLE
}


/**
 * Mirrors [org.gradle.execution.plan.NodeGroup]. Instances keep the identity of the live groups:
 * two nodes share a group exactly when they share an [IndexedGroup] instance.
 */
sealed class IndexedGroup {
    class Ordinal(val ordinal: Int) : IndexedGroup()
    class Finalizer(val finalizerNodeId: Int, val delegate: IndexedGroup, val ordinal: Int?) : IndexedGroup()
    class Composite(val isReachableFromEntryPoint: Boolean, val ordinalGroup: IndexedGroup, val finalizerGroups: List<IndexedGroup>) : IndexedGroup()
    object Default : IndexedGroup()

    fun visit(visitor: (IndexedGroup) -> Unit) {
        visitor(this)
        when (this) {
            is Finalizer -> delegate.visit(visitor)
            is Composite -> {
                ordinalGroup.visit(visitor)
                finalizerGroups.forEach { it.visit(visitor) }
            }

            else -> {}
        }
    }
}


object WorkGraphIndexSerializer {

    fun Encoder.writeWorkGraphIndex(index: WorkGraphIndex) {
        writeSmallInt(index.ownerFiles.size)
        index.ownerFiles.forEach(::writeString)
        writeSmallInt(index.nextNodeId)
        writeSmallInt(index.entryNodeIds.size)
        index.entryNodeIds.forEach(::writeSmallInt)
        val groupIds = IdentityHashMap<IndexedGroup, Int>()
        writeSmallInt(index.nodes.size)
        for (node in index.nodes) {
            writeSmallInt(node.id)
            writeSmallInt(node.kind.ordinal)
            writeString(node.label)
            writeString(node.ownerFile)
            writeNullableString(node.ownerProject)
            writeInt(node.prepareNodeId)
            writeInt(node.targetNodeId)
            writeSmallInt(node.successors.size)
            for (successors in node.successors) {
                writeSmallInt(successors.size)
                successors.forEach(::writeSmallInt)
            }
            writeGroup(node.group, groupIds)
            writeSmallInt(node.unscheduledOrderingTargets.size)
            node.unscheduledOrderingTargets.forEach(::writeString)
            writeSmallInt(node.comparatorRank)
            writeInt(node.comparatorOrder)
        }
    }

    fun Decoder.readWorkGraphIndex(): WorkGraphIndex {
        val ownerFiles = List(readSmallInt()) { readString() }
        val nextNodeId = readSmallInt()
        val entryNodeIds = List(readSmallInt()) { readSmallInt() }
        val groups = mutableListOf<IndexedGroup>()
        val nodes = List(readSmallInt()) {
            val id = readSmallInt()
            val kind = IndexedNodeKind.entries[readSmallInt()]
            val label = readString()
            val ownerFile = readString()
            val ownerProject = readNullableString()
            val prepareNodeId = readInt()
            val targetNodeId = readInt()
            val successors = List(readSmallInt()) { IntArray(readSmallInt()) { readSmallInt() } }
            val group = readGroup(groups)
            val unscheduledOrderingTargets = List(readSmallInt()) { readString() }
            val comparatorRank = readSmallInt()
            val comparatorOrder = readInt()
            IndexedNode(
                id, kind, label, ownerFile, ownerProject, prepareNodeId, successors, group, targetNodeId, unscheduledOrderingTargets, comparatorRank, comparatorOrder
            )
        }
        return WorkGraphIndex(ownerFiles, nodes, entryNodeIds, nextNodeId)
    }

    private
    fun Encoder.writeGroup(group: IndexedGroup, groupIds: IdentityHashMap<IndexedGroup, Int>) {
        val id = groupIds[group]
        if (id != null) {
            writeSmallInt(id)
            return
        }
        writeSmallInt(-1)
        when (group) {
            is IndexedGroup.Ordinal -> {
                writeSmallInt(0)
                writeSmallInt(group.ordinal)
            }

            is IndexedGroup.Finalizer -> {
                writeSmallInt(1)
                writeSmallInt(group.finalizerNodeId)
                writeGroup(group.delegate, groupIds)
                writeBoolean(group.ordinal != null)
                group.ordinal?.let(::writeSmallInt)
            }

            is IndexedGroup.Composite -> {
                writeSmallInt(2)
                writeBoolean(group.isReachableFromEntryPoint)
                writeGroup(group.ordinalGroup, groupIds)
                writeSmallInt(group.finalizerGroups.size)
                group.finalizerGroups.forEach { writeGroup(it, groupIds) }
            }

            IndexedGroup.Default -> writeSmallInt(3)
        }
        // Children first, so ids follow the order in which the reader completes groups
        groupIds[group] = groupIds.size
    }

    private
    fun Decoder.readGroup(groups: MutableList<IndexedGroup>): IndexedGroup {
        val id = readSmallInt()
        if (id >= 0) {
            return groups[id]
        }
        val group = when (readSmallInt()) {
            0 -> IndexedGroup.Ordinal(readSmallInt())
            1 -> {
                val finalizerNodeId = readSmallInt()
                val delegate = readGroup(groups)
                val ordinal = if (readBoolean()) readSmallInt() else null
                IndexedGroup.Finalizer(finalizerNodeId, delegate, ordinal)
            }

            2 -> {
                val isReachable = readBoolean()
                val ordinalGroup = readGroup(groups)
                val finalizerGroups = List(readSmallInt()) { readGroup(groups) }
                IndexedGroup.Composite(isReachable, ordinalGroup, finalizerGroups)
            }

            3 -> IndexedGroup.Default
            else -> error("Unexpected node group in work graph index")
        }
        groups.add(group)
        return group
    }
}
