/*
 * Copyright 2024 the original author or authors.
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

import com.google.common.collect.ImmutableList
import com.google.common.collect.ImmutableSet
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap
import org.apache.commons.lang3.StringUtils
import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.artifacts.DefaultResolvableArtifact
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.tasks.NodeExecutionContext
import org.gradle.execution.plan.ActionNode
import org.gradle.execution.plan.CompositeNodeGroup
import org.gradle.execution.plan.CreationOrderedNode
import org.gradle.execution.plan.FinalizerGroup
import org.gradle.execution.plan.LocalTaskNode
import org.gradle.execution.plan.Node
import org.gradle.execution.plan.NodeGroup
import org.gradle.execution.plan.OrdinalGroup
import org.gradle.execution.plan.OrdinalGroupFactory
import org.gradle.execution.plan.OrdinalNode
import org.gradle.execution.plan.PostExecutionNodeAwareActionNode
import org.gradle.execution.plan.ResolveMutationsNode
import org.gradle.execution.plan.ScheduledWork
import org.gradle.execution.plan.TaskInAnotherBuild
import org.gradle.execution.plan.TaskNode
import org.gradle.internal.cc.base.exceptions.ConfigurationCacheException
import org.gradle.internal.cc.base.serialize.withGradleIsolate
import org.gradle.internal.collect.PersistentList
import org.gradle.internal.extensions.stdlib.useToRun
import org.gradle.internal.operations.BuildOperationContext
import org.gradle.internal.operations.BuildOperationDescriptor
import org.gradle.internal.operations.BuildOperationExecutor
import org.gradle.internal.operations.MultipleBuildOperationFailures
import org.gradle.internal.operations.RunnableBuildOperation
import org.gradle.internal.serialize.graph.CloseableReadContext
import org.gradle.internal.serialize.graph.CloseableWriteContext
import org.gradle.internal.serialize.graph.Codec
import org.gradle.internal.serialize.graph.IsolateContext
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.buildCollection
import org.gradle.internal.serialize.graph.decodePreservingIdentity
import org.gradle.internal.serialize.graph.encodePreservingIdentityOf
import org.gradle.internal.serialize.graph.ownerService
import org.gradle.internal.serialize.graph.readCollectionInto
import org.gradle.internal.serialize.graph.readNonNull
import org.gradle.internal.serialize.graph.readWith
import org.gradle.internal.serialize.graph.runWriteOperation
import org.gradle.internal.serialize.graph.serviceOf
import org.gradle.internal.serialize.graph.writeCollection
import org.gradle.util.Path
import java.util.concurrent.atomic.AtomicReference

typealias NodeForId = (Int) -> Node


typealias IdForNode = (Node) -> Int


interface IsolateContextSource {
    fun readContextFor(baseContext: ReadContext, path: Path): CloseableReadContext
    fun writeContextFor(baseContext: WriteContext, path: Path): CloseableWriteContext
}


/**
 * The work graph restored from a build's state, the ids of the nodes it owns, and
 * the restored references to task nodes in other builds, which are not yet to be bound to their
 * target nodes.
 */
class RestoredWorkGraph(
    val scheduledWork: ScheduledWork,
    /** The global node id of this graph's first node in the build-tree-wide id space. */
    val baseNodeId: Int,
    /** The number of node ids owned by this graph. */
    val nodeCount: Int,
    /** Returns the node with the given global node id, which must be one of the ids owned by this graph. */
    val nodeForId: NodeForId,
    val taskReferences: List<RestoredTaskReference>
)


/**
 * A restored [TaskInAnotherBuild] node, together with the id of its target node in another build's work graph.
 */
class RestoredTaskReference(
    val node: TaskInAnotherBuild.Restored,
    val targetNodeId: Int
)


/**
 * Assigns an ID to every node of the given work graphs, in a single id space spanning all graphs.
 */
fun assignNodeIds(workGraphs: Iterable<ScheduledWork>): IdForNode {
    val ids = Object2IntOpenHashMap<Node>().apply {
        defaultReturnValue(-1)
    }
    for (workGraph in workGraphs) {
        for (node in workGraph.scheduledNodes) {
            require(ids.put(node, ids.size) == -1) {
                "$node is scheduled in more than one work graph"
            }
            if (node is LocalTaskNode) {
                // The prepareNode is not included as a scheduled node but is a dependency of
                // scheduled task nodes. Also assign an ID for it here.
                ids.put(node.prepareNode, ids.size)
            }
        }
    }
    return { node ->
        ids.getInt(node).also { globalNodeId ->
            require(globalNodeId >= 0) {
                "Node id missing for node $node"
            }
        }
    }
}


/**
 * The number of node ids assigned to a single build's work graph by [assignNodeIds]: one per scheduled node,
 * plus one for each [LocalTaskNode]'s prepare node.
 */
private
fun buildNodeCountOf(nodes: List<Node>): Int =
    nodes.size + nodes.count { it is LocalTaskNode }


@Suppress("LargeClass")
class WorkNodeCodec(
    private val owner: GradleInternal,
    private val internalTypesCodec: Codec<Any?>,
    private val contextSource: IsolateContextSource,
    /** Should we store work nodes in parallel? */
    private val parallelStore: Boolean,
    /** Should we load work nodes in parallel? */
    private val parallelLoad: Boolean,
    /** Runs the write of the nodes of a project, for example to attribute the inputs read while writing them to the project. */
    private val projectNodesScope: (ProjectInternal, () -> Unit) -> Unit = { _, write -> write() }
) {

    fun WriteContext.writeWork(work: ScheduledWork, idForNode: IdForNode) {
        // Share bean instances across all nodes (except tasks, which have their own isolate)
        withGradleIsolate(owner, internalTypesCodec) {
            doWrite(work, idForNode)
        }
    }

    fun ReadContext.readWork(): RestoredWorkGraph =
        withGradleIsolate(owner, internalTypesCodec) {
            doRead()
        }

    /**
     * Writes the nodes to their state files, like [writeWork], but returns the rest of the graph as a [WorkGraphIndex]
     * instead of writing it to this context.
     */
    fun WriteContext.writeIndexedWork(work: ScheduledWork, idForNode: IdForNode): WorkGraphIndex =
        withGradleIsolate(owner, internalTypesCodec) {
            val nodes = work.scheduledNodes
            val (ownerFiles, actionNodeSuccessors) = writeNodeFiles(nodes, idForNode)
            val indexedNodes = indexedNodesOf(nodes, actionNodeSuccessors, idForNode)
            WorkGraphIndex(
                ownerFiles,
                indexedNodes,
                entryNodeIdsOf(nodes, work.entryNodes, idForNode),
                nextNodeIdOf(indexedNodes)
            )
        }

    /**
     * Writes the given nodes to the state files of their owners, in parallel like [writeIndexedWork], and returns their index entries.
     */
    fun WriteContext.writeNodesOfOwners(nodes: List<Node>, idForNode: IdForNode): List<IndexedNode> =
        withGradleIsolate(owner, internalTypesCodec) {
            val (_, actionNodeSuccessors) = writeNodeFiles(nodes, idForNode)
            indexedNodesOf(nodes, actionNodeSuccessors, idForNode)
        }

    fun ReadContext.readIndexedWork(index: WorkGraphIndex): RestoredWorkGraph =
        withGradleIsolate(owner, internalTypesCodec) {
            doReadIndexed(index)
        }

    private
    fun WriteContext.writeNodeFiles(nodes: List<Node>, idForNode: IdForNode): Pair<List<String>, (ActionNode) -> List<Node>?> {
        val ownerFiles = nodes.map(NodeOwner::of).distinct().map { it.path().asString() }
        val postNodesByNode = flatten(
            writeNodeBatchesInParallel(nodes, idForNode, writeOwnerPaths = false).iterator(),
            Reference2ObjectOpenHashMap<ActionNode, List<Node>>()
        ) { (node, successors) ->
            this[node] = successors
        }
        return ownerFiles to postNodesByNode::get
    }

    private
    fun indexedNodesOf(nodes: List<Node>, actionNodeSuccessors: (ActionNode) -> List<Node>?, idForNode: IdForNode): List<IndexedNode> {
        val groups = Reference2ObjectOpenHashMap<NodeGroup, IndexedGroup>()
        return nodes.map { node ->
            val successors = mutableListOf(requiredIdsOf(dependencySuccessorsOf(node, actionNodeSuccessors), idForNode))
            if (node is TaskNode) {
                successors.add(requiredIdsOf(node.shouldSuccessors, idForNode))
                successors.add(requiredIdsOf(node.mustSuccessors, idForNode))
                successors.add(requiredIdsOf(node.finalizingSuccessors, idForNode))
                successors.add(requiredIdsOf(node.lifecycleSuccessors, idForNode))
            }
            IndexedNode(
                id = idForNode(node),
                kind = indexedKindOf(node),
                label = labelOf(node),
                ownerFile = NodeOwner.of(node).path().asString(),
                ownerProject = node.owningProject?.identityPath?.asString(),
                prepareNodeId = if (node is LocalTaskNode) idForNode(node.prepareNode) else -1,
                successors = successors,
                group = indexedGroupOf(node.group, groups, idForNode),
                targetNodeId = if (node is TaskInAnotherBuild) idForNode(node.targetNode) else -1,
                unscheduledOrderingTargets = if (node is TaskNode) unscheduledOrderingTargetsOf(node) else emptyList(),
                comparatorRank = comparatorRankOf(node),
                comparatorOrder = comparatorOrderOf(node)
            )
        }
    }

    private
    fun comparatorRankOf(node: Node): Int = when (node) {
        is OrdinalNode -> NodeComparatorKey.ORDINAL
        is ResolveMutationsNode -> NodeComparatorKey.RESOLVE_MUTATIONS
        is CreationOrderedNode -> NodeComparatorKey.CREATION_ORDERED
        is LocalTaskNode -> NodeComparatorKey.LOCAL_TASK
        is ActionNode -> NodeComparatorKey.ACTION
        is TaskInAnotherBuild -> NodeComparatorKey.TASK_IN_ANOTHER_BUILD
        else -> NodeComparatorKey.OTHER
    }

    private
    fun comparatorOrderOf(node: Node): Int = when (node) {
        is OrdinalNode -> node.ordinalGroup.ordinal * 2 + node.type.ordinal
        is CreationOrderedNode -> node.order
        is ActionNode -> System.identityHashCode(node)
        else -> 0
    }

    private
    fun unscheduledOrderingTargetsOf(node: TaskNode): List<String> =
        (node.shouldSuccessors + node.mustSuccessors)
            .filter { !it.isRequired && it is TaskNode }
            .map { labelOf(it) }
            .distinct()

    private
    fun requiredIdsOf(successors: Iterable<Node>, idForNode: IdForNode): IntArray =
        successors.filter { it.isRequired }.map(idForNode).toIntArray()

    private
    fun indexedKindOf(node: Node): IndexedNodeKind = when {
        node is LocalTaskNode -> IndexedNodeKind.TASK
        node is TaskInAnotherBuild -> IndexedNodeKind.TASK_IN_ANOTHER_BUILD
        node is ActionNode && node.action is DefaultResolvableArtifact.ResolveAction -> IndexedNodeKind.RESOLVE_ARTIFACT
        else -> IndexedNodeKind.OTHER
    }

    private
    fun labelOf(node: Node): String = when (node) {
        is TaskNode -> node.task.identityPath.asString()
        else -> node.toString()
    }

    private
    fun indexedGroupOf(group: NodeGroup, groups: MutableMap<NodeGroup, IndexedGroup>, idForNode: IdForNode): IndexedGroup =
        groups[group] ?: when (group) {
            is OrdinalGroup -> IndexedGroup.Ordinal(group.ordinal)
            is FinalizerGroup -> IndexedGroup.Finalizer(
                idForNode(group.node),
                indexedGroupOf(group.delegate, groups, idForNode),
                group.asOrdinal()?.ordinal
            )

            is CompositeNodeGroup -> IndexedGroup.Composite(
                group.isReachableFromEntryPoint,
                indexedGroupOf(group.ordinalGroup, groups, idForNode),
                group.finalizerGroups.map { indexedGroupOf(it, groups, idForNode) }
            )

            NodeGroup.DEFAULT_GROUP -> IndexedGroup.Default
            else -> error("Unexpected node group: ${group.javaClass.name}")
        }.also { groups[group] = it }

    private
    fun nextNodeIdOf(nodes: List<IndexedNode>): Int =
        nodes.maxOf { maxOf(it.id, it.prepareNodeId) } + 1

    private
    fun ReadContext.doReadIndexed(index: WorkGraphIndex): RestoredWorkGraph {
        val nodesById = Int2ObjectOpenHashMap<Node>()
        readNodeBatchesInParallel(index.ownerFiles.map(Path::path)).forEach { batch ->
            batch.forEach { (node, id) ->
                require(nodesById.put(id, node) == null) {
                    "Node id $id is used more than once."
                }
            }
        }
        val nodeForId: NodeForId = { id ->
            nodesById.get(id) ?: error("No node with id $id was restored.")
        }
        val entryNodes = ImmutableSet.builderWithExpectedSize<Node>(index.entryNodeIds.size).apply {
            index.entryNodeIds.forEach { add(nodeForId(it)) }
        }.build()
        val groups = Reference2ObjectOpenHashMap<IndexedGroup, NodeGroup>()
        val taskReferences = mutableListOf<RestoredTaskReference>()
        val nodes = ImmutableList.builderWithExpectedSize<Node>(index.nodes.size)
        for (indexedNode in index.nodes) {
            val node = nodeForId(indexedNode.id)
            restoreSuccessorsOf(node, indexedNode, nodeForId)
            node.group = nodeGroupOf(indexedNode.group, groups, nodeForId)
            if (node is TaskInAnotherBuild) {
                taskReferences.add(RestoredTaskReference(node as TaskInAnotherBuild.Restored, indexedNode.targetNodeId))
            }
            nodes.add(node)
        }
        val baseNodeId = index.baseNodeId
        return RestoredWorkGraph(ScheduledWork(nodes.build(), entryNodes), baseNodeId, index.nextNodeId - baseNodeId, nodeForId, taskReferences)
    }

    private
    fun restoreSuccessorsOf(node: Node, indexedNode: IndexedNode, nodeForId: NodeForId) {
        indexedNode.successorsOf(SuccessorKind.DEPENDENCY).forEach { node.addDependencySuccessor(nodeForId(it)) }
        if (node is TaskNode) {
            indexedNode.successorsOf(SuccessorKind.SHOULD).forEach { node.addShouldSuccessor(nodeForId(it)) }
            indexedNode.successorsOf(SuccessorKind.MUST).forEach { node.addMustSuccessor(nodeForId(it) as TaskNode) }
            indexedNode.successorsOf(SuccessorKind.FINALIZING).forEach { node.addFinalizingSuccessor(nodeForId(it)) }
            node.lifecycleSuccessors = indexedNode.successorsOf(SuccessorKind.LIFECYCLE).mapTo(ObjectOpenHashSet()) { nodeForId(it) }
        }
    }

    private
    fun IsolateContext.nodeGroupOf(group: IndexedGroup, groups: MutableMap<IndexedGroup, NodeGroup>, nodeForId: NodeForId): NodeGroup =
        groups[group] ?: when (group) {
            is IndexedGroup.Ordinal -> isolate.owner.serviceOf<OrdinalGroupFactory>().group(group.ordinal)
            is IndexedGroup.Finalizer -> FinalizerGroup(
                nodeForId(group.finalizerNodeId) as TaskNode,
                nodeGroupOf(group.delegate, groups, nodeForId),
                group.ordinal?.let { isolate.owner.serviceOf<OrdinalGroupFactory>().group(it) }
            )

            is IndexedGroup.Composite -> CompositeNodeGroup(
                group.isReachableFromEntryPoint,
                nodeGroupOf(group.ordinalGroup, groups, nodeForId),
                group.finalizerGroups.mapTo(ObjectOpenHashSet()) { nodeGroupOf(it, groups, nodeForId) as FinalizerGroup }
            )

            IndexedGroup.Default -> NodeGroup.DEFAULT_GROUP
        }.also { groups[group] = it }

    private
    fun WriteContext.doWrite(work: ScheduledWork, idForNode: IdForNode) {
        val nodes = work.scheduledNodes
        val scheduledEntryNodeIds = entryNodeIdsOf(nodes, work.entryNodes, idForNode)
        val baseNodeId = idForNode(nodes.first())
        writeSmallInt(baseNodeId)
        writeSmallInt(buildNodeCountOf(nodes))
        val actionNodeSuccessors = writeNodes(nodes, idForNode)
        writeEntryNodes(scheduledEntryNodeIds)
        writeEdgesAndGroupMembership(nodes, actionNodeSuccessors, idForNode)
    }

    private
    fun ReadContext.doRead(): RestoredWorkGraph {
        val baseNodeId = readSmallInt()
        val buildNodeCount = readSmallInt()
        val nodesForId = readNodes(baseNodeId, buildNodeCount)
        val entryNodes = readEntryNodes(nodesForId)
        val taskReferences = mutableListOf<RestoredTaskReference>()
        val nodes = readEdgesAndGroupMembership(nodesForId, taskReferences)
        val work = ScheduledWork(nodes, entryNodes).also {
            // ensure no unnecessary copying happens (for performance)
            assert(it.scheduledNodes === nodes)
            assert(it.entryNodes === entryNodes)
        }
        return RestoredWorkGraph(work, baseNodeId, buildNodeCount, nodesForId, taskReferences)
    }

    private
    fun WriteContext.writeEntryNodes(scheduledEntryNodeIds: List<Int>) {
        // A large build may have many nodes but not so many entry nodes.
        // To save some disk space, we're only saving entry node ids rather than writing "entry/non-entry" boolean for every node.
        writeCollection(scheduledEntryNodeIds) {
            writeSmallInt(it)
        }
    }

    private
    fun ReadContext.readEntryNodes(nodeForId: NodeForId) =
        // Note that using the ImmutableSet retains the original ordering of entry nodes.
        buildCollection({ ImmutableSet.builderWithExpectedSize<Node>(it) }) {
            add(nodeForId(readSmallInt()))
        }.build()

    private
    fun WriteContext.writeEdgesAndGroupMembership(
        nodes: ImmutableList<Node>,
        actionNodeSuccessors: (ActionNode) -> List<Node>?,
        idForNode: IdForNode
    ) {
        writeCollection(nodes) { node ->
            writeSmallInt(idForNode(node))
            writeSuccessorReferencesOf(node, actionNodeSuccessors, idForNode)
            writeNodeGroup(node.group, idForNode)
            if (node is TaskInAnotherBuild) {
                // A stored reference always has a scheduled target. A reference whose target task has
                // already executed is also complete, so the reference is never part of the stored work graph.
                writeSmallInt(idForNode(node.targetNode))
            }
        }
    }

    private
    fun ReadContext.readEdgesAndGroupMembership(nodeForId: NodeForId, taskReferences: MutableList<RestoredTaskReference>): ImmutableList<Node> =
        buildCollection({ ImmutableList.builderWithExpectedSize<Node>(it) }) {
            val node = nodeForId(readSmallInt())
            readSuccessorReferencesOf(node, nodeForId)
            node.group = readNodeGroup(nodeForId)
            if (node is TaskInAnotherBuild) {
                val targetNodeId = readSmallInt()
                taskReferences.add(RestoredTaskReference(node as TaskInAnotherBuild.Restored, targetNodeId))
            }
            add(node)
        }.build()

    private
    fun entryNodeIdsOf(
        nodes: List<Node>,
        entryNodes: ImmutableSet<Node>,
        idForNode: IdForNode
    ): List<Int> {
        // Not all entry nodes are always scheduled.
        // In particular, it happens when the entry node is a task of the included plugin build that runs as part of building the plugin.
        // Such tasks do not rerun when configuration cache is re-used, even if specified on the command line.
        // Not restoring them as entry points doesn't affect the resulting execution plan.
        val scheduledEntryNodeIds = mutableListOf<Int>()
        nodes.forEach { node ->
            if (node in entryNodes) {
                scheduledEntryNodeIds.add(idForNode(node))
            }
        }
        return scheduledEntryNodeIds
    }


    private
    fun WriteContext.writeNodes(
        nodes: List<Node>,
        idForNode: IdForNode
    ): (ActionNode) -> List<Node>? {
        val postNodesByNode = flatten(
            writeNodeBatchesInParallel(nodes, idForNode, writeOwnerPaths = true).iterator(),
            Reference2ObjectOpenHashMap<ActionNode, List<Node>>()
        ) { (node, successors) ->
            this[node] = successors
        }
        return postNodesByNode::get
    }

    private
    fun ReadContext.readNodes(baseNodeId: Int, buildNodeCount: Int): NodeForId {
        // Node ids of a work graph form a dense, contiguous range, so fill a null-initialized array
        // indexed by build node id (batches arrive out of order).
        val nullableNodesById = arrayOfNulls<Node>(buildNodeCount)
        readNodeBatchesInParallel().forEach { batch ->
            batch.forEach { (node, globalNodeId) ->
                nullableNodesById[globalNodeId - baseNodeId] = node
            }
        }
        val buildNodesById: Array<Node> = nullableNodesById.requireNoNulls()
        return { globalNodeId -> buildNodesById[globalNodeId - baseNodeId] }
    }

    private
    fun WriteContext.writeNodeBatchesInParallel(
        nodes: List<Node>,
        idForNode: IdForNode,
        writeOwnerPaths: Boolean
    ): PersistentList<Iterable<PostExecutionNodes>> {

        val groupedNodes = nodes.groupBy(NodeOwner::of)
        if (writeOwnerPaths) {
            writeCollection(groupedNodes.keys) { nodeOwner ->
                val groupPath = nodeOwner.path()
                writeString(groupPath.asString())
            }
        }

        val batchedActionNodeSuccessors =
            AtomicReference<PersistentList<Iterable<PostExecutionNodes>>>(PersistentList.of())

        runBuildOperations(parallelStore, "saving task graph") {
            groupedNodes.entries.map { (nodeOwner, groupNodes) ->
                val groupPath = nodeOwner.path()
                OperationInfo(displayName = "Storing configuration for $groupPath", context = groupPath) {
                    contextSource.writeContextFor(this, groupPath).useToRun {
                        val postExecutionSuccessors = writeGroupedNodes(nodeOwner, groupNodes, idForNode)
                        if (postExecutionSuccessors.isNotEmpty()) {
                            batchedActionNodeSuccessors.updateAndGet {
                                it.plus(postExecutionSuccessors)
                            }
                        }
                    }
                }
            }
        }
        return batchedActionNodeSuccessors.get()
    }

    private
    fun ReadContext.readNodeBatchesInParallel(): PersistentList<List<NodeWithId>> {
        val groupPaths = readCollectionInto<Path, MutableList<Path>>(::ArrayList) {
            Path.path(readString())
        }
        return readNodeBatchesInParallel(groupPaths)
    }

    private
    fun ReadContext.readNodeBatchesInParallel(groupPaths: List<Path>): PersistentList<List<NodeWithId>> {
        val baseContext = this
        val batchedGroupNodes = AtomicReference<PersistentList<List<NodeWithId>>>(PersistentList.of())
        runBuildOperations(parallel = parallelLoad, message = "reading task graph") {
            groupPaths.map { groupPath ->
                OperationInfo(displayName = "Loading configuration for $groupPath", context = groupPath) {
                    contextSource.readContextFor(baseContext, groupPath).readWith(Unit) {
                        val nodesInGroup = readGroupedNodes()
                        batchedGroupNodes.updateAndGet {
                            it.plus(nodesInGroup)
                        }
                    }
                }
            }
        }
        return batchedGroupNodes.get()
    }

    private
    fun <R> handleBuildOperationExceptions(message: String, action: () -> R): R =
        try {
            action()
        } catch (@Suppress("SwallowedException") e: MultipleBuildOperationFailures) {
            if (e.causes.size == 1) {
                throw e.causes[0].maybeUnwrapOperationException()
            }
            throw ConfigurationCacheException({ "Error while $message" }, e.causes)
        }

    private
    fun Throwable.maybeUnwrapOperationException(): Throwable {
        if (this is OperationException) {
            return this.cause!!
        }
        return this
    }

    private
    data class NodeWithId(
        val node: Node,
        val id: Int
    )

    /**
     * Returns a path that uniquely identifies this node owner.
     */
    private
    fun NodeOwner.path(): Path {
        return when (this) {
            NodeOwner.None -> Path.path("build").append(owner.identityPath)
            is NodeOwner.Project -> project.identityPath
        }
    }

    private
    fun WriteContext.writeGroupedNodes(
        nodeOwner: NodeOwner,
        nodes: List<Node>,
        idForNode: IdForNode
    ): List<PostExecutionNodes> {
        val safeRun = safeRunnerFor(nodeOwner)
        val actionNodeSuccessors = mutableListOf<PostExecutionNodes>()
        runWriteOperation {
            writeCollection(nodes) { node ->
                val nodeId = idForNode(node)
                writeSmallInt(nodeId)
                safeRun {
                    write(node)
                    if (node is ActionNode) {
                        collectPostExecutionNodes(node, actionNodeSuccessors)
                    }
                }
                if (node is LocalTaskNode) {
                    val prepareNodeId = idForNode(node.prepareNode)
                    writeSmallInt(prepareNodeId)
                }
            }
        }
        return actionNodeSuccessors
    }

    private
    suspend fun ReadContext.readGroupedNodes(): List<NodeWithId> {
        val size = readSmallInt()
        val nodes = ArrayList<NodeWithId>(size)
        repeat(size) {
            val nodeId = readSmallInt()
            val node = readNode()
            nodes.add(NodeWithId(node, nodeId))
            if (node is LocalTaskNode) {
                val prepareNodeId = readSmallInt()
                val prepareNode = node.prepareNode
                prepareNode.require()
                nodes.add(NodeWithId(prepareNode, prepareNodeId))
            }
        }
        return nodes
    }

    private
    fun WriteContext.collectPostExecutionNodes(
        node: ActionNode,
        postExecutionSuccessors: MutableList<PostExecutionNodes>
    ) {
        val setupNode = node.action?.preExecutionNode
        // Could probably add some abstraction for nodes that can be executed eagerly and discarded
        if (setupNode is PostExecutionNodeAwareActionNode) {
            setupNode.run(object : NodeExecutionContext {
                override fun <T : Any> getService(type: Class<T>): T {
                    return ownerService(type)
                }

                override fun isPartOfExecutionGraph(): Boolean {
                    return false
                }
            })
            val postExecutionNodes = setupNode.postExecutionNodes
            if (postExecutionNodes.isNotEmpty()) {
                postExecutionSuccessors.add(PostExecutionNodes(node, postExecutionNodes))
            }
        }
    }

    private
    data class PostExecutionNodes(
        val node: ActionNode,
        val postExecutionNodes: List<Node>
    )

    private
    fun safeRunnerFor(owner: NodeOwner): suspend WriteContext.(suspend WriteContext.() -> Unit) -> Unit {
        return when (owner) {
            is NodeOwner.None -> { f -> f() }

            is NodeOwner.Project -> {
                val project = owner.project
                { f ->
                    project.owner.applyToMutableState {
                        projectNodesScope(project) {
                            runWriteOperation {
                                f()
                            }
                        }
                    }
                }
            }
        }
    }

    private
    suspend fun ReadContext.readNode(): Node {
        val node = readNonNull<Node>()
        node.require()
        node.dependenciesProcessed()
        return node
    }

    private
    fun WriteContext.writeNodeGroup(group: NodeGroup, idForNode: IdForNode) {
        encodePreservingIdentityOf(group) {
            when (group) {
                is OrdinalGroup -> {
                    writeSmallInt(0)
                    writeOrdinal(group)
                }

                is FinalizerGroup -> {
                    writeSmallInt(1)
                    writeSmallInt(idForNode(group.node))
                    writeNodeGroup(group.delegate, idForNode)
                    writeNullableOrdinal(group.asOrdinal())
                }

                is CompositeNodeGroup -> {
                    writeSmallInt(2)
                    writeBoolean(group.isReachableFromEntryPoint)
                    writeNodeGroup(group.ordinalGroup, idForNode)
                    writeCollection(group.finalizerGroups) {
                        writeNodeGroup(it, idForNode)
                    }
                }

                NodeGroup.DEFAULT_GROUP -> {
                    writeSmallInt(3)
                }

                else -> error("Unexpected node group: ${group.javaClass.name}")
            }
        }
    }

    private
    fun ReadContext.readNodeGroup(nodeForId: NodeForId): NodeGroup {
        return decodePreservingIdentity { id ->
            when (readSmallInt()) {
                0 -> readOrdinal()

                1 -> {
                    val finalizerNode = nodeForId(readSmallInt()) as TaskNode
                    val delegate = readNodeGroup(nodeForId)
                    val ordinal = readNullableOrdinal()
                    FinalizerGroup(finalizerNode, delegate, ordinal)
                }

                2 -> {
                    val reachableFromCommandLine = readBoolean()
                    val ordinalGroup = readNodeGroup(nodeForId)
                    val groups = readCollectionInto(::ObjectOpenHashSet) { readNodeGroup(nodeForId) as FinalizerGroup }
                    CompositeNodeGroup(reachableFromCommandLine, ordinalGroup, groups)
                }

                3 -> NodeGroup.DEFAULT_GROUP
                else -> error("Unexpected input when decoding node group")
            }.also {
                isolate.identities.putInstance(id, it)
            }
        }
    }

    private
    fun WriteContext.writeOrdinal(group: OrdinalGroup) {
        writeSmallInt(group.ordinal)
    }

    private
    fun ReadContext.readOrdinal(): OrdinalGroup {
        val ordinal = readSmallInt()
        val ordinalGroups = isolate.owner.serviceOf<OrdinalGroupFactory>()
        return ordinalGroups.group(ordinal)
    }

    private
    fun WriteContext.writeNullableOrdinal(ordinal: OrdinalGroup?) {
        if (ordinal != null) {
            writeBoolean(true)
            writeOrdinal(ordinal)
        } else {
            writeBoolean(false)
        }
    }

    private
    fun ReadContext.readNullableOrdinal(): OrdinalGroup? =
        if (readBoolean()) {
            readOrdinal()
        } else {
            null
        }

    private
    fun WriteContext.writeSuccessorReferencesOf(node: Node, actionNodeSuccessors: (ActionNode) -> List<Node>?, scheduledNodeIds: IdForNode) {
        writeSuccessorReferences(dependencySuccessorsOf(node, actionNodeSuccessors), scheduledNodeIds)
        when (node) {
            is TaskNode -> {
                writeSuccessorReferences(node.shouldSuccessors, scheduledNodeIds)
                writeSuccessorReferences(node.mustSuccessors, scheduledNodeIds)
                writeSuccessorReferences(node.finalizingSuccessors, scheduledNodeIds)
                writeSuccessorReferences(node.lifecycleSuccessors, scheduledNodeIds)
            }
        }
    }

    private
    fun ReadContext.readSuccessorReferencesOf(node: Node, nodeForId: NodeForId) {
        readSuccessorReferences(nodeForId) {
            node.addDependencySuccessor(it)
        }
        when (node) {
            is TaskNode -> {
                readSuccessorReferences(nodeForId) {
                    node.addShouldSuccessor(it)
                }
                readSuccessorReferences(nodeForId) {
                    require(it is TaskNode) {
                        "Expecting a TaskNode as a must successor of `$node`, got `$it`."
                    }
                    node.addMustSuccessor(it)
                }
                readSuccessorReferences(nodeForId) {
                    node.addFinalizingSuccessor(it)
                }
                val lifecycleSuccessors = ObjectOpenHashSet<Node>()
                readSuccessorReferences(nodeForId) {
                    lifecycleSuccessors.add(it)
                }
                node.lifecycleSuccessors = lifecycleSuccessors
            }
        }
    }

    private
    fun dependencySuccessorsOf(node: Node, actionNodeSuccessors: (ActionNode) -> List<Node>?): MutableSet<Node> {
        var successors = node.dependencySuccessors
        if (node is ActionNode) {
            actionNodeSuccessors(node)?.let {
                successors = successors + it
            }
        }
        return successors
    }

    private
    fun WriteContext.writeSuccessorReferences(
        successors: Iterable<Node>,
        idForNode: IdForNode
    ) {
        for (successor in successors) {
            if (successor.isRequired) {
                val successorId = idForNode(successor)
                writeSmallInt(successorId)
            }
        }
        writeSmallInt(-1)
    }

    private
    fun ReadContext.readSuccessorReferences(nodeForId: NodeForId, onSuccessor: (Node) -> Unit) {
        while (true) {
            val successorId = readSmallInt()
            if (successorId == -1) break
            val successor = nodeForId(successorId)
            onSuccessor(successor)
        }
    }

    private
    fun IsolateContext.runBuildOperations(parallel: Boolean, message: String, operations: () -> Iterable<OperationInfo>) {
        val buildOperationExecutor = isolate.owner.serviceOf<BuildOperationExecutor>()
        handleBuildOperationExceptions(message) {
            buildOperationExecutor.runAllWithAccessToProjectState {
                if (parallel) {
                    logger.debug("$message in parallel")
                    // each operation as a proper build operation
                    operations().forEach { add(asBuildOperation(it.displayName, it.context, it.action)) }
                } else {
                    logger.debug("$message sequentially")
                    // all operations under a single build operation
                    add(asBuildOperation(message, Path.ROOT) {
                        operations().forEach { it.action() }
                    })
                }
            }
        }
    }
}


sealed class NodeOwner {

    object None : NodeOwner()

    data class Project(val project: ProjectInternal) : NodeOwner()

    companion object {
        fun of(node: Node): NodeOwner {
            return when (val project = node.owningProject) {
                null -> None
                else -> Project(project)
            }
        }
    }
}


private
data class OperationInfo(
    val displayName: String,
    val context: Path,
    val action: () -> Unit
)


private
class OperationException(message: String, cause: Throwable) : RuntimeException(message, cause)


private
fun asBuildOperation(displayName: String, contextPath: Path, action: () -> Unit): RunnableBuildOperation =
    object : RunnableBuildOperation {
        override fun run(context: BuildOperationContext) {
            try {
                action.invoke()
            } catch (e: Exception) {
                throw OperationException("Exception while ${StringUtils.uncapitalize(displayName)}: ${e.message}", e)
            }
        }

        override fun description(): BuildOperationDescriptor.Builder {
            return BuildOperationDescriptor
                .displayName(displayName)
                .progressDisplayName(contextPath.asString())
        }
    }


private
fun <T, O> flatten(iterables: Iterator<Iterable<T>>, destination: O, combine: O.(T) -> Unit): O {
    iterables.forEach { batch ->
        batch.forEach {
            destination.combine(it)
        }
    }
    return destination
}
