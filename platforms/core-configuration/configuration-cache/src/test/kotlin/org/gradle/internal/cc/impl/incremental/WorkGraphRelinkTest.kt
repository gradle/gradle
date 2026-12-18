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
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test


class WorkGraphRelinkTest {

    @Test
    fun `computes the finalizer group the way the execution plan does`() {
        // :a:e -> :a:x, :a:x finalized by :a:f, :a:f -> :a:d
        val index = graph(
            listOf(
                task(1, ":a:x"),
                task(2, ":a:e", dependencies = intArrayOf(1)),
                task(3, ":a:d"),
                task(4, ":a:f", dependencies = intArrayOf(3), finalizing = intArrayOf(1))
            ),
            entries = listOf(2)
        )

        val groups = WorkGraphRelink.describeGroups(WorkGraphRelink.relink(index))

        assertThat(groups.nodeGroups, equalTo(mapOf(1 to "ordinal 0", 2 to "ordinal 0", 3 to "finalizer ':a:f'", 4 to "finalizer ':a:f'")))
        assertThat(groups.finalizerGroups, equalTo(mapOf(":a:f" to "delegate (default), ordinal 0")))
    }

    @Test
    fun `a dependency of an entry task and of a finalizer is in a composite group`() {
        // :a:e -> :a:x, :a:e -> :a:d, :a:x finalized by :a:f, :a:f -> :a:d
        val index = graph(
            listOf(
                task(1, ":a:x"),
                task(3, ":a:d"),
                task(2, ":a:e", dependencies = intArrayOf(1, 3)),
                task(4, ":a:f", dependencies = intArrayOf(3), finalizing = intArrayOf(1))
            ),
            entries = listOf(2)
        )

        val groups = WorkGraphRelink.describeGroups(WorkGraphRelink.relink(index))

        assertThat(groups.nodeGroups[3], equalTo("composite reachable true, ordinal group (ordinal 0), [finalizer ':a:f']"))
    }

    @Test
    fun `reproduces stored groups`() {
        val ordinal = IndexedGroup.Ordinal(0)
        val finalizer = IndexedGroup.Finalizer(4, IndexedGroup.Default, 0)
        val index = graph(
            listOf(
                task(1, ":a:x", group = ordinal),
                task(3, ":a:d", group = finalizer),
                task(4, ":a:f", dependencies = intArrayOf(3), finalizing = intArrayOf(1), group = finalizer),
                task(2, ":a:e", dependencies = intArrayOf(1), group = ordinal)
            ),
            entries = listOf(2)
        )

        assertThat(WorkGraphRelink.differencesFromStoredGroups(index), equalTo(emptyList()))
    }

    @Test
    fun `orders the nodes like the execution plan, with each finalizer right after the node it finalizes`() {
        val index = graph(
            listOf(
                task(4, ":a:f", finalizing = intArrayOf(1)),
                task(5, ":a:other"),
                task(1, ":a:x"),
                task(2, ":a:e", dependencies = intArrayOf(1))
            ),
            entries = listOf(2, 5)
        )

        assertThat(WorkGraphRelink.relink(index).nodes.map { it.label }, equalTo(listOf(":a:x", ":a:f", ":a:e", ":a:other")))
    }

    @Test
    fun `a node takes the ordinal of the first argument that reaches it`() {
        // argument 0: :a:z -> :a:shared, argument 1: :a:b -> :a:shared, :a:b -> :a:own, :a:z
        val index = graph(
            listOf(
                task(1, ":a:shared"),
                task(2, ":a:own"),
                task(3, ":a:z", dependencies = intArrayOf(1)),
                task(4, ":a:b", dependencies = intArrayOf(1, 2, 3))
            ),
            entries = listOf(3, 4)
        )

        val relinked = WorkGraphRelink.relink(index, mapOf(3 to 0, 4 to 1))

        assertThat(
            WorkGraphRelink.describeGroups(relinked).nodeGroups,
            equalTo(mapOf(1 to "ordinal 0", 2 to "ordinal 1", 3 to "ordinal 0", 4 to "ordinal 1"))
        )
        assertThat(relinked.nodes.map { it.label }, equalTo(listOf(":a:shared", ":a:z", ":a:own", ":a:b")))
        assertThat(relinked.entryNodeIds, equalTo(listOf(3, 4)))
    }

    @Test
    fun `an entry task of the second argument that the first reaches keeps the first ordinal`() {
        val index = graph(
            listOf(
                task(1, ":a:x"),
                task(2, ":a:e", dependencies = intArrayOf(1))
            ),
            entries = listOf(2, 1)
        )

        val relinked = WorkGraphRelink.relink(index, mapOf(2 to 0, 1 to 1))

        assertThat(WorkGraphRelink.describeGroups(relinked).nodeGroups, equalTo(mapOf(1 to "ordinal 0", 2 to "ordinal 0")))
    }

    @Test
    fun `runs the tasks of the first argument first when nothing else orders them`() {
        val index = graph(
            listOf(task(1, ":a:a"), task(2, ":a:z")),
            entries = listOf(1, 2)
        )

        assertThat(WorkGraphRelink.relink(index, mapOf(2 to 0, 1 to 1)).nodes.map { it.label }, equalTo(listOf(":a:z", ":a:a")))
        assertThat(WorkGraphRelink.relink(index, mapOf(1 to 0, 2 to 1)).nodes.map { it.label }, equalTo(listOf(":a:a", ":a:z")))
    }

    @Test
    fun `adds the destroyer locations that a producer of a later argument waits for`() {
        // clean build: :a:clean destroys in argument 0, :a:build produces in argument 1
        val index = graph(
            listOf(
                task(1, ":a:clean", prepareNodeId = 11),
                task(2, ":a:build", prepareNodeId = 12),
                ordinalNode(100, isDestroyer = true, ordinal = 0),
                ordinalNode(101, isDestroyer = false, ordinal = 0)
            ),
            entries = listOf(1, 2)
        )
        val entryOrdinals = mapOf(1 to 0, 2 to 1)
        val kinds = mapOf(":a:clean" to TaskKind.DESTROYER, ":a:build" to TaskKind.PRODUCER)
        val withoutOrdinalNodes = OrdinalNodes.withoutOrdinalNodes(index)
        val classificationOrdinals = WorkGraphRelink.relinked(withoutOrdinalNodes, entryOrdinals).classificationOrdinals
        val available = index.nodes.filter(OrdinalNodes::isOrdinalNode).associateBy(OrdinalNodes::keyOf)

        val result = WorkGraphRelink.relink(OrdinalNodes.withOrdinalNodes(withoutOrdinalNodes, classificationOrdinals, kinds::getValue, available), entryOrdinals)

        assertThat(result.nodes.map { it.label }, equalTo(listOf(":a:clean", "destroyer locations for task group 0", ":a:build")))
        assertThat(result.nodes.single { it.id == 100 }.successorsOf(SuccessorKind.DEPENDENCY).toList(), equalTo(listOf(11)))
        assertThat(result.nodes.single { it.id == 2 }.successorsOf(SuccessorKind.DEPENDENCY).toList(), equalTo(listOf(100)))
        assertThat(result.nodes.none { it.id == 101 }, equalTo(true))
    }

    @Test
    fun `adds the producer locations that a destroyer of a later argument waits for, with the chain of earlier ordinals`() {
        // build build clean: :a:build produces in argument 0, :b:build in argument 1, :a:clean destroys in argument 2
        val index = graph(
            listOf(
                task(1, ":a:build", prepareNodeId = 11),
                task(2, ":b:build", prepareNodeId = 12),
                task(3, ":a:clean", prepareNodeId = 13)
            ),
            entries = listOf(1, 2, 3)
        )
        val entryOrdinals = mapOf(1 to 0, 2 to 1, 3 to 2)
        val kinds = mapOf(":a:build" to TaskKind.PRODUCER, ":b:build" to TaskKind.PRODUCER, ":a:clean" to TaskKind.DESTROYER)
        val classificationOrdinals = WorkGraphRelink.relinked(index, entryOrdinals).classificationOrdinals
        val available = (0..1).flatMap { listOf(ordinalNode(100 + 2 * it, true, it), ordinalNode(101 + 2 * it, false, it)) }.associateBy(OrdinalNodes::keyOf)

        val result = OrdinalNodes.withOrdinalNodes(index, classificationOrdinals, kinds::getValue, available)

        val dependencies = result.nodes.associate { it.label to it.successorsOf(SuccessorKind.DEPENDENCY).toList() }
        assertThat(
            dependencies,
            equalTo(
                mapOf(
                    ":a:build" to listOf(),
                    ":b:build" to listOf(100),
                    ":a:clean" to listOf(103),
                    "producer locations for task group 1" to listOf(101, 12),
                    "producer locations for task group 0" to listOf(11),
                    "destroyer locations for task group 0" to listOf()
                )
            )
        )
    }

    @Test
    fun `drops a should-run-after edge that closes a cycle`() {
        val index = graph(
            listOf(
                task(1, ":a:x", should = intArrayOf(2)),
                task(2, ":a:y", dependencies = intArrayOf(1))
            ),
            entries = listOf(2)
        )

        val relinked = WorkGraphRelink.relink(index)

        assertThat(relinked.nodes.map { it.label }, equalTo(listOf(":a:x", ":a:y")))
        assertThat(relinked.nodes.first().successorsOf(SuccessorKind.SHOULD).toList(), equalTo(emptyList()))
    }

    @Test
    fun `rewinds to the start of a walked should-run-after edge that closes a cycle`() {
        val index = graph(
            listOf(
                task(1, ":a:first", should = intArrayOf(4)),
                task(2, ":b:first"),
                task(3, ":c:first"),
                task(4, ":b:second", dependencies = intArrayOf(1)),
                task(5, ":a:second"),
                task(6, ":c:second")
            ),
            entries = listOf(1, 2, 3, 4, 5, 6)
        )

        val relinked = WorkGraphRelink.relink(index, mapOf(1 to 0, 2 to 0, 3 to 0, 4 to 1, 5 to 1, 6 to 1))

        assertThat(relinked.nodes.map { it.label }, equalTo(listOf(":a:first", ":b:first", ":c:first", ":a:second", ":b:second", ":c:second")))
        assertThat(relinked.nodes.first().successorsOf(SuccessorKind.SHOULD).toList(), equalTo(emptyList()))
    }

    @Test
    fun `fails on a cycle of hard edges and names the tasks`() {
        val index = graph(
            listOf(
                task(1, ":a:x", dependencies = intArrayOf(3)),
                task(2, ":b:t", dependencies = intArrayOf(1)),
                task(3, ":a:fin", finalizing = intArrayOf(2))
            ),
            entries = listOf(2)
        )

        val failure = assertThrows(CircularReferenceException::class.java) { WorkGraphRelink.relink(index) }

        assertThat(failure.message, containsString(":a:x"))
        assertThat(failure.message, containsString(":b:t"))
        assertThat(failure.message, containsString(":a:fin"))
    }

    private
    fun graph(nodes: List<IndexedNode>, entries: List<Int>) =
        WorkGraphIndex(nodes.map { it.ownerFile }.distinct(), nodes, entries, nodes.maxOf { it.id } + 1)

    @Suppress("LongParameterList")
    private
    fun task(
        id: Int,
        path: String,
        dependencies: IntArray = IntArray(0),
        should: IntArray = IntArray(0),
        finalizing: IntArray = IntArray(0),
        group: IndexedGroup = IndexedGroup.Default,
        prepareNodeId: Int = -1
    ) = IndexedNode(
        id, IndexedNodeKind.TASK, path, path.substringBeforeLast(':'), path.substringBeforeLast(':'), prepareNodeId,
        listOf(dependencies, should, IntArray(0), finalizing, IntArray(0)), group, -1, emptyList(), NodeComparatorKey.LOCAL_TASK
    )

    private
    fun ordinalNode(id: Int, isDestroyer: Boolean, ordinal: Int) = IndexedNode(
        id, IndexedNodeKind.OTHER, OrdinalNodes.Key(isDestroyer, ordinal).toString(), "ordinals", null, -1,
        listOf(IntArray(0)), IndexedGroup.Ordinal(ordinal), -1, emptyList(), NodeComparatorKey.ORDINAL, 2 * ordinal + if (isDestroyer) 0 else 1
    )
}
