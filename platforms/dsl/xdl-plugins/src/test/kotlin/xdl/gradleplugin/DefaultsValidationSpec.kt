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
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import xdl.eval.NamedSchema
import xdl.gradle.BootstrapSchemas

/**
 * The refusals of [Codegen.generate] for a descriptor with a wrong host or wrong defaults rules, and for a facade at
 * the path of a carrier.
 */
class DefaultsValidationSpec : FunSpec({

    val pluginSchema = NamedSchema(
        "plugin.xdls",
        """
        package com.example.plugin

        trait Logging { level: String? }

        root App with Logging {
          app {
            name: String
          }
        }
        """.trimIndent(),
    )
    val imports = BootstrapSchemas.all() // with `PluginDescriptor`, the root of a descriptor

    fun validate(config: String) =
        Codegen.generate(listOf(pluginSchema), imports, mapOf("defaults.xdl" to config))

    test("a valid plugin defaults .xdl passes codegen") {
        validate("plugin {\n  defaults [\n    Logging { level \"info\" }\n  ]\n}\n")
    }

    test("a plugin default targeting an unknown trait fails codegen, located in the .xdl") {
        val ex = shouldThrow<CodegenException> {
            validate("plugin {\n  defaults [\n    LoggingX { level \"info\" }\n  ]\n}\n")
        }
        ex.message!! shouldContain "defaults.xdl"
        ex.message!! shouldContain "LoggingX"
    }

    test("a plugin default with an unknown property fails codegen, located in the .xdl") {
        val ex = shouldThrow<CodegenException> {
            validate("plugin {\n  defaults [\n    Logging { levelX \"info\" }\n  ]\n}\n")
        }
        ex.message!! shouldContain "defaults.xdl"
        ex.message!! shouldContain "levelX"
    }

    test("a defaults config with an unknown host root fails codegen") {
        val ex = shouldThrow<CodegenException> {
            validate("pluginX {\n  defaults [\n    Logging { level \"info\" }\n  ]\n}\n")
        }
        ex.message!! shouldContain "defaults.xdl"
        ex.message!! shouldContain "pluginX"
    }

    test("a schema in the carrier package is refused, located at the declaration it would lose") {
        // `MyPlugin` has the name of the carrier of `my`; see `checkCarrierPathsAreFree` in `Codegen.kt`.
        val clashing = NamedSchema(
            "clash.xdls",
            """
            package xdl.generated.plugins

            record MyPlugin {
              n: Int
            }
            """.trimIndent(),
        )
        val ex = shouldThrow<CodegenException> {
            Codegen.generate(listOf(clashing), imports, mapOf("my.xdl" to "plugin {\n}\n"))
        }
        ex.message!! shouldBe
            "clash.xdls:3:8:the facade for 'MyPlugin' would be written to " +
            "'xdl/generated/plugins/MyPlugin.java', where a generated plugin carrier already is; " +
            "package 'xdl.generated.plugins' is reserved for the carriers codegen generates from " +
            "each '<plugin-id>.xdl' descriptor — declare 'MyPlugin' in another package"
    }

    test("a schema in the carrier package whose name no carrier takes still generates") {
        val sibling = NamedSchema(
            "sibling.xdls",
            """
            package xdl.generated.plugins

            record Untouched {
              n: Int
            }
            """.trimIndent(),
        )
        val output = Codegen.generate(listOf(sibling), imports, mapOf("my.xdl" to "plugin {\n}\n"))
        output.javaFiles.keys shouldContain "xdl/generated/plugins/Untouched.java"
        output.javaFiles.keys shouldContain "xdl/generated/plugins/MyPlugin.java"
    }
})
