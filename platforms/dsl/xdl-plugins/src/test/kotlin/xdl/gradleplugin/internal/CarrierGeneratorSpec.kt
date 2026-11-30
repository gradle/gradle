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

package xdl.gradleplugin.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import xdl.data.ParseResult
import xdl.data.Parser
import xdl.eval.NamedSchema
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import xdl.gradle.BootstrapSchemas

/** The carrier that [CarrierGenerator] writes for a plugin descriptor: its path, its class and its annotations. */
class CarrierGeneratorSpec : FunSpec({

    // Only the bootstrap, with `PluginDescriptor`, the root that the generator reads a descriptor against.
    val registry = when (val result = SchemaRegistry.build(BootstrapSchemas.all())) {
        is RegistryBuildResult.Built -> result.registry
        is RegistryBuildResult.Errors -> error("bootstrap schema failed to build: ${result.errors}")
    }

    fun carrier(pluginId: String, src: String, dependsOn: List<String> = emptyList()): CarrierGenerator.Carrier {
        val parsed = Parser.parse("$pluginId.xdl", src)
        check(parsed is ParseResult.Valid) { "parse failed: $parsed" }
        return CarrierGenerator.generate(pluginId, parsed.file, src, dependsOn, registry)
    }

    test("carries id, normalized defaults, authority, and reaction bindings") {
        val src = """
            plugin {
              reactions [:com.example.FooReaction, :com.example.BarReaction]
              defaults [
                fixtureProject { name "from-foo" }
              ]
            }
        """.trimIndent()
        val c = carrier("com.example.foo", src, dependsOn = listOf("com.example.base"))

        c.path shouldBe "xdl/generated/plugins/ComExampleFooPlugin.java"
        c.source shouldContain "package xdl.generated.plugins;"
        c.source shouldContain
            "public class ComExampleFooPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings>"
        c.source shouldContain "pluginId = \"com.example.foo\""
        // The `defaults` member starts with the slot, and not with the `reactions` line before it.
        c.source shouldContain "defaults = \"defaults ["
        c.source shouldContain "dependsOn = {\"com.example.base\"}"
        c.source shouldContain "@org.gradle.api.xdl.BindReaction(com.example.FooReaction.class)"
        c.source shouldContain "@org.gradle.api.xdl.BindReaction(com.example.BarReaction.class)"
    }

    test("a descriptor headed by its qualified block name still carries its defaults and presets") {
        // See `PluginDescriptor.host`.
        val src = """
            xdl.gradle.bootstrap.plugin {
              presets [
                fooLib: fixtureProject { name "from-foo-preset" }
              ]
              defaults [
                fixtureProject { name "from-foo" }
              ]
            }
        """.trimIndent()
        val c = carrier("com.example.foo", src)

        c.source shouldContain "defaults = \"defaults ["
        c.source shouldContain "presets = \"presets ["
    }

    test("multiple dependsOn entries are carried in the order given") {
        val c = carrier("com.example.foo", "plugin {\n}\n", dependsOn = listOf("com.example.alpha", "com.example.zeta"))

        c.source shouldContain "dependsOn = {\"com.example.alpha\", \"com.example.zeta\"}"
    }

    test("a plugin with no defaults or reactions still carries its id") {
        val c = carrier("com.example.leaf", "plugin {\n}\n")

        c.source shouldContain "pluginId = \"com.example.leaf\""
        c.source shouldContain "defaults = \"\""
        c.source shouldContain "presets = \"\""
        c.source shouldNotContain "dependsOn"
        c.source shouldNotContain "@org.gradle.api.xdl.BindReaction"
    }

    test("carries a normalized presets table alongside defaults") {
        // The `presets` slot, as the first test carries the `defaults` slot (`docs/specs/presets-spec.md` §9).
        val src = """
            plugin {
              presets [
                fooLib: fixtureProject { name "from-foo-preset" }
              ]
              defaults [
                fixtureProject { name "from-foo" }
              ]
            }
        """.trimIndent()
        val c = carrier("com.example.foo", src)

        c.source shouldContain "defaults = \"defaults ["
        c.source shouldContain "presets = \"presets ["
        c.source shouldContain "fooLib: fixtureProject"
    }

    test("a plugin with a presets table but no defaults still carries an empty defaults payload") {
        val src = """
            plugin {
              presets [
                fooLib: fixtureProject { name "from-foo-preset" }
              ]
            }
        """.trimIndent()
        val c = carrier("com.example.foo", src)

        c.source shouldContain "defaults = \"\""
        c.source shouldContain "presets = \"presets ["
    }
})
