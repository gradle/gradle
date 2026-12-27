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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.eval.NamedSchema

/**
 * The dispatch of a generated union's `from` on the label of a value's branch, for each kind of branch. A test
 * evaluates a configuration, reads a value through the runtime's `EffectiveValueNode`, and passes it to the `from` of
 * the compiled facade. The labels are the contract of `ConfigurationNode.resolvedBranch()` in `:xdl-api`.
 *
 * Two sides write the labels, the generator and the runtime (`docs/specs/union-branches.md` §4). A golden test reads
 * only the generator's, so this test runs both. When the two differ, `from` throws from its `default` arm.
 *
 * Every kind of branch is here, since all share one `switch`, and a wrong label of one kind would pass the tests of the
 * others. The tests also read the arity of each `from` ([xdl.gradleplugin.internal.TypeRendering.needsProviders]).
 */
class UnionBranchDispatchSpec : FunSpec({

    val loader by lazy { compileAndLoad("dispatch.xdls", SCHEMA) }
    fun load(simple: String) = loader.loadClass("$PKG.$simple")
    fun facadeFor(union: String, property: String): Any = load(union).from(rootNode().field(property))

    test("every primitive kind dispatches to its own wrapper and reads its value") {
        // The two sides take a label from two different enums (`docs/specs/union-branches.md` §5).
        val cases = listOf(
            "asString" to ("StringValue" to "plain"),
            "asInt" to ("IntValue" to 42),
            "asBool" to ("BoolValue" to true),
            "asFloat" to ("FloatValue" to 1.5),
            "asSymbol" to ("SymbolValue" to "sym"),
        )
        for ((property, expected) in cases) {
            val (wrapper, value) = expected
            val facade = facadeFor("Spec", property)
            facade.javaClass.name shouldBe "$PKG.Spec\$$wrapper"
            facade.valueOf() shouldBe value
        }
    }

    test("a list-branch value dispatches to the ListValue wrapper and reads its elements") {
        val facade = facadeFor("Spec", "asList")
        facade.javaClass.name shouldBe "$PKG.Spec\$ListValue"
        facade.valueOf() shouldBe listOf(1, 2, 3)
    }

    test("a map-branch value dispatches to the MapValue wrapper and reads its entries") {
        val facade = facadeFor("Spec", "asMap")
        facade.javaClass.name shouldBe "$PKG.Spec\$MapValue"
        facade.valueOf() shouldBe mapOf("a" to true, "b" to false)
    }

    test("a record branch dispatches to its own facade") {
        val record = facadeFor("Spec", "asRecord")
        record.javaClass.name shouldBe "$PKG.Dep\$Impl\$"
        record.provider("on").get() shouldBe "acme"
    }

    test("a list-of-records branch projects its elements as record facades") {
        // One read runs the dispatch and the `from` of each element.
        val deps = load("Deps").from(rootNode().field("deps"))
        deps.javaClass.name shouldBe "$PKG.Deps\$ListValue"
        val elements = deps.valueOf() as List<*>
        elements.map { it!!.provider("on").get() } shouldBe listOf("core", "extras")
    }

    test("a branch reached through an alias over a refinement dispatches on the alias name") {
        // The label is `AliasedPort` (`docs/specs/union-branches.md` §2.2).
        val port = facadeFor("Refined", "refinedPort")
        port.javaClass.name shouldBe "$PKG.Port"
        port.valueOf() shouldBe 8080
    }

    test("an alias over a Symbol set enum dispatches on the alias name too") {
        val level = facadeFor("Refined", "refinedLevel")
        level.javaClass.name shouldBe "$PKG.Level"
        level.toString() shouldBe "quiet"
    }

    test("a branch reached through an alias over a record dispatches on the record's own name") {
        // See `docs/specs/union-branches.md` §2.2.
        val dep = facadeFor("Aliased", "aliasedRecord")
        dep.javaClass.name shouldBe "$PKG.Dep\$Impl\$"
        dep.provider("on").get() shouldBe "via-alias"
    }

    test("a nested union alias is flattened: its leaves dispatch on the outer union directly") {
        // See `docs/specs/union-branches.md` §4.
        val int = facadeFor("Outer", "outerInt")
        int.javaClass.name shouldBe "$PKG.Outer\$IntValue"
        int.valueOf() shouldBe 7

        val bool = facadeFor("Outer", "outerBool")
        bool.javaClass.name shouldBe "$PKG.Outer\$BoolValue"
        bool.valueOf() shouldBe true
    }

    test("from arity follows what each branch reaches") {
        // See `TypeRendering.needsProviders`. `Spec` has a `Dep` branch, and `Deps` reaches `Dep` only through its
        // containers.
        fun arity(name: String) = load(name).fromArity()
        arity("Spec") shouldBe 2
        arity("Spec\$StringValue") shouldBe 1
        arity("Spec\$ListValue") shouldBe 1
        arity("Spec\$MapValue") shouldBe 1
        arity("Dep") shouldBe 2

        arity("Deps") shouldBe 2
        arity("Deps\$ListValue") shouldBe 2
        arity("Deps\$MapValue") shouldBe 2

        // A refinement, an enum, and unions over them, through an alias or not.
        arity("Refined") shouldBe 1
        arity("Port") shouldBe 1
        arity("Level") shouldBe 1
        arity("Outer") shouldBe 1
    }

    context("a branch the union cannot permit") {
        // Foreign branches (see `NamedBranchCarrier`), whose labels do not change.
        val foreignLoader by lazy { compileAndLoad(FOREIGN_SCHEMAS) }
        fun foreign(simple: String) = foreignLoader.loadClass(simple)
        fun wrapped(union: String, property: String): Any =
            foreign("$APP.$union").from(foreignRoot().field(property))

        test("a cross-package record branch dispatches to its wrapper, which holds the facade itself") {
            val wrapper = wrapped("Spec", "dep")
            wrapper.javaClass.name shouldBe "$APP.Spec\$DepValue"
            // See `wrapperValue` in `JavaGenerator.kt`.
            val dep = wrapper.valueOf()!!
            dep.javaClass.name shouldBe "$LIB.Dep\$Impl\$"
            dep.provider("on").get() shouldBe "acme"
        }

        test("a cross-package refinement branch dispatches to its wrapper and reads its value") {
            val wrapper = wrapped("Spec", "port")
            wrapper.javaClass.name shouldBe "$APP.Spec\$PortValue"
            wrapper.valueOf()!!.javaClass.name shouldBe "$LIB.Port"
            wrapper.valueOf()!!.valueOf() shouldBe 8080
        }

        test("a cross-package enum branch dispatches to its wrapper too") {
            val wrapper = wrapped("Levels", "level")
            wrapper.javaClass.name shouldBe "$APP.Levels\$LevelValue"
            wrapper.valueOf().toString() shouldBe "quiet"
        }

        test("the foreign branch type is not a subtype of the union") {
            // See `NamedBranchCarrier`.
            foreign("$APP.Spec").isAssignableFrom(foreign("$LIB.Dep")) shouldBe false
            foreign("$APP.Spec").isAssignableFrom(foreign("$LIB.Port")) shouldBe false
            foreign("$APP.Levels").isAssignableFrom(foreign("$LIB.Level")) shouldBe false
        }

        test("a wrapper's from arity is its payload's") {
            // See `Branch.Carried` in `JavaGenerator.kt`.
            foreign("$APP.Spec").fromArity() shouldBe 2
            foreign("$APP.Spec\$DepValue").fromArity() shouldBe 2
            foreign("$APP.Spec\$PortValue").fromArity() shouldBe 1
            foreign("$APP.Levels").fromArity() shouldBe 1
            foreign("$APP.Levels\$LevelValue").fromArity() shouldBe 1
        }
    }

    context("a branch type named `value`") {
        // A schema type named `value`, which a wrapper's component obscures (see
        // `docs/specs/generated-java-names.md` §3.4). The compilation shows that the generated code compiles, and the
        // values read back show that the extraction names the type and not the component.
        val valueLoader by lazy { compileAndLoad(VALUE_SCHEMAS) }
        fun valued(simple: String) = valueLoader.loadClass(simple)
        fun branch(union: String, property: String): Any =
            valued("$VALUE_APP.$union").from(valueRoot().field(property))

        test("a list branch over a type named `value` projects its elements") {
            val wrapper = branch("Choice", "list")
            wrapper.javaClass.name shouldBe "$VALUE_APP.Choice\$ListValue"
            (wrapper.valueOf() as List<*>).map { it!!.provider("n").get() } shouldBe listOf(1, 2)
        }

        test("a map branch over a type named `value` projects its entries") {
            val wrapper = branch("Choice", "map")
            wrapper.javaClass.name shouldBe "$VALUE_APP.Choice\$MapValue"
            val entries = wrapper.valueOf() as Map<*, *>
            entries.keys shouldBe setOf("a")
            entries["a"]!!.provider("n").get() shouldBe 3
        }

        test("a foreign branch named `value` holds the foreign facade itself") {
            // The obscured type is the payload, and the wrapper's name comes from the label (`foreignWrapperName` in
            // `JavaGenerator.kt`).
            val wrapper = branch("Foreign", "foreign")
            wrapper.javaClass.name shouldBe "$VALUE_APP.Foreign\$valueValue"
            wrapper.valueOf()!!.provider("m").get() shouldBe "remote"
        }
    }

    context("a default-package branch type named `value`") {
        // The default package has no qualified spelling (see `docs/specs/generated-java-names.md` §3.4).
        val loader by lazy { compileAndLoad("app.xdls", DEFAULT_PACKAGE_VALUE_SCHEMA) }
        fun branch(property: String): Any = loader.loadClass("Choice").from(defaultPackageValueRoot().field(property))

        test("a list branch over a default-package type named `value` projects its elements") {
            val wrapper = branch("list")
            wrapper.javaClass.name shouldBe "Choice\$ListValue"
            (wrapper.valueOf() as List<*>).map { it!!.provider("n").get() } shouldBe listOf(1, 2)
        }

        test("a map branch over a default-package type named `value` projects its entries") {
            val wrapper = branch("map")
            wrapper.javaClass.name shouldBe "Choice\$MapValue"
            val entries = wrapper.valueOf() as Map<*, *>
            entries.keys shouldBe setOf("a")
            entries["a"]!!.provider("n").get() shouldBe 3
        }
    }
})

private const val PKG = "org.example.dispatch"

/** The root of [CONFIG], evaluated, as the runtime's `ConfigurationNode` that a facade reads. */
private fun rootNode() = evaluatedRoot("dispatch.xdls", SCHEMA, CONFIG)

private val SCHEMA = """
    package org.example.dispatch

    record Dep {
      on: String
    }

    type Spec = String | Int | Bool | Float | Symbol | [Int] | [String: Bool] | Dep

    type Deps = [Dep] | [String: Dep]

    type Port = Int where it in 1..65535
    type Level = Symbol where it in [:quiet, :loud]

    type AliasedPort = Port
    type AliasedLevel = Level
    type AliasedDep = Dep

    type Refined = AliasedPort | AliasedLevel | Bool

    type Aliased = AliasedDep | String

    type Inner = Int | String
    type Outer = Inner | Bool

    root App {
      app {
        asString: Spec
        asInt: Spec
        asBool: Spec
        asFloat: Spec
        asSymbol: Spec
        asList: Spec
        asMap: Spec
        asRecord: Spec
        deps: Deps
        refinedPort: Refined
        refinedLevel: Refined
        aliasedRecord: Aliased
        outerInt: Outer
        outerBool: Outer
      }
    }
""".trimIndent()

private const val LIB = "org.example.foreign.lib"
private const val APP = "org.example.foreign.app"

/**
 * Two packages, so that the branches of `Spec` and `Levels` are types their unions cannot permit. The branches are a
 * record, a refinement and a `Symbol` set, one for each Java shape of a named branch.
 */
private val FOREIGN_SCHEMAS = listOf(
    NamedSchema(
        "lib.xdls",
        """
            package $LIB

            record Dep {
              on: String
            }

            type Port = Int where it in 1..65535
            type Level = Symbol where it in [:quiet, :loud]
        """.trimIndent(),
    ),
    NamedSchema(
        "app.xdls",
        """
            package $APP
            import $LIB

            type Spec = Dep | Port | Bool
            type Levels = Level | String

            root App {
              app {
                dep: Spec
                port: Spec
                level: Levels
              }
            }
        """.trimIndent(),
    ),
)

private fun foreignRoot() = evaluatedRoot(
    FOREIGN_SCHEMAS,
    """
        app {
          dep { on "acme" }
          port 8080
          level :quiet
        }
    """.trimIndent(),
)

private const val VALUE_LIB = "org.example.valued.lib"
private const val VALUE_APP = "org.example.valued.app"

/**
 * A record named `value`, the name of a wrapper's component, as a list branch's element, a map branch's value and a
 * foreign branch's payload. The type of the branch of `Foreign` is in another package, which makes the branch foreign
 * ([xdl.gradleplugin.internal.NamedBranchCarrier]).
 */
private val VALUE_SCHEMAS = listOf(
    NamedSchema(
        "lib.xdls",
        """
            package $VALUE_LIB

            record value {
              m: String
            }
        """.trimIndent(),
    ),
    NamedSchema(
        "app.xdls",
        """
            package $VALUE_APP
            import $VALUE_LIB

            record value {
              n: Int
            }

            type Choice = [value] | [String: value] | Int

            type Foreign = $VALUE_LIB.value | Bool

            root App {
              app {
                list: Choice
                map: Choice
                foreign: Foreign
              }
            }
        """.trimIndent(),
    ),
)

private fun valueRoot() = evaluatedRoot(
    VALUE_SCHEMAS,
    """
        app {
          list [{ n 1 }, { n 2 }]
          map [a: { n 3 }]
          foreign { m "remote" }
        }
    """.trimIndent(),
)

/**
 * The record named `value` in the default package, in one document, since a named package cannot reference a type of
 * the default package (`README.md`, "Packages"). Only the container wrappers hold it
 * ([xdl.gradleplugin.internal.NamedBranchCarrier]).
 */
private val DEFAULT_PACKAGE_VALUE_SCHEMA = """
    record value {
      n: Int
    }

    type Choice = [value] | [String: value] | Int

    root App {
      app {
        list: Choice
        map: Choice
      }
    }
""".trimIndent()

private fun defaultPackageValueRoot() = evaluatedRoot(
    "app.xdls",
    DEFAULT_PACKAGE_VALUE_SCHEMA,
    """
        app {
          list [{ n 1 }, { n 2 }]
          map [a: { n 3 }]
        }
    """.trimIndent(),
)

private val CONFIG = """
    app {
      asString "plain"
      asInt 42
      asBool true
      asFloat 1.5
      asSymbol :sym
      asList [1, 2, 3]
      asMap [a: true, b: false]
      asRecord { on "acme" }
      deps [{ on "core" }, { on "extras" }]
      refinedPort 8080
      refinedLevel :quiet
      aliasedRecord { on "via-alias" }
      outerInt 7
      outerBool true
    }
""".trimIndent()
