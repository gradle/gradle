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
 * The return type of a generated accessor, a `Provider` or the facade of a record, by the rule of
 * [xdl.gradleplugin.internal.TypeRendering.property]. The spec also reads the value of an optional property that the
 * configuration omits or supplies.
 */
class AccessorShapeSpec : FunSpec({

    val loader by lazy { compileAndLoad("optional.xdls", SCHEMA) }
    val app by lazy { loader.loadClass("org.example.optional.App") }

    context("an optional property is Provider-typed, whatever its type") {
        // The test reads the compiled method, so that it also fails on the right text in the wrong file, or on an
        // erased type argument.
        val cases = mapOf(
            "record" to ("pizza" to providerOf("org.example.optional.Pizza")),
            "union" to ("spec" to providerOf("org.example.optional.Spec")),
            "refinement" to ("port" to providerOf("org.example.optional.Port")),
        )
        cases.forEach { (label, case) ->
            val (accessor, typeName) = case
            test(label) { app.getMethod(accessor).genericReturnType.typeName shouldBe typeName }
        }
    }

    context("a required property is direct only when its type is an xdl record") {
        test("record is direct") {
            app.getMethod("required").genericReturnType.typeName shouldBe "org.example.optional.Pizza"
            app.getMethod("required").returnType.name shouldBe "org.example.optional.Pizza"
        }
        test("union is a Provider") {
            app.getMethod("requiredSpec").genericReturnType.typeName shouldBe providerOf("org.example.optional.Spec")
        }
        test("refinement is a Provider") {
            app.getMethod("requiredPort").genericReturnType.typeName shouldBe providerOf("org.example.optional.Port")
        }
    }

    context("an omitted optional property yields an absent Provider") {
        // See `ConfigurationNode.findField`.
        listOf("pizza", "spec", "port").forEach { accessor ->
            test(accessor) {
                val provider = app.from(rootNode(CONFIG_MINIMAL)).provider(accessor)
                provider.isPresent shouldBe false
                provider.orNull shouldBe null
            }
        }
    }

    context("a supplied optional property yields a present Provider over its value") {
        test("record") {
            app.from(rootNode(CONFIG_FULL)).provider("pizza").get()
                .provider("name").get() shouldBe "margherita"
        }
        test("union") {
            val spec = app.from(rootNode(CONFIG_FULL)).provider("spec").get()
            // The value is the wrapper that the union's `from` chose.
            spec.javaClass.name shouldBe "org.example.optional.Spec\$StringValue"
            spec.valueOf() shouldBe "fast"
        }
        test("refinement") {
            val port = app.from(rootNode(CONFIG_FULL)).provider("port").get()
            port.javaClass.name shouldBe "org.example.optional.Port"
            port.valueOf() shouldBe 8080
        }
    }

    test("the required properties read the same whether the optional siblings are supplied or not") {
        listOf(CONFIG_MINIMAL, CONFIG_FULL).forEach { config ->
            val facade = app.from(rootNode(config))
            app.getMethod("required").invoke(facade).provider("name").get() shouldBe "base"
            facade.provider("requiredSpec").get().valueOf() shouldBe 3
            facade.provider("requiredPort").get().valueOf() shouldBe 443
        }
    }
})

private fun rootNode(config: String) = evaluatedRoot("optional.xdls", SCHEMA, config)

/** A required and an optional property of a record, of a union and of a refinement type. */
private val SCHEMA = """
    package org.example.optional

    record Pizza {
      name: String
    }

    type Spec = String | Int

    type Port = Int where it in 1..65535

    root App {
      app {
        required: Pizza
        requiredSpec: Spec
        requiredPort: Port
        pizza: Pizza?
        spec: Spec?
        port: Port?
      }
    }
""".trimIndent()

private val CONFIG_MINIMAL = """
    app {
      required { name "base" }
      requiredSpec 3
      requiredPort 443
    }
""".trimIndent()

private val CONFIG_FULL = """
    app {
      required { name "base" }
      requiredSpec 3
      requiredPort 443
      pizza { name "margherita" }
      spec "fast"
      port 8080
    }
""".trimIndent()
