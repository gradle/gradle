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

package xdl.gradleplugin

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.gradle.api.xdl.ConfigurationNode
import java.lang.reflect.InvocationTargetException

/**
 * The Java enum that the generator writes for a `Symbol` set refinement (`renderSymbolEnum` in `JavaGenerator.kt`),
 * with constants named by [xdl.gradleplugin.internal.EnumConstantNames]. The spec also checks the record it writes for
 * a refinement of `Symbol` by another predicate. The values come from an evaluated configuration, so that the spec
 * checks the two `switch`es of the enum against the symbols that the evaluator gives.
 */
class EnumRefinementSpec : FunSpec({

    val loader by lazy { compileAndLoad("enums.xdls", SCHEMA) }
    val logLevel by lazy { loader.loadClass("org.example.enums.LogLevel") }
    val app by lazy { loader.loadClass("org.example.enums.App") }

    test("the compiled type is an enum whose constants are the mapped members, in order") {
        // See `enumMembers` in `JavaGenerator.kt` for the order, and `EnumConstantNames` for the names.
        logLevel.isEnum shouldBe true
        logLevel.enumConstants.map { (it as Enum<*>).name } shouldContainExactly
            listOf("trace", "debug", "for_", "rejectAll", "a_b")
    }

    test("toString is the bare xdl symbol while name() stays the Java identifier") {
        // See `renderSymbolEnum` in `JavaGenerator.kt` for what `toString` returns.
        val byName = logLevel.enumConstants.associateBy { (it as Enum<*>).name }
        byName.getValue("trace").toString() shouldBe "trace"
        byName.getValue("debug").toString() shouldBe "debug"
        byName.getValue("for_").toString() shouldBe "for"
        (byName.getValue("for_") as Enum<*>).name shouldBe "for_"
        byName.getValue("rejectAll").toString() shouldBe "reject-all"
        (byName.getValue("rejectAll") as Enum<*>).name shouldBe "rejectAll"
        byName.getValue("a_b").toString() shouldBe "a.b"
        (byName.getValue("a_b") as Enum<*>).name shouldBe "a_b"
    }

    test("a mapped symbol round-trips: config symbol to constant to symbol") {
        // The test runs `from` and `toString`, the two `switch`es of the enum, over values of the evaluator, for the
        // symbols that the mapping changes.
        val facade = app.from(rootNode(CONFIG_MAPPED))
        val level = facade.provider("level").get()
        (level as Enum<*>).name shouldBe "rejectAll"
        level.toString() shouldBe "reject-all"

        val levels = facade.provider("levels").get() as List<*>
        levels.map { (it as Enum<*>).name } shouldContainExactly listOf("a_b", "rejectAll")
        levels.map { it.toString() } shouldContainExactly listOf("a.b", "reject-all")
    }

    context("an enum-typed property reads as a Provider leaf") {
        // See `TypeRendering.property`.
        test("required, through the evaluated value") {
            val facade = app.from(rootNode(CONFIG_FULL))
            app.getMethod("level").genericReturnType.typeName shouldBe providerOf("org.example.enums.LogLevel")
            facade.provider("level").get().toString() shouldBe "for"
        }
        test("optional and supplied") {
            app.from(rootNode(CONFIG_FULL)).provider("fallback").get().toString() shouldBe "trace"
        }
        test("optional and omitted is an absent Provider") {
            val provider = app.from(rootNode(CONFIG_MINIMAL)).provider("fallback")
            provider.isPresent shouldBe false
            provider.orNull shouldBe null
        }
        test("a list of them projects through the enum's own from, as a method ref") {
            val levels = app.from(rootNode(CONFIG_FULL)).provider("levels").get() as List<*>
            levels.map { it.toString() } shouldContainExactly listOf("debug", "for")
        }
        test("an enum keys a map, read through the same one-argument from") {
            // See `docs/specs/map-key-types.md` §1 for a refinement as a map key. The keys are the two members that
            // the mapping changes.
            app.getMethod("byMode").genericReturnType.typeName shouldBe
                providerOf("java.util.Map<org.example.enums.LogLevel, java.lang.String>")
            val byMode = app.from(rootNode(CONFIG_MAPPED)).provider("byMode").get() as Map<*, *>
            byMode.entries.associate { (k, v) -> (k as Enum<*>).name to v } shouldBe
                mapOf("rejectAll" to "r", "a_b" to "ab")
            byMode.keys.map { it.toString() } shouldContainExactly listOf("reject-all", "a.b")
        }
    }

    test("a union dispatches a symbol value to the enum constant and a string to the wrapper") {
        // See `ConfigurationNode.resolvedBranch` for the label of the enum's branch.
        val facade = app.from(rootNode(CONFIG_FULL))
        val asSymbol = facade.provider("spec").get()
        asSymbol.javaClass.isEnum shouldBe true
        asSymbol.toString() shouldBe "debug"

        val asString = facade.provider("plainSpec").get()
        asString.javaClass.name shouldBe "org.example.enums.Spec\$StringValue"
        asString.valueOf() shouldBe "anything"
    }

    test("from over a symbol outside the set throws IllegalStateException") {
        // A stub node stands for a plugin author's call of `LogLevel.from`, since the evaluator gives no symbol outside
        // the set.
        val from = logLevel.getMethod("from", ConfigurationNode::class.java)
        val thrown = shouldThrow<InvocationTargetException> { from.invoke(null, ScalarNode(string = "nope", branch = "Symbol")) }
        (thrown.cause is IllegalStateException) shouldBe true
        thrown.cause!!.message shouldBe "unexpected LogLevel symbol: nope"
    }

    test("a non-set Symbol refinement in the same schema is a record, not an enum") {
        val locked = loader.loadClass("org.example.enums.Locked")
        locked.isRecord shouldBe true
        locked.isEnum shouldBe false
        locked.interfaces.map { it.name }.shouldBeEmpty()
        locked.fromArity() shouldBe 1
        app.getMethod("mode").genericReturnType.typeName shouldBe providerOf("org.example.enums.Locked")
        app.from(rootNode(CONFIG_FULL)).provider("mode").get().valueOf() shouldBe "on"
    }
})

private fun rootNode(config: String) = evaluatedRoot("enums.xdls", SCHEMA, config)

/**
 * A `Symbol` set refinement with a reserved member, `:for`, and two members that the mapping changes, at four property
 * positions and as a union branch. The schema also has a refinement of `Symbol` by another predicate.
 */
private val SCHEMA = """
    package org.example.enums

    type LogLevel = Symbol where it in [:trace, :debug, :for, :reject-all, :a.b]
    type Locked = Symbol where it == :on

    type Spec = LogLevel | String

    root App {
      app {
        level: LogLevel
        fallback: LogLevel?
        levels: [LogLevel]
        byMode: [LogLevel: String]
        spec: Spec
        plainSpec: Spec
        mode: Locked
      }
    }
""".trimIndent()

private val CONFIG_MINIMAL = """
    app {
      level :trace
      levels []
      byMode [:]
      spec :debug
      plainSpec "anything"
      mode :on
    }
""".trimIndent()

private val CONFIG_FULL = """
    app {
      level :for
      fallback :trace
      levels [:debug, :for]
      byMode [:debug: "d", :for: "f"]
      spec :debug
      plainSpec "anything"
      mode :on
    }
""".trimIndent()

/** The configuration with the two members that the mapping changes, written as in the schema. */
private val CONFIG_MAPPED = """
    app {
      level :reject-all
      levels [:a.b, :reject-all]
      byMode [:reject-all: "r", :a.b: "ab"]
      spec :debug
      plainSpec "anything"
      mode :on
    }
""".trimIndent()
