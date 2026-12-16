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
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.string.shouldContain
import java.io.File

/**
 * The schemas of a settings plugin, split over two dependency jars ([SchemaSharingFixture]): a trait in one, and roots
 * that carry it in the other. The test asserts that the registry assembles them, and that a reaction bound to the
 * trait's facade fires for both roots (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.5).
 */
class SchemaSharingFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    test("schemas shared across dependency jars; trait-bound reactions fire for every root with the trait") {
        val dir = tempdir()
        val repoUri = SchemaSharingFixture.installRepo(dir)
        File(dir, "app").mkdir()
        File(dir, "lib").mkdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${SchemaSharingFixture.PLUGIN_ID}", version "1.0" }
              ]
              include ["app", "lib"]
            }
            """.trimIndent()
        )
        File(dir, "app/build.gradle.xdl").writeText(
            """
            application {
              description "My application."
            }
            """.trimIndent()
        )
        File(dir, "lib/build.gradle.xdl").writeText(
            """
            library {
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-component='My application.' in app"
        result.output shouldContain "xdl-application: app"
        result.output shouldContain "xdl-component='My component.' in lib" // the default of the trait's `description`
        result.output shouldContain "xdl-library: lib"
    }
})
