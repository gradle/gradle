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
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import xdl.classpath.PluginDescriptorDoc
import xdl.eval.NamedSchema
import xdl.gradle.BootstrapSchemas

/**
 * The checks of a plugin descriptor that read the descriptors of its dependencies and siblings, and the order of their
 * errors (`generateCarriers` in `Codegen.kt`, `docs/specs/presets-spec.md` §15.1).
 *
 * `Dep` has a property `child` of type `Dep`, so that a reference can stand at a value position of a named rule, such
 * as `child someName {}`.
 */
class PresetValidationSpec : FunSpec({

    val schema = NamedSchema(
        "schema.xdls",
        """
        package com.example.schema

        record Dep {
          tag: String = "none"
          child: Dep?
        }
        """.trimIndent(),
    )
    val imports = BootstrapSchemas.all()

    val baseDescriptor = PluginDescriptorDoc(
        "com.example.base", "com.example.base.xdl",
        """
        plugin {
          presets [
            basePreset: Dep { tag "base" }
          ]
        }
        """.trimIndent(),
    )

    val rDescriptor = PluginDescriptorDoc(
        "com.example.r", "com.example.r.xdl",
        """
        plugin {
          presets [
            rPreset: Dep { tag "r" }
          ]
        }
        """.trimIndent(),
    )

    fun generate(
        configs: Map<String, String>,
        classpathPluginIds: Set<String> = emptySet(),
        dependencyDescriptorDocs: List<PluginDescriptorDoc> = emptyList(),
    ) = Codegen.generate(listOf(schema), imports, configs, classpathPluginIds, dependencyDescriptorDocs)

    test("a reference to a preset defined by a DECLARED dependency's doc validates clean") {
        generate(
            configs = mapOf(
                "com.example.app.xdl" to """
                plugin {
                  plugins ["com.example.base"]
                  presets [
                    appPreset: Dep {
                      child basePreset {}
                    }
                  ]
                }
                """.trimIndent(),
            ),
            classpathPluginIds = setOf("com.example.base"),
            dependencyDescriptorDocs = listOf(baseDescriptor),
        )
        // The test asserts that `generate` returns.
    }

    test("a reference to an UNDECLARED dependency's preset fails located, hinting to declare it") {
        val ex = shouldThrow<CodegenException> {
            generate(
                configs = mapOf(
                    "com.example.app.xdl" to """
                    plugin {
                      presets [
                        appPreset: Dep {
                          child basePreset {}
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
                // The descriptor of the dependency is on the classpath, and the `plugins` list does not declare it.
                dependencyDescriptorDocs = listOf(baseDescriptor),
            )
        }
        ex.message!! shouldContain "com.example.app.xdl"
        Regex("""com\.example\.app\.xdl:\d+:\d+:""").containsMatchIn(ex.message!!) shouldBe true
        ex.message!! shouldContain "basePreset"
        ex.message!! shouldContain "com.example.base"
        ex.message!! shouldContain "does not"
        ex.message!! shouldContain "plugins"
    }

    context("presets-spec §17.3 (head refinement)") {
        // The first two tests, with the reference at the head of the rule.

        test("a HEAD refining a DECLARED dependency's preset validates clean") {
            generate(
                configs = mapOf(
                    "com.example.app.xdl" to """
                    plugin {
                      plugins ["com.example.base"]
                      presets [
                        appPreset: basePreset { tag "app" }
                      ]
                    }
                    """.trimIndent(),
                ),
                classpathPluginIds = setOf("com.example.base"),
                dependencyDescriptorDocs = listOf(baseDescriptor),
            )
            // The test asserts that `generate` returns.
        }

        test("a HEAD refining an UNDECLARED dependency's preset fails located, hinting to declare it") {
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to """
                        plugin {
                          presets [
                            appPreset: basePreset { tag "app" }
                          ]
                        }
                        """.trimIndent(),
                    ),
                    // As in the second test, only the `plugins` list lacks the dependency.
                    dependencyDescriptorDocs = listOf(baseDescriptor),
                )
            }
            Regex("""com\.example\.app\.xdl:\d+:\d+:""").containsMatchIn(ex.message!!) shouldBe true
            ex.message!! shouldContain "preset 'basePreset' is defined by plugin 'com.example.base', " +
                "which this plugin does not declare; add it to plugins [ … ] to reference it"
            // `unknown target` is the error of the composition at the head; see `generateCarriers` in `Codegen.kt`.
            ex.message!! shouldNotContain "unknown target"
        }
    }

    test("transitive: own declares q; q declares r; r defines the preset — own's reference fails, naming r") {
        val ex = shouldThrow<CodegenException> {
            generate(
                configs = mapOf(
                    "com.example.app.xdl" to """
                    plugin {
                      plugins ["com.example.q"]
                      presets [
                        appPreset: Dep {
                          child rPreset {}
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
                classpathPluginIds = setOf("com.example.q"),
                dependencyDescriptorDocs = listOf(
                    PluginDescriptorDoc("com.example.q", "com.example.q.xdl", "plugin {\n  plugins [\"com.example.r\"]\n}\n"),
                    rDescriptor,
                ),
            )
        }
        ex.message!! shouldContain "com.example.app.xdl"
        ex.message!! shouldContain "rPreset"
        ex.message!! shouldContain "com.example.r"
        ex.message!! shouldContain "plugins"
    }

    test("chain: own declares q; q's preset references r's preset; q declares r — own referencing q validates clean") {
        generate(
            configs = mapOf(
                "com.example.app.xdl" to """
                plugin {
                  plugins ["com.example.q"]
                  presets [
                    appPreset: Dep {
                      child qPreset {}
                    }
                  ]
                }
                """.trimIndent(),
            ),
            classpathPluginIds = setOf("com.example.q"),
            dependencyDescriptorDocs = listOf(
                PluginDescriptorDoc(
                    "com.example.q", "com.example.q.xdl",
                    """
                    plugin {
                      plugins ["com.example.r"]
                      presets [
                        qPreset: Dep {
                          child rPreset {}
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
                rDescriptor,
            ),
        )
        // The test asserts that `generate` returns.
    }

    test("an interaction error in a DECLARED dependency's own doc is anchored at the dependency's documentName, not the own doc's") {
        val ex = shouldThrow<CodegenException> {
            generate(
                configs = mapOf(
                    "com.example.app.xdl" to "plugin {\n  plugins [\"com.example.dep\"]\n}\n",
                ),
                classpathPluginIds = setOf("com.example.dep"),
                dependencyDescriptorDocs = listOf(
                    PluginDescriptorDoc(
                        "com.example.dep", "com.example.dep.xdl",
                        """
                        plugin {
                          defaults [
                            Dep { unknownProp "x" }
                          ]
                        }
                        """.trimIndent(),
                    ),
                ),
            )
        }
        ex.message!! shouldContain "com.example.dep.xdl"
        ex.message!! shouldNotContain "com.example.app.xdl"
        Regex("""com\.example\.dep\.xdl:\d+:\d+:""").containsMatchIn(ex.message!!) shouldBe true
        ex.message!! shouldContain "unknownProp"
    }

    context("same-project siblings") {
        // Several descriptors in one `configs`, the plugins of one project (`docs/specs/presets-spec.md` §15.1).

        test("HEADLINE: config p declares sibling q; q defines a preset; p references it — validates clean, dependsOn = [q]") {
            val output = generate(
                configs = mapOf(
                    "com.example.p.xdl" to """
                    plugin {
                      plugins ["com.example.q"]
                      presets [
                        pPreset: Dep {
                          child qPreset {}
                        }
                      ]
                    }
                    """.trimIndent(),
                    "com.example.q.xdl" to """
                    plugin {
                      presets [
                        qPreset: Dep { tag "q" }
                      ]
                    }
                    """.trimIndent(),
                ),
            )
            val carrier = output.javaFiles.getValue("xdl/generated/plugins/ComExamplePPlugin.java")
            carrier shouldContain "dependsOn = {\"com.example.q\"}"
        }

        test("an undeclared SIBLING reference fails located, hinting to declare the sibling") {
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to """
                        plugin {
                          presets [
                            appPreset: Dep {
                              child siblingPreset {}
                            }
                          ]
                        }
                        """.trimIndent(),
                        "com.example.sibling.xdl" to """
                        plugin {
                          presets [
                            siblingPreset: Dep { tag "sib" }
                          ]
                        }
                        """.trimIndent(),
                    ),
                )
            }
            ex.message!! shouldContain "com.example.app.xdl"
            Regex("""com\.example\.app\.xdl:\d+:\d+:""").containsMatchIn(ex.message!!) shouldBe true
            ex.message!! shouldContain "siblingPreset"
            ex.message!! shouldContain "com.example.sibling"
            ex.message!! shouldContain "does not"
            ex.message!! shouldContain "plugins"
        }

        test("a config declaring itself in plugins [ … ] fails located, at the element") {
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to """
                        plugin {
                          plugins ["com.example.app"]
                        }
                        """.trimIndent(),
                    ),
                )
            }
            ex.message!! shouldContain "com.example.app.xdl"
            Regex("""com\.example\.app\.xdl:\d+:\d+:""").containsMatchIn(ex.message!!) shouldBe true
            ex.message!! shouldContain "com.example.app"
            ex.message!! shouldContain "cannot declare itself"
        }

        test("a sibling id colliding with a classpath id of the SAME name resolves to the sibling's content") {
            generate(
                configs = mapOf(
                    "com.example.app.xdl" to """
                    plugin {
                      plugins ["com.example.dep"]
                      presets [
                        appPreset: Dep {
                          child depPreset {}
                        }
                      ]
                    }
                    """.trimIndent(),
                    // The sibling, with the id of the dependency below. Only the sibling defines `depPreset`.
                    "com.example.dep.xdl" to """
                    plugin {
                      presets [
                        depPreset: Dep { tag "sibling" }
                      ]
                    }
                    """.trimIndent(),
                ),
                classpathPluginIds = setOf("com.example.dep"),
                dependencyDescriptorDocs = listOf(
                    PluginDescriptorDoc(
                        "com.example.dep", "com.example.dep.xdl",
                        """
                        plugin {
                          presets [
                            otherPreset: Dep { tag "classpath" }
                          ]
                        }
                        """.trimIndent(),
                    ),
                ),
            )
            // The test asserts that `generate` returns.
        }

        test("mixed transitive chain: p declares sibling q; q declares classpath dep r; p's reference to q's preset (which references r's) validates") {
            generate(
                configs = mapOf(
                    "com.example.p.xdl" to """
                    plugin {
                      plugins ["com.example.q"]
                      presets [
                        pPreset: Dep {
                          child qPreset {}
                        }
                      ]
                    }
                    """.trimIndent(),
                    "com.example.q.xdl" to """
                    plugin {
                      plugins ["com.example.r"]
                      presets [
                        qPreset: Dep {
                          child rPreset {}
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
                classpathPluginIds = setOf("com.example.r"),
                dependencyDescriptorDocs = listOf(rDescriptor),
            )
            // The test asserts that `generate` returns, after the checks of `p` and of `q`.
        }
    }

    context("positional ordering") {
        // See `generateCarriers` in `Codegen.kt`.

        test("a structural error earlier in the doc beats a later-positioned visibility violation") {
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to """
                        plugin {
                          plugins [42]
                          presets [
                            appPreset: Dep {
                              child basePreset {}
                            }
                          ]
                        }
                        """.trimIndent(),
                    ),
                    dependencyDescriptorDocs = listOf(baseDescriptor),
                )
            }
            ex.message!! shouldContain "com.example.app.xdl"
            ex.message!! shouldContain "type mismatch: expected String, got Int"
            ex.message!! shouldNotContain "basePreset"
            ex.message!! shouldNotContain "does not"
        }

        test("a visibility violation is the ONLY error at its site — the resolve's own failure there is suppressed") {
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to """
                        plugin {
                          presets [
                            appPreset: Dep {
                              child basePreset {}
                            }
                          ]
                        }
                        """.trimIndent(),
                    ),
                    dependencyDescriptorDocs = listOf(baseDescriptor),
                )
            }
            ex.message!! shouldContain "preset 'basePreset' is defined by plugin 'com.example.base', " +
                "which this plugin does not declare; add it to plugins [ … ] to reference it"
            // `expected Dep` begins the error of the composition at `basePreset`; see `generateCarriers` in
            // `Codegen.kt`.
            ex.message!! shouldNotContain "expected Dep"
        }

        test("a typo'd declared plugin id earlier in the doc surfaces its did-you-mean message, valid content later") {
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to """
                        plugin {
                          plugins ["com.example.bse"]
                          presets [
                            appPreset: Dep { tag "x" }
                          ]
                        }
                        """.trimIndent(),
                    ),
                    classpathPluginIds = setOf("com.example.base"),
                )
            }
            ex.message!! shouldContain "com.example.app.xdl"
            ex.message!! shouldContain "com.example.bse"
            ex.message!! shouldContain "does not resolve"
            ex.message!! shouldContain "did you mean 'com.example.base'"
        }

        test("a structural error earlier in the doc beats a later-positioned declared-id classpath miss") {
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to "plugin {\n  plugins [42, \"com.example.bse\"]\n}\n",
                    ),
                    classpathPluginIds = setOf("com.example.base"),
                )
            }
            ex.message!! shouldContain "type mismatch: expected String, got Int"
            ex.message!! shouldNotContain "does not resolve"
        }

        test("a declared-id classpath miss earlier in the doc beats a later-positioned structural error") {
            // The previous test, with the two errors in the other order.
            val ex = shouldThrow<CodegenException> {
                generate(
                    configs = mapOf(
                        "com.example.app.xdl" to "plugin {\n  plugins [\"com.example.bse\", 42]\n}\n",
                    ),
                    classpathPluginIds = setOf("com.example.base"),
                )
            }
            ex.message!! shouldContain "does not resolve"
            ex.message!! shouldContain "did you mean 'com.example.base'"
            ex.message!! shouldNotContain "type mismatch"
        }
    }
})
