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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.ExtensionFacade
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope
import org.gradle.api.xdl.RootFacade
import kotlin.random.Random
import xdl.data.ParseResult as DataParseResult
import xdl.data.Parser as DataParser
import xdl.eval.EffectiveDefinition
import xdl.eval.EffectiveDefinitionDumper
import xdl.eval.Evaluator
import xdl.eval.NamedSchema
import xdl.eval.QName
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry

/**
 * The independence of the dispatch from the layout of a configuration (`docs/specs/reaction-dispatch-order.md` §4).
 * Each layout shuffles the siblings in every body. The tests assert that each gives the identity layout's dump of the
 * effective definition, trace of the fires and unhandled activations, byte for byte.
 *
 * Deliberate: a layout keeps the order of the elements of a list and of the entries of a map, which is part of the
 * value (§2).
 */
class DispatchOrderPermutationSpec : FunSpec({

    val schema = """
        trait Hooked
        trait Audited

        root App with Hooked {
          app {
            version: Int
            name: String
            db: Db
            pool: [Node]
            byName: [String: Node]
          }
        }

        record Db with Hooked {
          url: String
          replica: Node
        }

        record Node {
          host: String
        }

        extension Metrics for Hooked {
          metrics {
            port: Int
            sink: Node
          }
        }

        extension Tracing with Audited for Hooked {
          tracing {
            endpoint: String
          }
        }

        extension Audit for Hooked {
          audit {
            level: Int
          }
        }
    """.trimIndent()

    // The identity layout.
    val root = Block(
        "app",
        listOf(
            Leaf("version 1"),
            Leaf("name \"svc\""),
            Block(
                "db",
                listOf(
                    Leaf("url \"jdbc:x\""),
                    Block("replica", listOf(Leaf("host \"r\""))),
                    Block(
                        "metrics",
                        listOf(Leaf("port 9"), Block("sink", listOf(Leaf("host \"m\"")))),
                    ),
                    Block("audit", listOf(Leaf("level 2"))),
                ),
            ),
            // `pool` and `byName` are each one `Leaf`, so that no layout reorders their elements. `byName` is an op
            // record, which makes it a composed map.
            Leaf("pool [{ host \"a\" }, { host \"b\" }]"),
            Leaf("byName { put [\"x\": { host \"c\" }, \"y\": { host \"d\" }, \"z\": { host \"e\" }] }"),
            Block("metrics", listOf(Leaf("port 8"), Block("sink", listOf(Leaf("host \"s\""))))),
            Block("tracing", listOf(Leaf("endpoint \"t\""))),
            Block("audit", listOf(Leaf("level 1"))),
        ),
    )

    // Each seed is a shuffled layout, since the identity layout is `rng = null`.
    val seeds = 1..24

    val binder = StubBinder(
        mapOf(
            "App" to facade(::PermAppFacade),
            "Db" to facade(::PermDbFacade),
            "Node" to facade(::PermNodeFacade),
            "Metrics" to facade(::PermMetricsFacade),
            "Tracing" to facade(::PermTracingFacade),
            "Audit" to facade(::PermAuditFacade),
        )
    )

    val registry = ReactionRegistry.scan(PermReactions::class.java)

    fun evaluate(source: String): EffectiveDefinition {
        val build = SchemaRegistry.build(listOf(NamedSchema("perm.xdls", schema)))
        check(build is RegistryBuildResult.Built) { "schema build failed: $build" }
        val parsed = DataParser.parse("perm.xdl", source)
        check(parsed is DataParseResult.Valid) { "parse failed for rendered layout:\n$source\n\nerror: $parsed" }
        val result = Evaluator.evaluate(build.registry, parsed.file, parsed.sourceMap)
        check(result.errors.isEmpty()) {
            "eval errors for rendered layout:\n$source\n\nerrors: ${result.errors.map { it.message }}"
        }
        return result.definition!!
    }

    // The trace and the unhandled activations of one dispatch of `definition` with `reactions`.
    fun traceDispatch(reactions: ReactionRegistry, definition: EffectiveDefinition): Pair<List<String>, List<String>> {
        PermutationLog.reset()
        val unhandled = mutableListOf<String>()
        ReactionDispatcher(reactions, binder, { qname: QName, _: Any -> unhandled += qname.last })
            .dispatch(StubProject(), definition)
        return PermutationLog.invocations.toList() to unhandled.toList()
    }

    // The dump, the trace and the unhandled activations of the layout `source`.
    fun runLayout(source: String): Triple<String, List<String>, List<String>> {
        val definition = evaluate(source)
        val dump = EffectiveDefinitionDumper.dump(definition)
        val (trace, unhandled) = traceDispatch(registry, definition)
        return Triple(dump, trace, unhandled)
    }

    val (identityDump, identityTrace, identityUnhandled) = runLayout(render(root, "", rng = null))

    test("identity layout fires every dispatch point exactly once (non-vacuity)") {
        // Deliberate: the test does not assert the order, which the next test compares across layouts.
        identityTrace shouldContainExactlyInAnyOrder listOf(
            "App:1",                          // the root
            "Hooked@PermAppFacade",            // the trait of `App`
            "Db:jdbc:x",                       // `app.db`
            "Hooked@PermDbFacade",             // the trait of `Db`
            // `db.replica`
            "Node:r<-[PermDbFacade,PermAppFacade]",
            // the `metrics` of `db`
            "Metrics:9<-[PermDbFacade,PermAppFacade]",
            // `db.metrics.sink`, in the body of the extension
            "Node:m<-[PermMetricsFacade,PermDbFacade,PermAppFacade]",
            // the elements of `pool`, and the values of `byName` in the order of its entries
            "Node:a<-[PermAppFacade]",
            "Node:b<-[PermAppFacade]",
            "Node:c<-[PermAppFacade]",
            "Node:d<-[PermAppFacade]",
            "Node:e<-[PermAppFacade]",
            // the `metrics` of the root
            "Metrics:8<-[PermAppFacade]",
            // `app.metrics.sink`
            "Node:s<-[PermMetricsFacade,PermAppFacade]",
            "Tracing:t",                        // the `tracing` of the root
            "Audited@PermTracingFacade",         // the trait of `Tracing`
        )
        // The configuration activates `Audit` on the root and on `db`, and no reaction is bound to it.
        identityUnhandled shouldBe listOf("Audit", "Audit")
    }

    test("effective-definition dump and dispatch trace are identical across every shuffled layout") {
        for (seed in seeds) {
            val source = render(root, "", Random(seed))
            val (dump, trace, unhandled) = runLayout(source)
            withClue("seed=$seed rendered layout:\n$source") {
                dump shouldBe identityDump
                trace shouldBe identityTrace
                unhandled shouldBe identityUnhandled
            }
        }
    }

    test("dispatch is identical however the carriers were scanned (pass order follows ids, not scan order)") {
        // Three carriers, three plugins with no dependency. The order of the scan stands for the order in which a
        // build applies the plugins.
        val carriers = listOf(
            PermCarrierA::class.java, PermCarrierB::class.java, PermCarrierC::class.java,
        )
        val source = render(root, "", rng = null)

        fun run(order: List<Class<*>>): Pair<List<String>, List<String>> {
            val scanned = ReactionRegistry.scan(*order.toTypedArray())
            val definition = evaluate(source)
            return traceDispatch(scanned, definition)
        }

        val baseline = run(carriers)
        for (seed in 1..8) {
            withClue("scan order seed=$seed") {
                run(carriers.shuffled(Random(seed))) shouldBe baseline
            }
        }
    }
})

// region Shuffleable chunk model
/** A part of a configuration that [render] writes: a [Leaf], one line, or a [Block], whose body a layout shuffles. */
private sealed interface Chunk
private class Leaf(val text: String) : Chunk
private class Block(val head: String, val body: List<Chunk>) : Chunk

/**
 * The text of [chunk], indented by [indent]. One [rng] serves every level of the recursion, so that a seed gives one
 * layout at every depth.
 */
private fun render(chunk: Chunk, indent: String, rng: Random?): String = when (chunk) {
    is Leaf -> "$indent${chunk.text}"
    is Block -> {
        val body = if (rng != null) chunk.body.shuffled(rng) else chunk.body
        buildString {
            append(indent).append(chunk.head).append(" {\n")
            for (c in body) {
                append(render(c, "$indent  ", rng))
                append("\n")
            }
            append(indent).append("}")
        }
    }
}
// endregion

// region Facades
// Written by hand, with the supertypes of the generated facades.

interface HookedFacade : org.gradle.api.xdl.Facade
interface AuditedFacade : org.gradle.api.xdl.Facade

class PermAppFacade(private val node: ConfigurationNode) : RootFacade, HookedFacade {
    val version: Int get() = node.field("version").asInt()
}

class PermDbFacade(private val node: ConfigurationNode) : org.gradle.api.xdl.Facade, HookedFacade {
    val url: String get() = node.field("url").asString()
}

class PermNodeFacade(private val node: ConfigurationNode) : org.gradle.api.xdl.Facade {
    val host: String get() = node.field("host").asString()
}

class PermMetricsFacade(private val node: ConfigurationNode) : ExtensionFacade {
    val port: Int get() = node.field("port").asInt()
}

class PermTracingFacade(private val node: ConfigurationNode) : ExtensionFacade, AuditedFacade {
    val endpoint: String get() = node.field("endpoint").asString()
}

/** The facade of `Audit`, to which no reaction is bound, so that its two activations are unhandled. */
class PermAuditFacade(private val node: ConfigurationNode) : ExtensionFacade
// endregion

// region Reaction log and reactions
// Deliberate: the reactions write to `PermutationLog`, and not to `ReactionLog`, which belongs to
// `ReactionDispatcherSpec`.

object PermutationLog {
    val invocations = mutableListOf<String>()
    fun reset() { invocations.clear() }
}

class PermAppReaction : Reaction<PermAppFacade, StubProject> {
    override fun on(data: PermAppFacade, context: StubProject, scope: ReactionScope) {
        PermutationLog.invocations += "App:${data.version}"
    }
}

class PermDbReaction : Reaction<PermDbFacade, StubProject> {
    override fun on(data: PermDbFacade, context: StubProject, scope: ReactionScope) {
        PermutationLog.invocations += "Db:${data.url}"
    }
}

class PermNodeReaction : Reaction<PermNodeFacade, StubProject> {
    override fun on(data: PermNodeFacade, context: StubProject, scope: ReactionScope) {
        PermutationLog.invocations += "Node:${data.host}<-[${ancestorChain(scope)}]"
    }
}

class PermMetricsReaction : Reaction<PermMetricsFacade, StubProject> {
    override fun on(data: PermMetricsFacade, context: StubProject, scope: ReactionScope) {
        PermutationLog.invocations += "Metrics:${data.port}<-[${ancestorChain(scope)}]"
    }
}

class PermTracingReaction : Reaction<PermTracingFacade, StubProject> {
    override fun on(data: PermTracingFacade, context: StubProject, scope: ReactionScope) {
        PermutationLog.invocations += "Tracing:${data.endpoint}"
    }
}

class PermHookedReaction : Reaction<HookedFacade, StubProject> {
    override fun on(data: HookedFacade, context: StubProject, scope: ReactionScope) {
        PermutationLog.invocations += "Hooked@${data::class.simpleName}"
    }
}

class PermAuditedReaction : Reaction<AuditedFacade, StubProject> {
    override fun on(data: AuditedFacade, context: StubProject, scope: ReactionScope) {
        PermutationLog.invocations += "Audited@${data::class.simpleName}"
    }
}

@BindReaction(PermAppReaction::class)
@BindReaction(PermDbReaction::class)
@BindReaction(PermNodeReaction::class)
@BindReaction(PermMetricsReaction::class)
@BindReaction(PermTracingReaction::class)
@BindReaction(PermHookedReaction::class)
@BindReaction(PermAuditedReaction::class)
class PermReactions

@BindReaction(PermAppReaction::class)
@BindReaction(PermHookedReaction::class)
class PermCarrierA

@BindReaction(PermDbReaction::class)
@BindReaction(PermNodeReaction::class)
class PermCarrierB

@BindReaction(PermMetricsReaction::class)
@BindReaction(PermTracingReaction::class)
@BindReaction(PermAuditedReaction::class)
class PermCarrierC
// endregion
