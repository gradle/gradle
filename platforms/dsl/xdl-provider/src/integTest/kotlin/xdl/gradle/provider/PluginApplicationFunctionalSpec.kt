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
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File

/**
 * The application of the plugins that a settings file declares, and the assembly of the registry from the schemas of
 * the plugins' jars (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.5). The plugin of [PluginFixture] packs
 * its schema in its jar.
 */
class PluginApplicationFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    // The settings declare a repository of each kind of `RepositoryNotation`, a URL and a symbol. The build binds
    // `:mavenCentral` and never contacts it, since the fixture's repository comes first and serves every request.
    fun settingsXdl(repoUri: String): String =
        """
        settings {
          pluginManagement {
            repositories ["$repoUri", :mavenCentral]
          }
          plugins [
            { id "${PluginFixture.PLUGIN_ID}", version "1.0" }
          ]
          include ["app"]
        }
        """.trimIndent()

    test("declared plugins are resolved from the declared repositories and applied") {
        val dir = tempdir()
        val repoUri = PluginFixture.installPluginRepo(dir, PluginFixture.VALID_SCHEMA)
        File(dir, "app").mkdir()
        File(dir, "settings.gradle.xdl").writeText(settingsXdl(repoUri))

        val result = distribution.runner(dir, "projects").build()

        result.output shouldContain PluginFixture.APPLIED_MARKER
        result.output shouldContain "Project ':app'"
    }

    test("a malformed plugin .xdls fails registry assembly with jar!entry coordinates (enumeration spike)") {
        val dir = tempdir()
        val repoUri = PluginFixture.installPluginRepo(dir, "root {{{ not xdls")
        File(dir, "settings.gradle.xdl").writeText(settingsXdl(repoUri))

        val result = distribution.runner(dir, "help").buildAndFail()

        // The marker and the location of the error show that the build applied the plugin, and then read the schema
        // from its jar.
        result.output shouldContain PluginFixture.APPLIED_MARKER
        result.output shouldContain "fixture-impl-1.0.jar!META-INF/xdl/fixture.xdls"
    }

    test("pass-1 errors in the plugins block abort before any plugin work") {
        val dir = tempdir()
        val repoUri = PluginFixture.installPluginRepo(dir, PluginFixture.VALID_SCHEMA)
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { identifier "${PluginFixture.PLUGIN_ID}" }
              ]
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "settings.gradle.xdl:6:"
        result.output shouldNotContain PluginFixture.APPLIED_MARKER
    }
    test("a settings plugin from a pluginManagement.includedBuilds build applies") {
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                includedBuilds ["build-logic"]
              }
              plugins [
                { id "local-settings-plugin" }
              ]
            }
            """.trimIndent()
        )
        // The included build has a `settings.gradle.xdl` with an empty body, which the distribution applies too.
        File(dir, "build-logic/src/main/java/my").mkdirs()
        File(dir, "build-logic/settings.gradle.xdl").writeText("settings {\n}\n")
        File(dir, "build-logic/build.gradle").writeText(
            """
            plugins {
              id "java-gradle-plugin"
            }
            gradlePlugin {
              plugins {
                localSettingsPlugin {
                  id = "local-settings-plugin"
                  implementationClass = "my.LocalSettingsPlugin"
                }
              }
            }
            """.trimIndent()
        )
        File(dir, "build-logic/src/main/java/my/LocalSettingsPlugin.java").writeText(
            """
            package my;

            import org.gradle.api.Plugin;
            import org.gradle.api.initialization.Settings;

            public class LocalSettingsPlugin implements Plugin<Settings> {
                @Override public void apply(Settings target) {
                    System.out.println("LocalSettingsPlugin applied!");
                }
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "LocalSettingsPlugin applied!"
    }

    context("the embedded-kotlin alias") {
        // The request of the alias fails, since the declared repository is empty and replaces the plugin portal. The
        // tests read the id and the version of the request in Gradle's message of the failure.

        test("the embedded-kotlin alias desugars to the full id with a defaulted version") {
            val dir = tempdir()
            val emptyRepo = File(dir, "empty-repo").apply { mkdirs() }
            File(dir, "settings.gradle.xdl").writeText(
                """
                settings {
                  pluginManagement {
                    repositories ["${emptyRepo.toURI()}"]
                  }
                  plugins [
                    { id "embedded-kotlin", apply false }
                  ]
                }
                """.trimIndent()
            )

            val result = distribution.runner(dir, "help").buildAndFail()

            // The test reads only the first digit of the version that the alias fills in, since that version depends
            // on the distribution.
            Regex("id: 'org\\.gradle\\.kotlin\\.embedded-kotlin', version: '\\d")
                .containsMatchIn(result.output) shouldBe true
            result.output shouldNotContain "plugin dependency must include a version number"
        }

        test("an explicit version on the embedded-kotlin alias wins over the default") {
            val dir = tempdir()
            val emptyRepo = File(dir, "empty-repo").apply { mkdirs() }
            File(dir, "settings.gradle.xdl").writeText(
                """
                settings {
                  pluginManagement {
                    repositories ["${emptyRepo.toURI()}"]
                  }
                  plugins [
                    { id "embedded-kotlin", version "9.9.9", apply false }
                  ]
                }
                """.trimIndent()
            )

            val result = distribution.runner(dir, "help").buildAndFail()

            result.output shouldContain "id: 'org.gradle.kotlin.embedded-kotlin', version: '9.9.9'"
        }
    }
})
