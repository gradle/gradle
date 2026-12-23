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

import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.PluginDefaults
import org.gradle.api.xdl.Reaction
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType

/**
 * The dispatch table of the reactions of the applied carriers, which [scan] builds once from their `@BindReaction`
 * annotations (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3). It holds one instance of each reaction
 * class, under its context type and its facade type. It holds the plugin of each reaction and the order of the
 * plugin passes too, which [ReactionDispatcher] reads. The contract of [Reaction] guarantees nothing about its
 * instances.
 */
class ReactionRegistry private constructor(
    private val byContext: Map<Class<*>, Map<Class<*>, List<Reaction<*, *>>>>,
    private val passOrderList: List<String>,
    private val reactionPluginByClass: Map<Class<*>, String>,
) {
    /** The order of the plugin passes, over the plugins that bind a reaction ([PluginPassOrder]). */
    internal fun passOrder(): List<String> = passOrderList

    /**
     * The plugin of [reactionClass]: the `pluginId` of the `@PluginDefaults` of the carrier that binds it, or the class
     * name of a carrier with none. A reaction that several plugins bind belongs to the first of them in
     * [passOrder]. It is null for a class that no carrier binds.
     */
    internal fun pluginOf(reactionClass: Class<*>): String? = reactionPluginByClass[reactionClass]
    /**
     * The reactions of each facade class, from every binding whose context type accepts [context]. [ReactionDispatcher]
     * reads it once for each dispatch, whose context is fixed.
     *
     * TODO: Keep the binding order of the reactions of one facade across context types. Today the view merges the
     * context types in the order of a `HashMap`, which depends on hash codes. The reactions of one facade, bound under
     * two context types that accept [context], are then grouped by context type.
     */
    internal fun reactionsByFacadeFor(context: Any): Map<Class<*>, List<Reaction<*, *>>> {
        val matching = byContext.entries.filter { it.key.isInstance(context) }
        return when (matching.size) {
            0 -> emptyMap()
            1 -> matching[0].value
            else -> {
                val merged = HashMap<Class<*>, MutableList<Reaction<*, *>>>()
                for ((_, byFacade) in matching) {
                    for ((facadeType, reactions) in byFacade) {
                        merged.getOrPut(facadeType) { ArrayList() }.addAll(reactions)
                    }
                }
                merged
            }
        }
    }

    companion object {
        /**
         * The table of the `@BindReaction` annotations of [carriers].
         *
         * @throws IllegalStateException when a reaction class breaks one of these rules:
         *   - it is no enum and has no instance field in its hierarchy;
         *   - it implements `Reaction<T, C>`, itself or through a superclass, with a class for each type argument.
         * @throws NoSuchMethodException when a reaction class has no constructor with no arguments.
         */
        fun scan(vararg carriers: Class<*>): ReactionRegistry {
            val table = HashMap<Class<*>, HashMap<Class<*>, MutableList<Reaction<*, *>>>>()
            // This function registers a reaction class only at its first binding, so that it fires once. Several
            // plugins can bind one shared reaction, and a carrier can repeat a binding. The table keeps the order of
            // the first bindings. Two classes of one name from two classloaders both register, since `registered` keys
            // a reaction by its `Class`.
            val registered = HashMap<Class<*>, Reaction<*, *>>()
            // `bindersByReaction` records the plugin of every binding, a repeated one included, for `pluginOf`.
            val bindersByReaction = LinkedHashMap<Class<*>, LinkedHashSet<String>>()
            val dependsOnByPlugin = LinkedHashMap<String, LinkedHashSet<String>>()
            for (carrier in carriers) {
                val pluginDefaults: PluginDefaults? = carrier.getAnnotation(PluginDefaults::class.java)
                val pluginId = pluginDefaults?.pluginId ?: carrier.name
                val bindings = carrier.getAnnotationsByType(BindReaction::class.java)
                for (bind in bindings) {
                    val reactionClass: Class<out Reaction<*, *>> = bind.value.java
                    bindersByReaction.getOrPut(reactionClass) { LinkedHashSet() }.add(pluginId)
                    if (reactionClass in registered) continue
                    requireStateless(carrier, reactionClass)
                    val types = typeArgsOf(reactionClass)
                    val reaction = instantiate(reactionClass)
                    registered[reactionClass] = reaction
                    // TODO: Make the order of the reactions of a pass independent of the order of the scan. Today a
                    // reaction takes the place of its first binding in the scan, which follows the plugin application
                    // order. Plugin `x` binds `Q` then `B`, and plugin `y` binds `B`. When the scan meets `y` first,
                    // `B` fires before `Q` in the pass of `x`.
                    table.getOrPut(types.context) { HashMap() }
                        .getOrPut(types.facade) { ArrayList() }
                        .add(reaction)
                }
                // TODO: Order the passes by the dependencies of every applied carrier. Today only a carrier that binds
                // a reaction gives its dependencies. A dependency reached only through a plugin that binds none then
                // does not order the passes. With `a` depending on `b`, and `b` on `c`, where `b` binds no reaction,
                // the pass of `a` can run before the pass of `c`.
                if (bindings.isNotEmpty()) {
                    dependsOnByPlugin.getOrPut(pluginId) { LinkedHashSet() }
                        .addAll(pluginDefaults?.dependsOn?.asList().orEmpty())
                }
            }
            val passOrder = PluginPassOrder.of(dependsOnByPlugin)
            val rank = passOrder.withIndex().associate { (i, id) -> id to i }
            val reactionPlugin = bindersByReaction.mapValues { (_, ids) -> ids.minBy { rank.getValue(it) } }
            return ReactionRegistry(table, passOrder, reactionPlugin)
        }

        /**
         * Rejects [reactionClass], bound by [carrier], with an `IllegalStateException` when it is an enum or declares
         * an instance field anywhere in its class hierarchy. A static field passes, and static state stays the
         * author's responsibility.
         *
         * The check fails the application of the plugin, with the carrier and the field in its message. State would
         * otherwise show as interference between projects that dispatch in parallel
         * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.7).
         *
         * Deliberate: the check is the presence of a field, and not its mutability. Whether the graph that a field
         * reaches is mutable is undecidable, and a `final` field of a mutable type is state too.
         *
         * Deliberate: a synthetic field counts too. The capture fields of javac, such as `this$0` and `val$x`, hold
         * the state that the check is for.
         */
        private fun requireStateless(carrier: Class<*>, reactionClass: Class<*>) {
            if (reactionClass.isEnum) {
                error(
                    "carrier ${carrier.name} binds reaction ${reactionClass.name}, which is an enum — " +
                        "the runtime constructs reaction instances itself, so a reaction must be a " +
                        "concrete class with a zero-argument constructor"
                )
            }
            var current: Class<*>? = reactionClass
            while (current != null && current != Any::class.java) {
                for (field in current.declaredFields) {
                    if (Modifier.isStatic(field.modifiers)) continue
                    error(
                        "carrier ${carrier.name} binds reaction ${reactionClass.name}, which declares " +
                            "instance field '${field.name}'" +
                            (if (current == reactionClass) "" else " (inherited from ${current.name})") +
                            " — reactions must be stateless: make the field static, or compute the " +
                            "value inside on()"
                    )
                }
                current = current.superclass
            }
        }

        private fun instantiate(reactionClass: Class<out Reaction<*, *>>): Reaction<*, *> {
            val constructor = reactionClass.getDeclaredConstructor()
            constructor.isAccessible = true
            return constructor.newInstance()
        }

        /**
         * The type arguments of the `Reaction<T, C>` that [reactionClass], or a superclass of it, implements directly.
         */
        private fun typeArgsOf(reactionClass: Class<*>): ReactionTypes {
            var current: Class<*>? = reactionClass
            while (current != null) {
                for (generic in current.genericInterfaces) {
                    if (generic is ParameterizedType && generic.rawType == Reaction::class.java) {
                        val args = generic.actualTypeArguments
                        val facadeType = args[0] as? Class<*>
                            ?: error("reaction ${reactionClass.name} has a non-concrete facade type")
                        val contextType = args[1] as? Class<*>
                            ?: error("reaction ${reactionClass.name} has a non-concrete context type")
                        return ReactionTypes(facade = facadeType, context = contextType)
                    }
                }
                current = current.superclass
            }
            error("${reactionClass.name} does not implement Reaction<T, C>")
        }
    }
}

/** The type arguments of the `Reaction<T, C>` of a reaction, [facade] for `T` and [context] for `C`. */
private class ReactionTypes(val facade: Class<*>, val context: Class<*>)
