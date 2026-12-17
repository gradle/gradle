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
                task(2, ":a:e", dependencies = intArrayOf(1), group = ordinal),
                task(3, ":a:d", group = finalizer),
                task(4, ":a:f", dependencies = intArrayOf(3), finalizing = intArrayOf(1), group = finalizer)
            ),
            entries = listOf(2)
        )

        assertThat(WorkGraphRelink.differencesFromStoredGroups(index), equalTo(emptyList()))
    }

    @Test
    fun `orders finalizers after finalized nodes and keeps the given order otherwise`() {
        val index = graph(
            listOf(
                task(4, ":a:f", finalizing = intArrayOf(1)),
                task(5, ":a:other"),
                task(1, ":a:x"),
                task(2, ":a:e", dependencies = intArrayOf(1))
            ),
            entries = listOf(2, 5)
        )

        assertThat(WorkGraphRelink.relink(index).nodes.map { it.label }, equalTo(listOf(":a:other", ":a:x", ":a:f", ":a:e")))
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
        group: IndexedGroup = IndexedGroup.Default
    ) = IndexedNode(
        id, IndexedNodeKind.TASK, path, path.substringBeforeLast(':'), path.substringBeforeLast(':'), -1,
        listOf(dependencies, should, IntArray(0), finalizing, IntArray(0)), group, -1, emptyList(), NodeComparatorKey.LOCAL_TASK
    )
}
