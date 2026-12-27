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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import xdl.data.ParseResult as DataParseResult
import xdl.data.Parser as DataParser
import xdl.eval.CleanMapEntry
import xdl.eval.CompositionElement
import xdl.eval.CompositionOp
import xdl.eval.CompositionOrigin
import xdl.eval.ContainerContribution
import xdl.eval.EffectiveComposedList
import xdl.eval.EffectiveComposedMap
import xdl.eval.EffectiveContainerContribution
import xdl.eval.EffectiveDefinition
import xdl.eval.EffectivePoison
import xdl.eval.EffectivePrimitive
import xdl.eval.ElementProvenance
import xdl.eval.Evaluator
import xdl.eval.ListDescriptor
import xdl.eval.NamedSchema
import xdl.eval.PoisonContributor
import xdl.eval.PoisonedMapEntry
import xdl.eval.PrimitiveKind
import xdl.eval.PrimitiveValue
import xdl.eval.RegistryBuildResult
import xdl.eval.RemovedElement
import xdl.eval.RemovedEntry
import xdl.eval.ResolvedList
import xdl.eval.ResolvedMap
import xdl.eval.ResolvedPrimitive
import xdl.eval.SchemaRegistry

/**
 * The accessors of [EffectiveValueNode], over a definition that the evaluator builds, and over nodes built by hand
 * that a configuration with no defaults cannot produce.
 */
class EffectiveValueNodeSpec : FunSpec({

    // TODO: Test `asFloat` as the other accessors are tested. Today no test reads it.

    val schema = """
        trait HasName { name: String }

        type Port = Int where it in 1..65535

        record Dep { group: String }
        record StdoutSink { color: Bool }
        record FileSink { path: String }
        type Sink = StdoutSink | FileSink
        type Mode = Bool | Port
        type Spec = String | [Int] | [String: Bool]

        root App with HasName {
          app {
            version: Int
            kind: Symbol
            flags: [String]
            env: [String: Int]
            deps: [Dep]
            port: Port
            output: Sink
            explicitMode: Mode
            defaultedMode: Mode = 8080
            listSpec: Spec
            mapSpec: Spec
            stringSpec: Spec
            maybeName: String?
            maybeDep: Dep?

            // The composed containers (`docs/specs/composable-defaults-spec.md` §5 and §6). Each is optional, so that
            // the cases above need no value for it. The configuration writes most of them as an operation record, from
            // which the evaluator builds a composed node with no defaults.
            flagOps: [String]?
            envOps: [String: Int]?
            depOps: [Dep]?
            sinkOps: [Sink]?
            portOps: [Port]?
            portMap: [String: Port]?
            depMap: [String: Dep]?
            modeOps: [Mode]?
            modeMap: [String: Mode]?
            groups: [String: [String]]?
            groupOps: [String: [String]]?
            matrix: [[String]]?
            absentOps: [String]?
          }
        }
    """.trimIndent()

    val config = """
        app {
          name "lib"
          version 17
          kind :release
          flags ["a", "b"]
          env ["x": 1, "y": 2]
          deps [{ group "g1" }, { group "g2" }]
          port 8080
          output { color true }
          explicitMode 443
          listSpec [1, 2]
          mapSpec [a: true]
          stringSpec "plain"

          flagOps { prepend ["a"] append ["z"] }
          envOps { put [x: 1] }
          depOps { append [{ group "g" }] }
          sinkOps { append [{ color true }, { path "p" }] }
          portOps { append [80, 443] }
          portMap { put [a: 80] }
          depMap { put [a: { group "g" }] }
          modeOps { append [true, 443] }
          modeMap { put [a: 443, b: false] }
          groups [a: { append ["x", "y"] }]
          groupOps { put [a: { append ["x", "y"] }] }
          matrix [["p", "q"]]
        }
    """.trimIndent()

    fun rootNode(): EffectiveValueNode {
        val build = SchemaRegistry.build(listOf(NamedSchema("s.xdls", schema)))
        check(build is RegistryBuildResult.Built) { "schema build failed: $build" }
        val parsed = DataParser.parse("c.xdl", config) as DataParseResult.Valid
        val result: xdl.eval.EvaluationResult = Evaluator.evaluate(build.registry, parsed.file, parsed.sourceMap)
        check(result.errors.isEmpty()) { "eval errors: ${result.errors.map { it.message }}" }
        return EffectiveValueNode((result.definition as EffectiveDefinition).record)
    }

    test("scalar accessors read primitives, with Symbol surfacing as String") {
        val node = rootNode()
        node.field("name").asString() shouldBe "lib"      // a property of the trait `HasName`
        node.field("version").asInt() shouldBe 17
        node.field("kind").asString() shouldBe "release"  // a `Symbol`
        node.field("port").asInt() shouldBe 8080          // a refinement of `Int`
    }

    test("list and map accessors project each child node") {
        val node = rootNode()
        node.field("flags").asList { it.asString() } shouldBe listOf("a", "b")
        node.field("env").asMap({ it.asString() }, { it.asInt() }) shouldBe mapOf("x" to 1, "y" to 2)
        node.field("deps").asList { it.field("group").asString() } shouldBe listOf("g1", "g2")
    }

    test("nested record and union-branch resolution") {
        val node = rootNode()
        node.field("output").resolvedBranch() shouldBe "StdoutSink"
        node.field("output").field("color").asBool() shouldBe true
    }

    test("a refinement union branch resolves by alias on BOTH the config and the default path") {
        // The configuration sets `explicitMode`, and the default of the schema sets `defaultedMode`.
        val node = rootNode()
        node.field("explicitMode").resolvedBranch() shouldBe "Port"
        node.field("defaultedMode").resolvedBranch() shouldBe "Port"
    }

    test("a list/map union branch resolves by SHAPE") {
        // See `UnionBranchLabels`.
        val node = rootNode()
        node.field("listSpec").resolvedBranch() shouldBe "[]"
        node.field("mapSpec").resolvedBranch() shouldBe "[:]"
        // A primitive branch of the same union.
        node.field("stringSpec").resolvedBranch() shouldBe "String"
    }

    test("findField is the optional-presence channel") {
        val node = rootNode()
        node.findField("name").isPresent shouldBe true
        node.findField("maybeName").isPresent shouldBe false  // unsupplied optional leaf
        node.findField("maybeDep").isPresent shouldBe false   // unsupplied optional record
        // An optional list that the configuration does not set is absent, and not empty.
        node.findField("absentOps").isPresent shouldBe false
    }

    context("composed containers") {
        // The composed containers are written here in the configuration with op records, which the evaluator composes
        // with no defaults. This module does not depend on `:xdl-defaults`.

        test("a composed list reads through asList exactly like a plain list") {
            val node = rootNode()
            node.field("flagOps").asList { it.asString() } shouldBe listOf("a", "z")
        }

        test("a composed map reads through asMap exactly like a plain map") {
            val node = rootNode()
            node.field("envOps").asMap({ it.asString() }, { it.asInt() }) shouldBe mapOf("x" to 1)
        }

        test("records compose as list elements and as map values, and read as sub-nodes") {
            val node = rootNode()
            node.field("depOps").asList { it.field("group").asString() } shouldBe listOf("g")
            node.field("depMap").asMap({ it.asString() }, { it.field("group").asString() }) shouldBe mapOf("a" to "g")
        }

        test("a refinement/union element resolves by branch alias inside a container, composed and plain") {
            // Refinement and primitive branches, as elements of lists and values of maps.
            val node = rootNode()
            node.field("portOps").asList { it.resolvedBranch() } shouldBe listOf("Port", "Port")
            node.field("modeOps").asList { it.resolvedBranch() } shouldBe listOf("Bool", "Port")
            node.field("portMap").asMap({ it.asString() }, { it.resolvedBranch() }) shouldBe mapOf("a" to "Port")
            node.field("modeMap").asMap({ it.asString() }, { it.resolvedBranch() }) shouldBe mapOf("a" to "Port", "b" to "Bool")
            // Record branches of the same union, in composed element position.
            node.field("sinkOps").asList { it.resolvedBranch() } shouldBe listOf("StdoutSink", "FileSink")
        }

        test("nested containers read through at runtime, composed at either level") {
            // `groups` is a plain map of composed lists, `groupOps` a composed map of composed lists, and `matrix` a
            // plain list of plain lists.
            val node = rootNode()
            val inner = { n: org.gradle.api.xdl.ConfigurationNode -> n.asList { it.asString() } }
            node.field("groups").asMap({ it.asString() }, inner) shouldBe mapOf("a" to listOf("x", "y"))
            node.field("groupOps").asMap({ it.asString() }, inner) shouldBe mapOf("a" to listOf("x", "y"))
            node.field("matrix").asList(inner) shouldBe listOf(listOf("p", "q"))
        }
    }

    context("node shapes unreachable from a config-only fixture, hand-built") {
        // The shapes that the fixture, a configuration evaluated with no defaults and no error, cannot hold:
        //
        // - a removed element, which takes two descriptors (`Reaches` in `ContainerFold.kt`);
        // - a poison, which comes with an error of the evaluation (`EffectiveValueNode`).

        val stringType = ResolvedPrimitive(PrimitiveKind.String)
        val listType = ResolvedList(stringType)
        val mapType = ResolvedMap(stringType, stringType)
        fun str(v: String): EffectivePrimitive = EffectivePrimitive(PrimitiveValue.Str(v), stringType, 0, 0)
        val origin = CompositionOrigin.Contribution("d.xdl", "settings", 0)
        val contributors = listOf(PoisonContributor("a.xdl"), PoisonContributor("b.xdl"))

        test("asList returns exactly the post-fold survivors — a removed element is absent") {
            // One survivor and one removed element. A misread here gives a wrong list and no error, unlike the other
            // misreads of this context, which throw.
            val composed = EffectiveComposedList(
                elements = listOf(CompositionElement(str("keep"), ElementProvenance(origin, CompositionOp.APPEND))),
                removed = listOf(RemovedElement(str("gone"), removedBy = origin, addedBy = origin)),
                type = listType, loc = 0, endLoc = 0,
            )
            val read = EffectiveValueNode(composed).asList { it.asString() }
            read shouldBe listOf("keep")
            read.contains("gone") shouldBe false
        }

        test("asMap returns exactly the post-fold survivors — a removed entry is absent") {
            val composed = EffectiveComposedMap(
                entries = listOf(CleanMapEntry(str("keep"), str("v"), ElementProvenance(origin, CompositionOp.PUT))),
                removed = listOf(RemovedEntry(str("gone"), removedBy = origin, addedBy = origin)),
                type = mapType, loc = 0, endLoc = 0,
            )
            val read = EffectiveValueNode(composed).asMap({ it.asString() }, { it.asString() })
            read shouldBe mapOf("keep" to "v")
            read.containsKey("gone") shouldBe false
        }

        test("a poisoned map entry refuses to materialize, naming the conflict") {
            val composed = EffectiveComposedMap(
                entries = listOf(PoisonedMapEntry(str("k"), contributors, "two incomparable values")),
                removed = emptyList(), type = mapType, loc = 0, endLoc = 0,
            )
            val thrown = shouldThrow<IllegalStateException> {
                EffectiveValueNode(composed).asMap({ it.asString() }, { it.asString() })
            }
            thrown.message!! shouldContain "two incomparable values"
            thrown.message!! shouldContain "a.xdl"
        }

        test("a poisoned leaf refuses to construct a node at all (eager fail)") {
            val poison = EffectivePoison(contributors, "two incomparable values", stringType, 0, 0)
            val thrown = shouldThrow<IllegalStateException> { EffectiveValueNode(poison) }
            thrown.message!! shouldContain "two incomparable values"
        }

        test("an EffectiveContainerContribution is refused by every accessor") {
            // TODO: Assert that `asBool` and `asFloat` refuse the node too. Today the test calls 6 of the 9
            // accessors, and `resolvedBranch()` returns `"[]"` for the node, from its declared type.
            //
            // The node is the source of a rule, and not a value (see `EffectiveContainerContribution`).
            val node = EffectiveValueNode(
                EffectiveContainerContribution(ContainerContribution.OfList(ListDescriptor(), listType), 0, 0)
            )
            shouldThrow<IllegalStateException> { node.asList { it.asString() } }
            shouldThrow<IllegalStateException> { node.asMap({ it.asString() }, { it.asString() }) }
            shouldThrow<IllegalStateException> { node.field("anything") }
            shouldThrow<IllegalStateException> { node.findField("anything") }
            shouldThrow<IllegalStateException> { node.asString() }
            shouldThrow<IllegalStateException> { node.asInt() }
        }
    }
})
