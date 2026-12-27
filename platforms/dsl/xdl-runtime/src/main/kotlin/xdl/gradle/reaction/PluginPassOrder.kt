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

package xdl.gradle.reaction

/**
 * The order of the plugin passes of the reaction dispatch (`docs/specs/reaction-dispatch-order.md` §5).
 *
 * Deliberate: it condenses a dependency cycle itself, and does not call `AuthorityOrder.reachability` in
 * `:xdl-defaults`, which treats the members of a cycle as peers too. This module does not depend on `:xdl-defaults`.
 */
object PluginPassOrder {

    /**
     * The plugins that are the keys of [dependsOn], in a topological order of their dependencies, dependencies first.
     * An edge `a -> b` in [dependsOn] means that `a` depends on `b`. The order is total and deterministic. Its rules:
     *
     * - The members of a dependency cycle are one component, in the order of their ids. Any other plugin is a
     *   component of its own.
     * - Each step places, among the components whose dependencies are all placed, the component whose smallest id comes
     *   first. Two unrelated plugins are then not always in the order of their ids. With `a` depending on `z`, and
     *   `b` on nothing, the order is `b`, `z`, `a`.
     *
     * The function ignores an edge to a plugin that is not a key, and so a dependency reached only through such a
     * plugin.
     */
    fun of(dependsOn: Map<String, Set<String>>): List<String> {
        val vertices = dependsOn.keys
        val deps: Map<String, Set<String>> =
            vertices.associateWith { (dependsOn[it] ?: emptySet()).filterTo(HashSet()) { d -> d in vertices } }
        val reach = transitiveClosure(vertices, deps)

        // Strongly connected components
        val componentOf = HashMap<String, Int>()
        val components = ArrayList<List<String>>()
        for (v in vertices) {
            if (v in componentOf) continue
            val members = vertices.filter { it == v || (reach.getValue(v).contains(it) && reach.getValue(it).contains(v)) }
                .sorted()
            val id = components.size
            members.forEach { componentOf[it] = id }
            components.add(members)
        }

        // Condensed graph
        val componentDeps = Array(components.size) { HashSet<Int>() }
        for ((a, bs) in deps) {
            val ca = componentOf.getValue(a)
            for (b in bs) {
                val cb = componentOf.getValue(b)
                if (ca != cb) componentDeps[ca].add(cb)
            }
        }

        // Kahn's algorithm
        // `first()` is the smallest id of a component, since its members are sorted.
        val emitted = BooleanArray(components.size)
        val order = ArrayList<String>(vertices.size)
        repeat(components.size) {
            val next = (components.indices)
                .filter { !emitted[it] && componentDeps[it].all { d -> emitted[d] } }
                .minByOrNull { components[it].first() }
                ?: error("plugin pass order: no ready component (condensed graph must be acyclic)")
            emitted[next] = true
            order.addAll(components[next])
        }
        return order
    }

    /**
     * For each of [nodes], the nodes that one edge of [edges] or more reach from it. A node reaches itself only when it
     * is on a cycle.
     */
    private fun transitiveClosure(nodes: Set<String>, edges: Map<String, Set<String>>): Map<String, Set<String>> =
        nodes.associateWith { start ->
            val acc = HashSet<String>()
            val stack = ArrayDeque<String>()
            stack.addLast(start)
            while (stack.isNotEmpty()) {
                val cur = stack.removeLast()
                for (next in edges[cur] ?: emptySet()) {
                    if (acc.add(next)) stack.addLast(next)
                }
            }
            acc
        }
}
