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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.eval.NamedSchema

/**
 * The equality, the hash and the `toString` of the generated value records, a refinement's record and a union's
 * wrapper records, by the rule of [xdl.gradleplugin.internal.JavaGenerator].
 */
class FacadeValueSemanticsSpec : FunSpec({

    val loader by lazy { compileAndLoad("values.xdls", VALUE_SEMANTICS_SCHEMA) }

    val port by lazy { loader.loadClass("org.example.values.Port") }
    val timeout by lazy { loader.loadClass("org.example.values.Timeout") }
    val packageName by lazy { loader.loadClass("org.example.values.PackageName") }
    val logLevel by lazy { loader.loadClass("org.example.values.LogLevel") }
    val ratio by lazy { loader.loadClass("org.example.values.Ratio") }
    val flag by lazy { loader.loadClass("org.example.values.Flag") }
    val intValue by lazy { loader.loadClass("org.example.values.Scalar\$IntValue") }
    val listValue by lazy { loader.loadClass("org.example.values.Container\$ListValue") }
    val mapValue by lazy { loader.loadClass("org.example.values.Container\$MapValue") }

    test("a refinement and a union wrapper are both Java records") {
        for (type in listOf(port, packageName, ratio, flag, intValue, listValue, mapValue)) {
            withClue(type.name) { type.isRecord shouldBe true }
        }
        // The component is the payload, with no `Provider` around it.
        port.getMethod("value").returnType.name shouldBe "int"
        ratio.getMethod("value").returnType.name shouldBe "double"
        flag.getMethod("value").returnType.name shouldBe "boolean"
        packageName.getMethod("value").returnType.name shouldBe "java.lang.String"
    }

    context("two values over equal nodes are equal, both ways, and hash alike") {
        val cases = mapOf(
            "Int refinement" to Triple(port, ScalarNode(int = 8080), ScalarNode(int = 8080)),
            "String refinement" to Triple(packageName, ScalarNode(string = "api"), ScalarNode(string = "api")),
            "Symbol refinement" to Triple(logLevel, ScalarNode(string = "info"), ScalarNode(string = "info")),
            "Float refinement" to Triple(ratio, ScalarNode(float = 0.5), ScalarNode(float = 0.5)),
            "Bool refinement" to Triple(flag, ScalarNode(bool = true), ScalarNode(bool = true)),
            "union wrapper" to Triple(intValue, ScalarNode(int = 3, branch = "Int"), ScalarNode(int = 3, branch = "Int")),
        )
        cases.forEach { (label, case) ->
            test(label) {
                val (type, a, b) = case
                val first = type.from(a)
                val second = type.from(b)
                // Two objects, so that the equality is not identity.
                (first === second) shouldBe false
                first shouldBe second
                second shouldBe first
                first.hashCode() shouldBe second.hashCode()
            }
        }
    }

    context("different values are not equal") {
        val cases = mapOf(
            "Int refinement" to Triple(port, ScalarNode(int = 8080), ScalarNode(int = 9090)),
            "String refinement" to Triple(packageName, ScalarNode(string = "api"), ScalarNode(string = "core")),
            "Symbol refinement" to Triple(logLevel, ScalarNode(string = "info"), ScalarNode(string = "debug")),
            "Float refinement" to Triple(ratio, ScalarNode(float = 0.5), ScalarNode(float = 0.25)),
            "Bool refinement" to Triple(flag, ScalarNode(bool = true), ScalarNode(bool = false)),
            "union wrapper" to Triple(intValue, ScalarNode(int = 3, branch = "Int"), ScalarNode(int = 4, branch = "Int")),
        )
        cases.forEach { (label, case) ->
            test(label) {
                val (type, a, b) = case
                (type.from(a) == type.from(b)) shouldBe false
            }
        }
    }

    // The test calls `equals(null)`, since Kotlin translates `== null` to `=== null`, which calls no `equals`.
    @Suppress("EqualsNullCall")
    test("equals(null) is false and never throws") {
        port.from(ScalarNode(int = 8080)).equals(null) shouldBe false
        packageName.from(ScalarNode(string = "api")).equals(null) shouldBe false
        intValue.from(ScalarNode(int = 3, branch = "Int")).equals(null) shouldBe false
    }

    test("a different value type with an equal payload is not equal") {
        // `Port` and `Timeout` are both refinements of `Int`.
        val aPort = port.from(ScalarNode(int = 8080))
        val aTimeout = timeout.from(ScalarNode(int = 8080))
        (aPort == aTimeout) shouldBe false
        (aTimeout == aPort) shouldBe false

        // The same for a union's wrapper of an `Int`.
        (intValue.from(ScalarNode(int = 8080, branch = "Int")) == aPort) shouldBe false
        (aPort == intValue.from(ScalarNode(int = 8080, branch = "Int"))) shouldBe false
    }

    test("a Float refinement compares by Double.compare: NaN == NaN, 0.0 != -0.0") {
        // The component of a `Float` refinement is a `double`, which `java.lang.Record.equals` compares as
        // `Double.compare` does. Of the primitive types of a generated component, it is the only one whose equality
        // differs from `==`.
        ratio.from(ScalarNode(float = Double.NaN)) shouldBe ratio.from(ScalarNode(float = Double.NaN))
        // The test asserts no hash, since the hashes of the two zeros follow from `Double.hashCode`, which the
        // generator does not choose.
        (ratio.from(ScalarNode(float = 0.0)) == ratio.from(ScalarNode(float = -0.0))) shouldBe false
    }

    test("a union's container wrappers compare structurally") {
        val a = listValue.from(IntListNode(listOf(1, 2)))
        val b = listValue.from(IntListNode(listOf(1, 2)))
        (a === b) shouldBe false
        a shouldBe b
        b shouldBe a
        a.hashCode() shouldBe b.hashCode()
        (a == listValue.from(IntListNode(listOf(1, 3)))) shouldBe false

        val m = mapValue.from(IntMapNode(mapOf("a" to 1)))
        val n = mapValue.from(IntMapNode(mapOf("a" to 1)))
        m shouldBe n
        m.hashCode() shouldBe n.hashCode()
        (m == mapValue.from(IntMapNode(mapOf("a" to 2)))) shouldBe false
        m.valueOf() shouldBe mapOf("a" to 1)
        // A list wrapper and a map wrapper of one union are of two classes.
        (a == m) shouldBe false
    }

    test("toString is record-style over the simple type name") {
        port.from(ScalarNode(int = 8080)).toString() shouldBe "Port[value=8080]"
        // See `ConfigurationNode.asString` for the value of a symbol.
        logLevel.from(ScalarNode(string = "info")).toString() shouldBe "LogLevel[value=info]"
        ratio.from(ScalarNode(float = 0.5)).toString() shouldBe "Ratio[value=0.5]"
        flag.from(ScalarNode(bool = true)).toString() shouldBe "Flag[value=true]"
        packageName.from(ScalarNode(string = "api")).toString() shouldBe "PackageName[value=api]"
        intValue.from(ScalarNode(int = 3, branch = "Int")).toString() shouldBe "IntValue[value=3]"
        listValue.from(IntListNode(listOf(1, 2))).toString() shouldBe "ListValue[value=[1, 2]]"
    }

    context("a wrapper over a foreign branch") {
        // The wrapper's equality is its component's, here a refinement record or a facade.
        val foreign by lazy { compileAndLoad(FOREIGN_VALUE_SCHEMAS) }
        val portValue by lazy { foreign.loadClass("$FOREIGN_APP.Spec\$PortValue") }
        val depValue by lazy { foreign.loadClass("$FOREIGN_APP.Spec\$DepValue") }

        test("over a refinement it compares structurally") {
            val a = portValue.from(ScalarNode(int = 8080))
            val b = portValue.from(ScalarNode(int = 8080))
            (a === b) shouldBe false
            a shouldBe b
            b shouldBe a
            a.hashCode() shouldBe b.hashCode()
            (a == portValue.from(ScalarNode(int = 9090))) shouldBe false
            a.toString() shouldBe "PortValue[value=Port[value=8080]]"
        }

        test("over a record facade it is equal iff it holds the same facade instance") {
            // See `platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3b for the equality of a facade.
            val node = RecordNode(mapOf("on" to "acme"))
            (depValue.from(node) == depValue.from(node)) shouldBe false
            val dep = foreign.loadClass("$FOREIGN_LIB.Dep").from(node)
            val ctor = depValue.declaredConstructors.single()
            ctor.newInstance(dep) shouldBe ctor.newInstance(dep)
        }
    }
})

private const val FOREIGN_LIB = "org.example.values.lib"
private const val FOREIGN_APP = "org.example.values.app"

/** A union whose named branches, a record and a refinement, are in another package. */
private val FOREIGN_VALUE_SCHEMAS = listOf(
    NamedSchema(
        "lib.xdls",
        """
            package $FOREIGN_LIB

            record Dep {
              on: String
            }

            type Port = Int where it in 1..65535
        """.trimIndent(),
    ),
    NamedSchema(
        "app.xdls",
        """
            package $FOREIGN_APP
            import $FOREIGN_LIB

            type Spec = Dep | Port | Bool
        """.trimIndent(),
    ),
)

/**
 * A schema of value types:
 *
 * - a refinement of each primitive kind, since the generator writes the component by kind;
 * - a second refinement of `Int`, with the payload type of the first;
 * - a union with a primitive branch, and a union with a list and a map branch.
 *
 * The refinement of `Symbol` has a comparison predicate, since a `Symbol` set refinement is an enum.
 */
private val VALUE_SEMANTICS_SCHEMA = """
    package org.example.values

    type Port = Int where it in 1..65535
    type Timeout = Int where it > 0
    type PackageName = String where it matches r"[a-z][a-z0-9-]*"
    type LogLevel = Symbol where it == :info
    type Ratio = Float where it in 0.0..1.0
    type Flag = Bool where it == true
    type Scalar = String | Int
    type Container = [Int] | [String: Int]

    root Cfg {
      cfg {
        port: Port
        timeout: Timeout
        name: PackageName
        level: LogLevel
        ratio: Ratio
        flag: Flag
        scalar: Scalar
        container: Container
      }
    }
""".trimIndent()
