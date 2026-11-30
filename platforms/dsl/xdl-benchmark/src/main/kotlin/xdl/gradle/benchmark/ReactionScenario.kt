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

package xdl.gradle.benchmark

import bench.reaction.Audit
import bench.reaction.Audited
import bench.reaction.Hooked
import bench.reaction.Item
import bench.reaction.Root
import org.gradle.api.internal.provider.DefaultProviderFactory
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.Facade
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope
import xdl.data.ParseResult
import xdl.data.Parser
import xdl.eval.EffectiveDefinition
import xdl.eval.Evaluator
import xdl.eval.NamedSchema
import xdl.eval.QName
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import xdl.gradle.reaction.FacadeBinder
import xdl.gradle.reaction.ReactionDispatcher
import xdl.gradle.reaction.ReactionRegistry
import xdl.gradle.reaction.ReflectiveFacadeBinder

/**
 * The scenario of `ReactionDispatchBenchmark` and of [ProfileDriver]: a balanced tree of `Item` records under the root
 * `Root`, of branching [BRANCHING]. The root and every `Item` activate the extension `Audit`. The dispatch points of
 * the tree ([ReactionDispatcher]) are the root, each `Item`, and each activation of `Audit`.
 *
 * The declaration of each dispatch point carries a trait, so that a reaction can match the point through the facade
 * of its trait. Each set of reactions of [reactions] matches every dispatch point. The facades are the Java
 * interfaces of the package `bench.reaction`, the package of [SCHEMA].
 *
 * With `activateAudit` false, [config] writes the same tree with no activation of `Audit`, the tree of
 * [PluginPassScenario].
 */
object ReactionScenario {

    const val BRANCHING = 3

    val SCHEMA = """
        package bench.reaction

        trait Hooked {
          tag: String
        }

        trait Audited {
          level: Int
        }

        record Item with Hooked {
          name: String
          children: [Item]?
        }

        root Root with Hooked {
          root {
            children: [Item]?
          }
        }

        extension Audit with Audited for Hooked {
          audit {}
        }
    """.trimIndent()

    fun itemCount(depth: Int): Int {
        var total = 0
        var level = BRANCHING
        for (d in 1..depth) { total += level; level *= BRANCHING }
        return total
    }

    /**
     * The number of activations of the tree of depth [depth]. They are the root, and the activations of `Audit` in the
     * root and in each `Item`. They are the dispatch points that a dispatch can report unhandled
     * (`docs/specs/reaction-dispatch-order.md` §5).
     */
    fun activationCount(depth: Int): Int = 1 + (1 + itemCount(depth))

    fun dispatchPoints(depth: Int): Int = activationCount(depth) + itemCount(depth)

    fun config(depth: Int, activateAudit: Boolean = true): String = buildString {
        append("root {\n")
        append("  tag \"root\"\n")
        if (activateAudit) append("  audit { level 0 }\n")
        if (depth > 0) {
            append("  children [\n")
            appendForest(this, depth, "n", activateAudit)
            append("  ]\n")
        }
        append("}\n")
    }

    private fun appendForest(sb: StringBuilder, remainingDepth: Int, prefix: String, activateAudit: Boolean) {
        for (i in 0 until BRANCHING) {
            val id = "$prefix$i"
            sb.append("    { name \"$id\" tag \"$id\"")
            if (activateAudit) sb.append(" audit { level $i }")
            if (remainingDepth > 1) {
                sb.append(" children [\n")
                appendForest(sb, remainingDepth - 1, "$id-", activateAudit)
                sb.append("    ]")
            }
            sb.append(" }\n")
        }
    }

    fun definition(depth: Int, activateAudit: Boolean = true): EffectiveDefinition {
        val build = SchemaRegistry.build(listOf(NamedSchema("bench.xdls", SCHEMA)))
        val registry = (build as RegistryBuildResult.Built).registry
        val parsed = Parser.parse("bench.xdl", config(depth, activateAudit)) as ParseResult.Valid
        val result = Evaluator.evaluate(registry, parsed.file, parsed.sourceMap)
        require(result.errors.isEmpty()) { "eval errors: ${result.errors.map { it.message }}" }
        return result.definition!!
    }

    /**
     * The [ProviderFactory] that the `from` of a facade takes. [DefaultProviderFactory] is the class of the `providers`
     * service of a Gradle build, and its `provider(Callable)` returns a `DefaultProvider`, as in a build. This function
     * is the module's only use of an internal package of Gradle.
     *
     * Deliberate: the function builds the factory, and does not take it from a project of `ProjectBuilder`. In the jar
     * of the benchmarks, `ProjectBuilder` fails. Its global services read `default-imports.txt` from the module
     * `gradle-runtime-api-info` of a Gradle installation, which the jar does not hold.
     */
    fun providers(): ProviderFactory = DefaultProviderFactory()

    /**
     * The binder for the value [kind] of the `binder` parameter of the benchmarks.
     *
     * @throws IllegalStateException when [kind] is not `reflective`, `direct` or `none`.
     */
    fun binder(kind: String, providers: ProviderFactory): FacadeBinder = when (kind) {
        "reflective" -> ReflectiveFacadeBinder(providers)
        "direct" -> DirectFacadeBinder(providers)
        "none" -> NullFacadeBinder
        else -> error("unknown binder kind: $kind")
    }

    /**
     * The carrier, for [ReactionRegistry.scan], of the reactions of the value [kind] of the `reactions` parameter of
     * `ReactionDispatchBenchmark`.
     *
     * @throws IllegalStateException when [kind] is not `direct`, `trait` or `mixed`.
     */
    fun reactions(kind: String): Class<*> = when (kind) {
        "direct" -> BenchReactions::class.java
        "trait" -> TraitBenchReactions::class.java
        "mixed" -> MixedBenchReactions::class.java
        else -> error("unknown reactions kind: $kind")
    }

    /**
     * The dispatcher of the reactions of [registry] through [binder], for dispatches whose context is a [BenchContext].
     * Its callback for an unhandled activation adds to [BenchContext.acc]. A dispatch under [NullFacadeBinder], in
     * which no reaction fires, then still adds to it.
     */
    fun dispatcher(registry: ReactionRegistry, binder: FacadeBinder): ReactionDispatcher {
        return ReactionDispatcher(registry, binder) { _, ctx -> (ctx as BenchContext).acc++ }
    }

    /**
     * The number of fires of a dispatch of the tree of depth [depth], with the reactions of [reactions] for [kind],
     * under any binder but [NullFacadeBinder].
     */
    fun expectedFires(kind: String, depth: Int): Int = when (kind) {
        "mixed" -> 2 * dispatchPoints(depth)
        else -> dispatchPoints(depth)
    }
}

// region Reactions
/** The context of a dispatch of the scenarios. */
class BenchContext {
    /**
     * The result of a dispatch, which the benchmarks and [ProfileDriver] consume, so that the work of a dispatch is not
     * dead code. A reaction adds a value that it reads from its facade, and the callback of
     * [ReactionScenario.dispatcher] adds to it too.
     */
    var acc: Long = 0
    var fires: Int = 0
}

class RootReaction : Reaction<Root, BenchContext> {
    override fun on(data: Root, context: BenchContext, scope: ReactionScope) {
        context.fires++
        context.acc += data.tag().get().length
    }
}

class AuditReaction : Reaction<Audit, BenchContext> {
    override fun on(data: Audit, context: BenchContext, scope: ReactionScope) {
        context.fires++
        context.acc += data.level().get()
    }
}

class HookedReaction : Reaction<Hooked, BenchContext> {
    override fun on(data: Hooked, context: BenchContext, scope: ReactionScope) {
        context.fires++
        context.acc += data.tag().get().length
    }
}

class AuditedReaction : Reaction<Audited, BenchContext> {
    override fun on(data: Audited, context: BenchContext, scope: ReactionScope) {
        context.fires++
        context.acc += data.level().get()
    }
}

class ItemReaction : Reaction<Item, BenchContext> {
    override fun on(data: Item, context: BenchContext, scope: ReactionScope) {
        context.fires++
        context.acc += data.name().get().length
    }
}

/**
 * The reactions of the value `direct` of the `reactions` parameter of `ReactionDispatchBenchmark`, one for each facade
 * class of a dispatch point.
 */
@BindReaction(RootReaction::class)
@BindReaction(AuditReaction::class)
@BindReaction(ItemReaction::class)
class BenchReactions

/**
 * The reactions of the value `trait` of the `reactions` parameter of `ReactionDispatchBenchmark`, one for each trait
 * facade. Each dispatch point matches one of them through a supertype of its facade class. The root and each `Item`
 * match `Hooked`, and each activation of `Audit` matches `Audited`.
 */
@BindReaction(HookedReaction::class)
@BindReaction(AuditedReaction::class)
class TraitBenchReactions

/**
 * The reactions of the value `mixed` of the `reactions` parameter of `ReactionDispatchBenchmark`, those of
 * [BenchReactions] and of [TraitBenchReactions]. Two reactions fire at each dispatch point.
 */
@BindReaction(RootReaction::class)
@BindReaction(AuditReaction::class)
@BindReaction(HookedReaction::class)
@BindReaction(AuditedReaction::class)
@BindReaction(ItemReaction::class)
class MixedBenchReactions
// endregion

// region Binders
/**
 * The binder for the value `direct` of the `binder` parameter of the benchmarks, which projects the facades of the
 * scenarios with no reflection. It keys its maps as [ReflectiveFacadeBinder] keys its caches, so that the keys are not
 * a difference between the two binders.
 */
class DirectFacadeBinder(private val providers: ProviderFactory) : FacadeBinder {
    private val classByQName: Map<QName, Class<out Facade>> = mapOf(
        QName(listOf("bench", "reaction", "Root")) to Root::class.java,
        QName(listOf("bench", "reaction", "Audit")) to Audit::class.java,
        QName(listOf("bench", "reaction", "Item")) to Item::class.java,
    )
    private val factoryByClass: Map<Class<*>, (ConfigurationNode) -> Facade> = mapOf(
        Root::class.java to { n: ConfigurationNode -> Root.from(n, providers) },
        Audit::class.java to { n: ConfigurationNode -> Audit.from(n, providers) },
        Item::class.java to { n: ConfigurationNode -> Item.from(n, providers) },
    )

    override fun facadeClassFor(qname: QName): Class<out Facade>? = classByQName[qname]
    override fun project(facadeClass: Class<out Facade>, node: ConfigurationNode): Facade =
        factoryByClass.getValue(facadeClass)(node)
}

/**
 * The binder for the value `none` of the `binder` parameter of the benchmarks, which gives no facade class. Under it,
 * a dispatch takes no plugin pass, and reports every activation unhandled (`docs/specs/reaction-dispatch-order.md`
 * §5).
 */
object NullFacadeBinder : FacadeBinder {
    override fun facadeClassFor(qname: QName): Class<out Facade>? = null
    override fun project(facadeClass: Class<out Facade>, node: ConfigurationNode): Facade =
        throw UnsupportedOperationException("null binder projects nothing")
}
// endregion
