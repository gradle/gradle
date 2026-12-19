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

import java.util.Collections
import java.util.IdentityHashMap
import java.util.Optional
import org.gradle.api.xdl.Facade
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope
import xdl.eval.EffectiveAssociation
import xdl.eval.EffectiveContainerContribution
import xdl.eval.EffectiveDefaultsEntry
import xdl.eval.EffectiveDefinition
import xdl.eval.EffectivePoison
import xdl.eval.EffectivePrimitive
import xdl.eval.EffectiveRecord
import xdl.eval.EffectiveSequence
import xdl.eval.EffectiveValue
import xdl.eval.ExtensibleScope
import xdl.eval.QName

/**
 * The dispatch of the reactions of a [ReactionRegistry] over an [EffectiveDefinition], in the order of
 * `docs/specs/reaction-dispatch-order.md` §5. The dispatch points are the root, every activated extension and
 * every nested record value. A dispatch point fires the reactions bound to its facade class or to a supertype, such as
 * the facade of a trait of its declaration.
 *
 * The reactions fire one plugin at a time, in the order of [ReactionRegistry.passOrder]. Each plugin's pass walks the
 * definition and fires only the reactions of that plugin. The passes of a plugin's dependencies then finish
 * before its own, except within a dependency cycle. A dependency reached only through a plugin that binds no reaction
 * is an exception too ([PluginPassOrder]).
 *
 * A pass is depth-first, a node before its children, and the activated extensions of a node before its nested
 * records. At one node, a reaction bound to a less specific facade, such as a trait's, fires before one bound
 * to a more specific facade. The reactions of the concrete facade fire last.
 *
 * After the passes, the dispatcher reports to [onUnhandled] each activation, the root or an extension, at which no pass
 * fired, in tree order. An unmatched record is silent, since a record is configuration data and not an
 * activation.
 *
 * The [ReactionScope] of a reaction is a snapshot of the stack of enclosing records, which projects an ancestor only
 * when the reaction reads it. With it, a reaction navigates to its ancestors, though the tree holds no pointer to a
 * parent.
 *
 * Each pass descends only into the subtrees where its plugin matches a facade, by the facade sets of a pre-pass
 * (region "Pre-pass"). The pruning changes nothing observable. The ancestors of a fired node are on the path to it,
 * which no pass prunes. The fires, their order and their ancestor chains are then those of a walk of every node.
 */
class ReactionDispatcher(
    private val registry: ReactionRegistry,
    private val binder: FacadeBinder,
    private val onUnhandled: (QName, Any) -> Unit,
) {
    /**
     * Fires the reactions that accept [context] over [definition], then reports the unhandled activations.
     *
     * TODO: Fail with the reaction class and the location of the node when a reaction throws. Today the exception of a
     * reaction propagates out of the dispatch as it is.
     */
    fun dispatch(context: Any, definition: EffectiveDefinition) {
        val reactions = registry.reactionsByFacadeFor(context)
        Walk(reactions, context).run(definition.record)
    }

    /**
     * The state of one dispatch: its context, the [reactions] of each facade class that accept the context, and the
     * results of the pre-pass. One instance runs every plugin pass and the coverage walk.
     */
    private inner class Walk(
        private val reactions: Map<Class<*>, List<Reaction<*, *>>>,
        private val context: Any,
    ) {
        /** The records that enclose the current node, the nearest last. */
        private val ancestors = ArrayDeque<EffectiveRecord>()
        /** The results of [matchedReactionsFor], by facade class. */
        private val matchedByFacade = HashMap<Class<*>, List<Reaction<*, *>>>()

        /** The facade classes of the dispatch points in the subtree of each node, the node included, by identity. */
        private val subtreeFacades = IdentityHashMap<EffectiveRecord, Set<Class<*>>>()
        /** For each facade class of the tree, the reactions of each plugin that match it, in the order they fire in. */
        private val matchedByPluginByFacade = HashMap<Class<*>, Map<String, List<Reaction<*, *>>>>()
        /** For each plugin, the facade classes of the tree that it matches. */
        private val matchSetByPlugin = HashMap<String, MutableSet<Class<*>>>()

        fun run(root: EffectiveRecord) {
            // The activations at which a pass fired, by node identity, across every pass, for the coverage walk.
            val handled: MutableSet<EffectiveRecord> = Collections.newSetFromMap(IdentityHashMap())

            prePass(root)
            for (pluginId in registry.passOrder()) {
                val matchSet = matchSetByPlugin[pluginId] ?: continue // the plugin matches no facade of the tree
                firePass(root, pluginId, handled, matchSet)
            }
            reportUnhandled(root, handled)
        }

        // region Plugin passes
        private fun firePass(root: EffectiveRecord, pluginId: String, handled: MutableSet<EffectiveRecord>, matchSet: Set<Class<*>>) {
            fireActivation(root, pluginId, handled)
            walkChildren(root, pluginId, handled, matchSet)
        }

        private fun walkChildren(record: EffectiveRecord, pluginId: String, handled: MutableSet<EffectiveRecord>, matchSet: Set<Class<*>>) {
            ancestors.addLast(record)
            // The pass walks the extensions before the nested records
            // (`docs/specs/reaction-dispatch-order.md` §5).
            for (extension in record.activeExtensions) {
                if (subtreeMatches(extension.record, matchSet)) {
                    fireActivation(extension.record, pluginId, handled)
                    walkChildren(extension.record, pluginId, handled, matchSet)
                }
            }
            for (property in record.properties) walkValue(property.value, pluginId, handled, matchSet)
            ancestors.removeLast()
        }

        private fun walkValue(value: EffectiveValue, pluginId: String, handled: MutableSet<EffectiveRecord>, matchSet: Set<Class<*>>) {
            when (value) {
                is EffectiveRecord -> if (subtreeMatches(value, matchSet)) {
                    fireRecord(value, pluginId)
                    walkChildren(value, pluginId, handled, matchSet)
                }
                // Each arm reads a plain container and a composed one alike, by the values after the fold (see
                // `EffectiveSequence` and `EffectiveAssociation`). A poisoned entry has a null value, and holds nothing
                // to walk. The walk skips the keys of a map, which are never records.
                is EffectiveSequence -> for (element in value.values) walkValue(element, pluginId, handled, matchSet)
                is EffectiveAssociation -> for (entry in value.values) if (entry != null) walkValue(entry, pluginId, handled, matchSet)
                // A primitive and a poisoned leaf hold no record. A rule of a `[default]` list is not configuration
                // data, and its body targets another scope. A container contribution is only in the body of a rule.
                is EffectivePrimitive -> {}
                is EffectivePoison -> {}
                is EffectiveDefaultsEntry -> {}
                is EffectiveContainerContribution -> {}
            }
        }

        /** Whether the subtree of [record] holds a facade class of [matchSet]. */
        private fun subtreeMatches(record: EffectiveRecord, matchSet: Set<Class<*>>): Boolean {
            val subtree = subtreeFacades[record] ?: return false
            val (small, big) = if (subtree.size <= matchSet.size) subtree to matchSet else matchSet to subtree
            for (facadeClass in small) if (facadeClass in big) return true
            return false
        }

        /** Fires at [node], the root or an activated extension, and adds it to [handled] when a reaction fired. */
        private fun fireActivation(node: EffectiveRecord, pluginId: String, handled: MutableSet<EffectiveRecord>) =
            fireDispatchPoint(node, pluginId, handled)

        /** Fires at [node], a record value, which is not an activation and which coverage never reports. */
        private fun fireRecord(node: EffectiveRecord, pluginId: String) = fireDispatchPoint(node, pluginId, null)

        private fun fireDispatchPoint(node: EffectiveRecord, pluginId: String, handled: MutableSet<EffectiveRecord>?) {
            val facadeClass = facadeClassOf(node) ?: return
            // Absent when the plugin matches nothing at the node, which the pass visits for a descendant.
            val matched = matchedByPluginByFacade[facadeClass]?.get(pluginId) ?: return
            val data = project(facadeClass, node)
            val scope = snapshotScope()
            for (reaction in matched) {
                // `data` is an instance of the reaction's `T`, and `context` an instance of its `C`.
                @Suppress("UNCHECKED_CAST")
                (reaction as Reaction<Any, Any>).on(data, context, scope)
            }
            handled?.add(node)
        }
        // endregion

        // region Pre-pass
        // One walk before the passes, which gives each node the facade classes of its subtree, and each plugin the
        // facade classes it matches. A pass then finds its reactions at a node with two map lookups, and skips a
        // subtree where its plugin matches nothing.

        private fun prePass(root: EffectiveRecord) {
            val treeFacades = subtreeFacadesOf(root)
            for (facadeClass in treeFacades) {
                val byPlugin = LinkedHashMap<String, MutableList<Reaction<*, *>>>()
                for (reaction in matchedReactionsFor(facadeClass)) {
                    val pluginId = registry.pluginOf(reaction.javaClass) ?: continue
                    byPlugin.getOrPut(pluginId) { ArrayList() }.add(reaction)
                    matchSetByPlugin.getOrPut(pluginId) { HashSet() }.add(facadeClass)
                }
                matchedByPluginByFacade[facadeClass] = byPlugin
            }
        }

        /**
         * The facade classes of the dispatch points in the subtree of [record], [record] included. It descends as
         * [walkValue] does, so that the pruning never skips a node at which a pass would fire.
         */
        private fun subtreeFacadesOf(record: EffectiveRecord): Set<Class<*>> {
            subtreeFacades[record]?.let { return it }
            val facades = HashSet<Class<*>>()
            facadeClassOf(record)?.let { facades += it }
            for (extension in record.activeExtensions) facades += subtreeFacadesOf(extension.record)
            for (property in record.properties) collectSubtreeFacades(property.value, facades)
            subtreeFacades[record] = facades
            return facades
        }

        private fun collectSubtreeFacades(value: EffectiveValue, into: MutableSet<Class<*>>) {
            when (value) {
                is EffectiveRecord -> into += subtreeFacadesOf(value)
                is EffectiveSequence -> for (element in value.values) collectSubtreeFacades(element, into)
                is EffectiveAssociation -> for (entry in value.values) if (entry != null) collectSubtreeFacades(entry, into)
                // Nothing else holds a dispatch point (see `walkValue`).
                else -> {}
            }
        }

        /**
         * The reactions that match [facadeClass], those bound to it or to a supertype of it, the least specific first.
         * The order is that of a breadth-first walk of the supertypes from [facadeClass] up, reversed. The reactions of
         * one class keep their order in [reactions] ([ReactionRegistry.reactionsByFacadeFor]).
         */
        private fun matchedReactionsFor(facadeClass: Class<*>): List<Reaction<*, *>> =
            matchedByFacade.getOrPut(facadeClass) {
                val groups = ArrayList<List<Reaction<*, *>>>()
                val seen = HashSet<Class<*>>()
                val queue = ArrayDeque<Class<*>>()
                queue += facadeClass
                while (queue.isNotEmpty()) {
                    val type = queue.removeFirst()
                    if (!seen.add(type)) continue
                    reactions[type]?.let { groups += it }
                    type.superclass?.takeIf { it != Any::class.java }?.let { queue += it }
                    queue += type.interfaces
                }
                groups.asReversed().flatten()
            }
        // endregion

        // region Coverage walk
        /** Reports to [onUnhandled] each activation of the tree of [root] that is not in [handled], in tree order. */
        fun reportUnhandled(root: EffectiveRecord, handled: Set<EffectiveRecord>) {
            reportActivation(root, handled)
            reportChildren(root, handled)
        }

        private fun reportChildren(record: EffectiveRecord, handled: Set<EffectiveRecord>) {
            for (extension in record.activeExtensions) {
                reportActivation(extension.record, handled)
                reportChildren(extension.record, handled)
            }
            for (property in record.properties) reportValue(property.value, handled)
        }

        private fun reportValue(value: EffectiveValue, handled: Set<EffectiveRecord>) {
            when (value) {
                // A record is not an activation, and the extensions activated in its subtree are.
                is EffectiveRecord -> reportChildren(value, handled)
                is EffectiveSequence -> for (element in value.values) reportValue(element, handled)
                is EffectiveAssociation -> for (entry in value.values) if (entry != null) reportValue(entry, handled)
                // Nothing else holds an activation.
                else -> {}
            }
        }

        private fun reportActivation(node: EffectiveRecord, handled: Set<EffectiveRecord>) {
            if (node in handled) return
            val qname = qnameOf(node) ?: return
            onUnhandled(qname, context)
        }
        // endregion

        // region Reaction scope
        /**
         * The [ReactionScope] of the current dispatch point, over a copy of [ancestors], nearest first. It projects an
         * ancestor only when the reaction reads it.
         *
         * Deliberate: it copies the stack at the dispatch point, and does not read [ancestors] later. A reaction may
         * keep the scope for a Gradle callback that runs after the walk has moved on.
         */
        private fun snapshotScope(): ReactionScope {
            val nearestFirst = ancestors.toList().asReversed()
            return object : ReactionScope {
                override fun <A : Any> ancestor(facadeType: Class<A>): Optional<A> {
                    for (record in nearestFirst) {
                        val facadeClass = facadeClassOf(record) ?: continue
                        if (facadeType.isAssignableFrom(facadeClass)) {
                            // The facade is a `facadeClass`, which `facadeType` is assignable from.
                            @Suppress("UNCHECKED_CAST")
                            return Optional.of(project(facadeClass, record)) as Optional<A>
                        }
                    }
                    // An empty `Optional` holds no value of any type.
                    @Suppress("UNCHECKED_CAST")
                    return Optional.empty<Any>() as Optional<A>
                }

                override fun ancestors(): List<*> {
                    val out = ArrayList<Any>()
                    for (record in nearestFirst) {
                        val facadeClass = facadeClassOf(record) ?: continue
                        out += project(facadeClass, record)
                    }
                    return out
                }
            }
        }
        // endregion

        private fun facadeClassOf(record: EffectiveRecord): Class<out Facade>? =
            qnameOf(record)?.let { binder.facadeClassFor(it) }

        private fun project(facadeClass: Class<out Facade>, record: EffectiveRecord): Facade =
            binder.project(facadeClass, EffectiveValueNode(record))
    }

    private fun qnameOf(record: EffectiveRecord): QName? = (record.type as? ExtensibleScope)?.qname
}
