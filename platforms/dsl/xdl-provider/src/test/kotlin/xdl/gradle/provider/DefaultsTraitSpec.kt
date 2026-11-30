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

package xdl.gradle.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.eval.NamedSchema
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import xdl.gradle.BootstrapSchemas

/**
 * The `defaults` property that the bootstrap trait `Defaults` gives a root of a plugin's schema
 * (`docs/specs/defaults-as-typed-data.md` §0).
 */
class DefaultsTraitSpec : FunSpec({

    test("a plugin root `with Defaults` gets the bootstrap `defaults` slot merged") {
        val pluginSchema = NamedSchema(
            "plugin.xdls",
            """
            package com.example.plugin

            import xdl.gradle.bootstrap

            root MyProject with Defaults {
              myProject {
                name: String
              }
            }
            """.trimIndent(),
        )
        val build = SchemaRegistry.build(BootstrapSchemas.all() + pluginSchema)
        check(build is RegistryBuildResult.Built) { "registry build failed: $build" }

        val root = build.registry.resolveRoot("myProject")!!
        root.rootProperties.any { it.name == "defaults" } shouldBe true
    }
})
