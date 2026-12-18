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

import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.tasks.TaskDestroyablesInternal
import org.gradle.api.internal.tasks.TaskLocalStateInternal
import org.gradle.execution.plan.LocalTaskNode
import org.gradle.execution.plan.OrdinalGroupFactory
import org.gradle.execution.plan.OrdinalNode
import org.gradle.internal.properties.OutputFilePropertyType
import org.gradle.internal.properties.PropertyValue
import org.gradle.internal.properties.PropertyVisitor
import org.gradle.internal.properties.bean.PropertyWalker
import org.gradle.internal.reflect.validation.TypeValidationContext
import org.gradle.internal.serialize.codecs.core.IndexedNode
import org.gradle.internal.serialize.codecs.core.IndexedNodeKind
import org.gradle.internal.serialize.codecs.core.NodeComparatorKey
import org.gradle.internal.serialize.codecs.core.SuccessorKind
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex


/** What `DetermineExecutionPlanAction.classifyTask` makes of a task. */
internal
enum class TaskKind {
    PRODUCER, DESTROYER, NEITHER
}


/**
 * The destroyer and producer location nodes of each ordinal, which order the destroyers and producers of different task arguments.
 *
 * Follows `DetermineExecutionPlanAction.createOrdinalRelationships`, `OrdinalNodeAccess` and `OrdinalGroup`:
 * - A task with ordinal `k` at its turn in the node order (see [WorkGraphRelink.Relinked.classificationOrdinals]) is classified.
 *   A destroyer adds its prepare node to the destroyer locations of `k` and, for `k > 0`, depends on the producer locations of `k - 1`.
 *   A producer adds its prepare node to the producer locations of `k` and, for `k > 0`, depends on the destroyer locations of `k - 1`.
 * - The locations of `k > 0` depend on the locations of the same type of `k - 1`.
 * - Only the locations that a task depends on are scheduled, with the locations they depend on.
 */
internal
object OrdinalNodes {

    data class Key(val isDestroyer: Boolean, val ordinal: Int) {
        val previous: Key?
            get() = if (ordinal > 0) Key(isDestroyer, ordinal - 1) else null

        override fun toString() = "${if (isDestroyer) "destroyer" else "producer"} locations for task group $ordinal"
    }

    fun isOrdinalNode(node: IndexedNode) = node.comparatorRank == NodeComparatorKey.ORDINAL

    /** The comparator order of an ordinal node is `2 * ordinal + type`, with the destroyer type first. */
    fun ordinalOf(node: IndexedNode) = node.comparatorOrder / 2

    fun keyOf(node: IndexedNode) = Key(node.comparatorOrder % 2 == OrdinalNode.Type.DESTROYER.ordinal, ordinalOf(node))

    /** The graph without its ordinal nodes and the edges to them. */
    fun withoutOrdinalNodes(index: WorkGraphIndex): WorkGraphIndex {
        val ordinalIds = index.nodes.filter(::isOrdinalNode).mapTo(HashSet()) { it.id }
        if (ordinalIds.isEmpty()) {
            return index
        }
        val nodes = index.nodes.filter { it.id !in ordinalIds }.map { node -> withoutDependencies(node, ordinalIds) }
        return WorkGraphIndex(index.ownerFiles, nodes, index.entryNodeIds, index.nextNodeId)
    }

    private
    fun withoutDependencies(node: IndexedNode, ids: Set<Int>): IndexedNode {
        val dependencies = node.successorsOf(SuccessorKind.DEPENDENCY)
        if (dependencies.none { it in ids }) {
            return node
        }
        val successors = node.successors.toMutableList()
        successors[SuccessorKind.DEPENDENCY.ordinal] = dependencies.filter { it !in ids }.toIntArray()
        return node.withSuccessors(successors)
    }

    /**
     * Adds the ordinal nodes and the edges to them to a graph without ordinal nodes.
     * [available] has a node for each ordinal node the result may need; [ownerFileOf] gives the files to list for the nodes it uses.
     */
    fun withOrdinalNodes(index: WorkGraphIndex, classificationOrdinals: Map<Int, Int>, kindOf: (String) -> TaskKind, available: Map<Key, IndexedNode>): WorkGraphIndex {
        val scheduled = LinkedHashSet<Key>()
        fun schedule(key: Key) {
            if (scheduled.add(key)) {
                key.previous?.let(::schedule)
            }
        }

        val members = HashMap<Key, MutableList<Int>>()
        val edges = HashMap<Int, Key>()
        for (node in index.nodes) {
            val ordinal = classificationOrdinals[node.id]?.takeIf { node.kind == IndexedNodeKind.TASK }
            val kind = ordinal?.let { kindOf(node.label) }
            if (ordinal == null || kind == null || kind == TaskKind.NEITHER) {
                continue
            }
            val isDestroyer = kind == TaskKind.DESTROYER
            members.getOrPut(Key(isDestroyer, ordinal)) { mutableListOf() }.add(node.prepareNodeId)
            if (ordinal > 0) {
                val target = Key(!isDestroyer, ordinal - 1)
                schedule(target)
                edges[node.id] = target
            }
        }
        val nodeOf = scheduled.associateWith { key -> checkNotNull(available[key]) { "Incremental configuration has no node for the $key." } }
        val ordinalNodes = scheduled.map { key ->
            val dependencies = listOfNotNull(key.previous?.let { nodeOf.getValue(it).id }) + members[key].orEmpty()
            val node = nodeOf.getValue(key)
            node.withSuccessors(node.successors.toMutableList().apply { set(SuccessorKind.DEPENDENCY.ordinal, dependencies.toIntArray()) })
        }
        val nodes = index.nodes.map { node ->
            val target = edges[node.id] ?: return@map node
            val successors = node.successors.toMutableList()
            successors[SuccessorKind.DEPENDENCY.ordinal] = intArrayOf(nodeOf.getValue(target).id) + successors[SuccessorKind.DEPENDENCY.ordinal]
            node.withSuccessors(successors)
        }
        val ownerFiles = (index.ownerFiles + ordinalNodes.map { it.ownerFile }).distinct()
        return WorkGraphIndex(ownerFiles, nodes + ordinalNodes, index.entryNodeIds, index.nextNodeId)
    }

    /**
     * Checks that [withOrdinalNodes] reproduces the ordinal nodes and edges of a graph that the execution plan computed, and returns the differences.
     */
    fun differencesFromStored(index: WorkGraphIndex, classificationOrdinals: Map<Int, Int>, kindOf: (String) -> TaskKind): List<String> {
        val available = index.nodes.filter(::isOrdinalNode).associateBy(::keyOf)
        val recomputed = try {
            withOrdinalNodes(withoutOrdinalNodes(index), classificationOrdinals, kindOf, available)
        } catch (e: IllegalStateException) {
            return listOf(e.message.orEmpty())
        }
        val stored = describe(index)
        val relinked = describe(recomputed)
        return (stored.keys + relinked.keys).filter { stored[it] != relinked[it] }.map { "'$it': stored ${stored[it]}, recomputed ${relinked[it]}" }
    }

    /** The ordinal edges of each task and the dependencies of each ordinal node, by label, with prepare nodes named after their task. */
    private
    fun describe(index: WorkGraphIndex): Map<String, Set<String>> {
        val labels = index.nodes.associate { it.id to it.label } + index.nodes.filter { it.prepareNodeId >= 0 }.associate { it.prepareNodeId to "prepare ${it.label}" }
        val ordinalIds = index.nodes.filter(::isOrdinalNode).mapTo(HashSet()) { it.id }
        val result = sortedMapOf<String, Set<String>>()
        for (node in index.nodes) {
            val dependencies = node.successorsOf(SuccessorKind.DEPENDENCY)
            if (node.id in ordinalIds) {
                result[node.label] = dependencies.mapTo(sortedSetOf()) { labels[it] ?: "unknown node $it" }
            } else if (dependencies.any { it in ordinalIds }) {
                result[node.label] = dependencies.filter { it in ordinalIds }.mapTo(sortedSetOf()) { labels.getValue(it) }
            }
        }
        return result
    }

    /**
     * What the execution plan classified each scheduled task as: the members of the location nodes of [ordinalGroups],
     * and, for tasks that are no member, [classify].
     */
    fun kindsOf(tasks: List<LocalTaskNode>, ordinalGroups: OrdinalGroupFactory): Map<LocalTaskNode, TaskKind> {
        val taskOfPrepareNode = tasks.associateBy { it.prepareNode }
        val kinds = HashMap<LocalTaskNode, TaskKind>()
        for (group in ordinalGroups.allGroups.toList()) {
            for ((type, kind) in listOf(OrdinalNode.Type.DESTROYER to TaskKind.DESTROYER, OrdinalNode.Type.PRODUCER to TaskKind.PRODUCER)) {
                group.locationsNode(type).dependencySuccessors.forEach { prepareNode ->
                    taskOfPrepareNode[prepareNode]?.let { kinds.putIfAbsent(it, kind) }
                }
            }
        }
        tasks.filter { it !in kinds }.forEach { kinds[it] = classify(it.task) }
        return kinds
    }

    /** `DetermineExecutionPlanAction.classifyTask`. */
    fun classify(task: TaskInternal): TaskKind {
        val classifier = Classifier()
        (task.project as ProjectInternal).services.get(PropertyWalker::class.java).visitProperties(task, TypeValidationContext.NOOP, classifier)
        task.outputs.visitRegisteredProperties(classifier)
        if (!classifier.isDestroyer) {
            (task.destroyables as TaskDestroyablesInternal).visitRegisteredProperties(classifier)
        }
        if (!classifier.isDestroyer) {
            (task.localState as TaskLocalStateInternal).visitRegisteredProperties(classifier)
        }
        return when {
            classifier.isDestroyer -> TaskKind.DESTROYER
            classifier.isProducer -> TaskKind.PRODUCER
            else -> TaskKind.NEITHER
        }
    }

    private
    class Classifier : PropertyVisitor {
        var isProducer = false
        var isDestroyer = false

        override fun visitOutputFileProperty(propertyName: String, optional: Boolean, value: PropertyValue, filePropertyType: OutputFilePropertyType) {
            isProducer = true
        }

        override fun visitDestroyableProperty(value: Any) {
            isDestroyer = true
        }

        override fun visitLocalStateProperty(value: Any) {
            isProducer = true
        }
    }
}
