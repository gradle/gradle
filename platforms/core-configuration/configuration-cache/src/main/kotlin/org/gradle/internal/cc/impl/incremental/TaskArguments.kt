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

import org.gradle.api.Task
import org.gradle.api.internal.TaskInternal
import org.gradle.api.logging.Logging
import org.gradle.execution.plan.LocalTaskNode
import org.gradle.execution.plan.OrdinalGroupFactory
import org.gradle.execution.plan.OrdinalNode
import org.gradle.execution.selection.BuildTaskSelector
import org.gradle.internal.build.BuildState
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.internal.serialize.codecs.core.IndexedGroup
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex


/**
 * The ordinal of the entry tasks and the kind of the tasks of a request with several task arguments, see [OrdinalNodes].
 */
internal
class TaskArguments(private val rootBuild: BuildState) {

    class Update(val entryOrdinals: Map<String, Int>, val taskKinds: TaskKinds, val newOrdinalNodes: List<OrdinalNode>)

    private
    val gradle
        get() = rootBuild.mutableModel

    /** Whether the request has several plain task arguments, each its own ordinal. */
    fun isSeveral() =
        (RequestedTasks.of(gradle.startParameter)?.size ?: 0) > 1

    /**
     * The ordinal of each entry task: the position of the first task argument whose selection contains it, as the task selector selects it.
     * Empty when the entry tasks are not exactly the selected tasks, or when a group has a lower ordinal than its entry task.
     */
    fun entryOrdinalsOf(index: WorkGraphIndex): Map<String, Int> {
        val selector = gradle.serviceOf<BuildTaskSelector>()
        val ordinals = LinkedHashMap<String, Int>()
        rootBuild.projects.withMutableStateOfAllProjects {
            gradle.startParameter.taskNames.forEachIndexed { ordinal, argument ->
                selector.resolveTaskName(null, null, rootBuild, argument).tasks.forEach { task ->
                    ordinals.putIfAbsent((task as TaskInternal).identityPath.asString(), ordinal)
                }
            }
        }
        val entryNodeIds = index.entryNodeIds.toSet()
        val entryNodes = index.nodes.filter { it.id in entryNodeIds }
        val isConsistent = entryNodes.map { it.label }.toSet() == ordinals.keys &&
            entryNodes.all { node -> (node.group as? IndexedGroup.Ordinal)?.let { it.ordinal <= ordinals.getValue(node.label) } ?: true }
        if (!isConsistent) {
            logger.info("Incremental configuration: the entry tasks are not the tasks the arguments select, partial updates are not possible")
            return emptyMap()
        }
        return ordinals
    }

    fun taskKindsOfPlan(): TaskKinds =
        taskKindsOf(scheduledTasks())

    /**
     * The entry ordinals and task kinds of the stored entry with the tasks of the invalid projects replaced by [newTasks],
     * and the ordinal nodes the stored graph does not have.
     */
    fun update(storedEntry: IncrementalEntry, newTasks: List<LocalTaskNode>, selectionOrdinals: Map<Task, Int>, isOfInvalidProject: (String) -> Boolean, argumentCount: Int): Update {
        val newKinds = taskKindsOf(newTasks)
        return Update(
            storedEntry.entryOrdinals.filterKeys { !isOfInvalidProject(it) } +
                selectionOrdinals.mapKeys { (task, _) -> (task as TaskInternal).identityPath.asString() },
            TaskKinds(
                storedEntry.taskKinds.producers.filterTo(HashSet()) { !isOfInvalidProject(it) } + newKinds.producers,
                storedEntry.taskKinds.destroyers.filterTo(HashSet()) { !isOfInvalidProject(it) } + newKinds.destroyers
            ),
            missingOrdinalNodes(storedEntry.index, argumentCount)
        )
    }

    /** Checks that relinking and [OrdinalNodes] reproduce the groups, the order and the ordinal nodes of a graph stored in full. */
    fun checkRelink(entry: IncrementalEntry) {
        val index = entry.index
        val isSingleArgument = !isSeveral()
        // Updates never run for these graphs, and the ordinal of each entry task is not known
        val reasonToSkip = when {
            isSingleArgument && index.nodes.any { !WorkGraphPatch.hasSingleOrdinal(it.group) } -> "the task arguments are not plain task names or paths"
            !isSingleArgument && entry.entryOrdinals.isEmpty() -> "the task argument of each entry task is not known"
            else -> null
        }
        if (reasonToSkip != null) {
            logger.lifecycle("Incremental configuration: relinking is not checked because {}", reasonToSkip)
            return
        }
        val labels = index.nodes.associate { it.id to it.label }
        val entryOrdinals = if (isSingleArgument) emptyMap() else index.entryNodeIds.associateWith { entry.entryOrdinals.getValue(labels.getValue(it)) }
        val differences = WorkGraphRelink.differencesFromStoredGroups(index, entryOrdinals).toMutableList()
        if (!isSingleArgument) {
            differences += ordinalNodeDifferences(entry, entryOrdinals)
        }
        check(differences.isEmpty()) {
            "Relinking the stored work graph gives other node groups than the execution plan, ${differences.size} differences:\n" +
                differences.take(MAX_REPORTED_DIFFERENCES).joinToString("\n")
        }
        logger.lifecycle("Incremental configuration: relinking reproduces the groups of all {} stored nodes", index.nodes.size)
    }

    private
    fun ordinalNodeDifferences(entry: IncrementalEntry, entryOrdinals: Map<Int, Int>): List<String> {
        val index = entry.index
        val classificationOrdinals = WorkGraphRelink.relinked(index, entryOrdinals).classificationOrdinals
        val differences = OrdinalNodes.differencesFromStored(index, classificationOrdinals, entry.taskKinds::kindOf).toMutableList()
        val ids = index.nodes.associate { it.label to it.id }
        for (task in scheduledTasks()) {
            val path = task.task.identityPath.asString()
            val kind = OrdinalNodes.classify(task.task)
            if (ids[path]?.let(classificationOrdinals::containsKey) == true && kind != entry.taskKinds.kindOf(path)) {
                differences += "task '$path' is classified as $kind, the execution plan made it ${entry.taskKinds.kindOf(path)}"
            }
        }
        return differences
    }

    private
    fun scheduledTasks(): List<LocalTaskNode> =
        gradle.taskGraph.executionPlan?.contents?.scheduledNodes?.scheduledNodes.orEmpty().filterIsInstance<LocalTaskNode>()

    private
    fun taskKindsOf(tasks: List<LocalTaskNode>): TaskKinds {
        val kinds = OrdinalNodes.kindsOf(tasks, gradle.serviceOf<OrdinalGroupFactory>())
        fun pathsOf(kind: TaskKind) = kinds.filterValues { it == kind }.keys.mapTo(HashSet()) { it.task.identityPath.asString() }
        return TaskKinds(pathsOf(TaskKind.PRODUCER), pathsOf(TaskKind.DESTROYER))
    }

    /** Unscheduled ordinal nodes for the ordinals below the last argument that the stored graph has no node for. */
    private
    fun missingOrdinalNodes(index: WorkGraphIndex, argumentCount: Int): List<OrdinalNode> {
        val storedKeys = index.nodes.filter(OrdinalNodes::isOrdinalNode).mapTo(HashSet(), OrdinalNodes::keyOf)
        val ordinalGroups = gradle.serviceOf<OrdinalGroupFactory>()
        return (0 until argumentCount - 1).flatMap { ordinal ->
            OrdinalNode.Type.entries.filter { OrdinalNodes.Key(it == OrdinalNode.Type.DESTROYER, ordinal) !in storedKeys }
                .map { OrdinalNode(it, ordinalGroups.group(ordinal)) }
        }
    }

    private
    companion object {
        val logger = Logging.getLogger(IncrementalConfiguration::class.java)
        const val MAX_REPORTED_DIFFERENCES = 30
    }
}
