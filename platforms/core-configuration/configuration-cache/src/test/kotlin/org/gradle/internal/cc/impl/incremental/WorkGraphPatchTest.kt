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
import org.gradle.internal.serialize.codecs.core.NodeComparatorKey
import org.gradle.internal.serialize.codecs.core.SuccessorKind
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.instanceOf
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Test


class WorkGraphPatchTest {

    private
    val group = IndexedGroup.Ordinal(0)

    /**
     * `:a:t` and `:a:x` are the tasks of the project to update; `:a:x` is reached from `:b:t` through a resolve artifact node.
     */
    private
    val stored = WorkGraphIndex(
        ownerFiles = listOf(":a", ":b"),
        nodes = listOf(
            task(1, ":a:x"),
            node(2, IndexedNodeKind.RESOLVE_ARTIFACT, ":a", dependencies = intArrayOf(1)),
            task(3, ":a:t", dependencies = intArrayOf(1)),
            task(4, ":b:t", dependencies = intArrayOf(2), must = intArrayOf(3), unscheduledOrderingTargets = listOf(":a:late")),
            task(5, ":b:u", should = intArrayOf(1))
        ),
        entryNodeIds = listOf(3, 4, 5),
        nextNodeId = 6
    )

    @Test
    fun `finds the tasks other projects depend on and the stored ordering targets`() {
        val work = possible(WorkGraphPatch.analyze(stored, setOf(":a")))

        assertThat(work.requiredTaskPaths, equalTo(setOf(":a:x")))
        assertThat(work.entryTaskPaths, equalTo(listOf(":a:t", ":b:t", ":b:u")))
        assertThat(work.unscheduledOrderingTargets, equalTo(setOf(":a:late")))
    }

    @Test
    fun `retargets edges by task path and replaces resolve nodes by the producing tasks`() {
        val work = possible(WorkGraphPatch.analyze(stored, setOf(":a")))
        val newNodes = listOf(
            task(10, ":a:x", ownerFile = ":a@6"),
            task(12, ":a:t", dependencies = intArrayOf(10), ownerFile = ":a@6")
        )

        val patched = WorkGraphPatch.patch(stored, work, newNodes, listOf(12), 14)

        assertThat(patched.nodes.map { it.id }, equalTo(listOf(10, 12, 4, 5)))
        assertThat(patched.ownerFiles, equalTo(listOf(":b", ":a@6")))
        assertThat(patched.nextNodeId, equalTo(14))
        val b = patched.nodes.associateBy { it.label }
        assertThat(b.getValue(":b:t").successorsOf(SuccessorKind.DEPENDENCY).toList(), equalTo(listOf(10)))
        assertThat(b.getValue(":b:t").successorsOf(SuccessorKind.MUST).toList(), equalTo(listOf(12)))
        assertThat(b.getValue(":b:u").successorsOf(SuccessorKind.SHOULD).toList(), equalTo(listOf(10)))
    }

    @Test
    fun `keeps the position of the entry nodes of the project`() {
        val work = possible(WorkGraphPatch.analyze(stored, setOf(":a")))
        val newNodes = listOf(task(10, ":a:x"), task(12, ":a:t"), task(13, ":a:t2"))

        val patched = WorkGraphPatch.patch(stored, work, newNodes, listOf(12, 13), 14)

        assertThat(patched.entryNodeIds, equalTo(listOf(12, 13, 4, 5)))
    }

    @Test
    fun `drops ordering edges to tasks that are no longer scheduled and remembers them`() {
        val work = possible(WorkGraphPatch.analyze(stored, setOf(":a")))

        val patched = WorkGraphPatch.patch(stored, work, listOf(task(10, ":a:x")), emptyList(), 11)

        val bt = patched.nodes.single { it.label == ":b:t" }
        assertThat(bt.successorsOf(SuccessorKind.MUST).toList(), equalTo(emptyList()))
        assertThat(bt.unscheduledOrderingTargets, equalTo(listOf(":a:late", ":a:t")))
        assertThat(patched.entryNodeIds, equalTo(listOf(4, 5)))
    }

    @Test
    fun `refuses when a task of another project finalizes a task of the project`() {
        val index = WorkGraphIndex(
            listOf(":a", ":b"),
            listOf(task(1, ":a:x"), task(2, ":b:fin", finalizing = intArrayOf(1))),
            listOf(1, 2),
            3
        )

        assertThat(WorkGraphPatch.analyze(index, setOf(":a")), instanceOf(Analysis.NotPossible::class.java))
    }

    @Test
    fun `keeps the finalizer edges of the project to other projects and recomputes the groups`() {
        val index = WorkGraphIndex(
            listOf(":b", ":a"),
            listOf(task(1, ":b:t"), task(2, ":a:fin", finalizing = intArrayOf(1))),
            listOf(1),
            3
        )
        val work = possible(WorkGraphPatch.analyze(index, setOf(":a")))
        assertThat(work.requiredTaskPaths, equalTo(setOf(":a:fin")))
        assertThat(work.finalizedNodesOfOtherProjects.mapValues { it.value.toList() }, equalTo(mapOf(":a:fin" to listOf(1))))

        val patched = WorkGraphPatch.patch(index, work, listOf(task(10, ":a:fin", ownerFile = ":a@3")), emptyList(), 11)

        assertThat(patched.nodes.map { it.label }, equalTo(listOf(":b:t", ":a:fin")))
        val fin = patched.nodes.single { it.id == 10 }
        assertThat(fin.successorsOf(SuccessorKind.FINALIZING).toList(), equalTo(listOf(1)))
        val finalizerGroup = fin.group as IndexedGroup.Finalizer
        assertThat(finalizerGroup.finalizerNodeId, equalTo(10))
        assertThat(finalizerGroup.ordinal, equalTo(0))
        assertThat(patched.nodes.single { it.id == 1 }.group, instanceOf(IndexedGroup.Ordinal::class.java))
    }

    @Test
    fun `keeps edges of new nodes to other projects and removes the nodes that only the old nodes needed`() {
        val index = WorkGraphIndex(
            listOf(":b", ":c", ":a"),
            listOf(
                task(1, ":b:x"),
                task(2, ":c:y"),
                task(3, ":b:fin", finalizing = intArrayOf(2)),
                task(4, ":a:t", dependencies = intArrayOf(1, 2)),
                task(5, ":b:u", should = intArrayOf(2))
            ),
            listOf(4, 5),
            6
        )
        val work = possible(WorkGraphPatch.analyze(index, setOf(":a")))

        val patched = WorkGraphPatch.patch(index, work, listOf(task(10, ":a:t", dependencies = intArrayOf(1), ownerFile = ":a@6")), listOf(10), 11)

        assertThat(patched.nodes.map { it.label }, equalTo(listOf(":b:x", ":a:t", ":b:u")))
        assertThat(patched.ownerFiles, equalTo(listOf(":b", ":a@6")))
        val u = patched.nodes.single { it.label == ":b:u" }
        assertThat(u.successorsOf(SuccessorKind.SHOULD).toList(), equalTo(emptyList()))
        assertThat(u.unscheduledOrderingTargets, equalTo(listOf(":c:y")))
    }

    @Test
    fun `replaces the nodes of several projects at once`() {
        val index = WorkGraphIndex(
            listOf(":a", ":b", ":c"),
            listOf(
                task(1, ":a:x"),
                task(2, ":b:t", dependencies = intArrayOf(1)),
                task(3, ":c:t", dependencies = intArrayOf(2))
            ),
            listOf(3),
            4
        )
        val work = possible(WorkGraphPatch.analyze(index, setOf(":a", ":b")))
        assertThat(work.requiredTaskPaths, equalTo(setOf(":b:t")))

        val newNodes = listOf(task(10, ":a:x", ownerFile = ":a@4"), task(11, ":b:t", dependencies = intArrayOf(10), ownerFile = ":b@4"))
        val patched = WorkGraphPatch.patch(index, work, newNodes, emptyList(), 12)

        assertThat(patched.nodes.map { it.id }, equalTo(listOf(10, 11, 3)))
        assertThat(patched.nodes.single { it.id == 3 }.successorsOf(SuccessorKind.DEPENDENCY).toList(), equalTo(listOf(11)))
    }

    @Test
    fun `orders the entry nodes like the execution plan`() {
        val index = WorkGraphIndex(
            listOf(":a", ":b", ":c"),
            listOf(task(1, ":a:x"), task(2, ":c:t"), task(3, ":b:t")),
            listOf(1, 2, 3),
            4
        )
        val work = possible(WorkGraphPatch.analyze(index, setOf(":a", ":b")))
        val newNodes = listOf(task(10, ":a:x"), task(11, ":b:t"), task(12, ":b:u"))

        val patched = WorkGraphPatch.patch(index, work, newNodes, listOf(10, 11, 12), 13)

        assertThat(patched.entryNodeIds, equalTo(listOf(10, 11, 12, 2)))
    }

    @Test
    fun `recomputes the ordinal nodes for the new tasks of an edited project`() {
        // first second: :b:second is a producer of argument 1, so it waits for the destroyers of argument 0
        val index = WorkGraphIndex(
            listOf(":a", ":b", "ordinals"),
            listOf(
                task(1, ":a:first", prepareNodeId = 11, group = IndexedGroup.Ordinal(0)),
                task(2, ":b:first", prepareNodeId = 12, group = IndexedGroup.Ordinal(0)),
                ordinalNode(3, isDestroyer = true, ordinal = 0),
                task(4, ":b:second", dependencies = intArrayOf(3), prepareNodeId = 14, group = IndexedGroup.Ordinal(1))
            ),
            listOf(1, 2, 4),
            15
        )
        val work = possible(WorkGraphPatch.analyze(index, setOf(":a")))
        // :a:first destroys now, and :a:second is a new producer of argument 1
        val newNodes = listOf(task(20, ":a:first", prepareNodeId = 21), task(22, ":a:second", prepareNodeId = 23))
        val kinds = mapOf(":a:first" to TaskKind.DESTROYER, ":b:first" to TaskKind.NEITHER, ":a:second" to TaskKind.PRODUCER, ":b:second" to TaskKind.PRODUCER)
        val entryOrdinals = mapOf(":a:first" to 0, ":b:first" to 0, ":a:second" to 1, ":b:second" to 1)
        val newProducerLocations = ordinalNode(24, isDestroyer = false, ordinal = 0)

        val patched = WorkGraphPatch.patch(index, work, newNodes, listOf(20, 22), 25, PatchOrdinals(entryOrdinals, kinds::getValue, listOf(newProducerLocations)))

        val dependencies = patched.nodes.associate { it.label to it.successorsOf(SuccessorKind.DEPENDENCY).toList() }
        assertThat(
            dependencies,
            equalTo(
                mapOf(
                    ":a:first" to listOf(),
                    ":b:first" to listOf(),
                    "destroyer locations for task group 0" to listOf(21),
                    ":a:second" to listOf(3),
                    ":b:second" to listOf(3)
                )
            )
        )
        assertThat(patched.nodes.map { it.label }, equalTo(listOf(":a:first", ":b:first", "destroyer locations for task group 0", ":a:second", ":b:second")))
        assertThat(patched.ownerFiles.contains("ordinals"), equalTo(true))
    }

    private
    fun ordinalNode(id: Int, isDestroyer: Boolean, ordinal: Int) = IndexedNode(
        id, IndexedNodeKind.OTHER, OrdinalNodes.Key(isDestroyer, ordinal).toString(), "ordinals", null, -1,
        listOf(IntArray(0)), IndexedGroup.Ordinal(ordinal), -1, emptyList(), NodeComparatorKey.ORDINAL, 2 * ordinal + if (isDestroyer) 0 else 1
    )

    private
    fun possible(analysis: Analysis): StoredProjectWork =
        (analysis as Analysis.Possible).work

    @Suppress("LongParameterList")
    private
    fun task(
        id: Int,
        path: String,
        dependencies: IntArray = IntArray(0),
        should: IntArray = IntArray(0),
        must: IntArray = IntArray(0),
        finalizing: IntArray = IntArray(0),
        ownerFile: String = path.substringBeforeLast(':'),
        group: IndexedGroup = this.group,
        unscheduledOrderingTargets: List<String> = emptyList(),
        prepareNodeId: Int = -1
    ) = IndexedNode(
        id, IndexedNodeKind.TASK, path, ownerFile, path.substringBeforeLast(':'), prepareNodeId,
        listOf(dependencies, should, must, finalizing, IntArray(0)), group, -1, unscheduledOrderingTargets, NodeComparatorKey.LOCAL_TASK
    )

    private
    fun node(id: Int, kind: IndexedNodeKind, owner: String, dependencies: IntArray) =
        IndexedNode(id, kind, "node $id", owner, owner, -1, listOf(dependencies), group, -1)
}
