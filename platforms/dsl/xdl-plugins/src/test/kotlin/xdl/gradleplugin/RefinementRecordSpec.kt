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

/**
 * The values of refinement records and of unions, and the arity of a generated `from`, read from an evaluated
 * configuration through [xdl.gradle.reaction.EffectiveValueNode]. [FacadeValueSemanticsSpec] checks the equality of
 * the value records over stub nodes, and [AccessorShapeSpec] the return type of each accessor.
 */
class RefinementRecordSpec : FunSpec({

    val loader by lazy { compileAndLoad("refine.xdls", SCHEMA) }
    val app by lazy { loader.loadClass("org.example.refine.App") }

    test("a refinement-typed property reads as a present Provider over the record") {
        val facade = app.from(rootNode(CONFIG))
        val port = facade.provider("port").get()
        port.javaClass.name shouldBe "org.example.refine.Port"
        port.javaClass.isRecord shouldBe true
        port.valueOf() shouldBe 8080
        port.toString() shouldBe "Port[value=8080]"
    }

    test("two evaluations of the same config give equal records") {
        // The equality is that of the record, since two evaluations share no object.
        val first = app.from(rootNode(CONFIG)).provider("port").get()
        val second = app.from(rootNode(CONFIG)).provider("port").get()
        (first === second) shouldBe false
        first shouldBe second
        first.hashCode() shouldBe second.hashCode()
        (first == app.from(rootNode(CONFIG_OTHER)).provider("port").get()) shouldBe false
    }

    context("a union-typed property is a Provider whose value is the branch the config picked") {
        test("a value union dispatches to the refinement record") {
            val spec = app.from(rootNode(CONFIG)).provider("spec").get()
            spec.javaClass.name shouldBe "org.example.refine.Port"
            spec.valueOf() shouldBe 443
        }
        test("a value union dispatches to the wrapper record") {
            val spec = app.from(rootNode(CONFIG_OTHER)).provider("spec").get()
            spec.javaClass.name shouldBe "org.example.refine.Spec\$StringValue"
            spec.valueOf() shouldBe "anything"
        }
        test("a mixed union dispatches to the record facade") {
            val out = app.from(rootNode(CONFIG)).provider("out").get()
            out.javaClass.name shouldBe "org.example.refine.FileSink\$Impl\$"
            out.provider("path").get() shouldBe "/tmp/log"
        }
        test("the same mixed union dispatches to its wrapper record on the other config") {
            val out = app.from(rootNode(CONFIG_OTHER)).provider("out").get()
            out.javaClass.name shouldBe "org.example.refine.Out\$StringValue"
            out.valueOf() shouldBe "stdout"
        }
    }

    test("from arity follows what the type reaches") {
        // See `TypeRendering.needsProviders`.
        loader.loadClass("org.example.refine.Port").fromArity() shouldBe 1
        loader.loadClass("org.example.refine.Spec").fromArity() shouldBe 1
        loader.loadClass("org.example.refine.Out").fromArity() shouldBe 2
        loader.loadClass("org.example.refine.FileSink").fromArity() shouldBe 2
        // A list of `Port` reads each element with the one-argument `from`; see `TypeRendering.extractor`.
        val ports = app.from(rootNode(CONFIG)).provider("ports").get() as List<*>
        ports.map { it!!.valueOf() } shouldBe listOf(80, 443)
    }
})

private fun rootNode(config: String) = evaluatedRoot("refine.xdls", SCHEMA, config)

/**
 * A refinement at a property, in a list and in a union of values, a union of a record and a primitive, and the record.
 * One configuration reaches all of them.
 */
private val SCHEMA = """
    package org.example.refine

    record FileSink {
      path: String
    }

    type Port = Int where it in 1..65535

    type Spec = Port | String
    type Out = FileSink | String

    root App {
      app {
        port: Port
        ports: [Port]
        spec: Spec
        out: Out
        sink: FileSink
      }
    }
""".trimIndent()

private val CONFIG = """
    app {
      port 8080
      ports [80, 443]
      spec 443
      out { path "/tmp/log" }
      sink { path "/var/log" }
    }
""".trimIndent()

private val CONFIG_OTHER = """
    app {
      port 9090
      ports [80, 443]
      spec "anything"
      out "stdout"
      sink { path "/var/log" }
    }
""".trimIndent()
