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
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.nio.file.Files

/**
 * The schemas of dependency jars in a real build that [DistributionUnderTest] runs, from the artifact transform that
 * [XdlGradlePlugin] registers to the `importedSchemaDirectories` of [XdlCodegenTask]. [XdlCodegenTaskSpec] lays out the
 * extracted directories by hand instead.
 *
 * The projects form a chain, `:app` to `:mid` to `:base`, each an `implementation` dependency of the project before.
 * A schema of `:mid` imports a package of `:base`, whose jar is not on the compile classpath of `:app`. See the
 * `Deliberate:` of `wireJavaProject` in `XdlGradlePlugin.kt` for the classpath that the plugin gives the task.
 */
class SchemaSharingCodegenFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    test("codegen imports schemas from dependency jars, transitively through implementation scope") {
        val dir = Files.createTempDirectory("xdl-codegen-functional").toFile().also { it.deleteOnExit() }

        fun write(path: String, text: String) {
            File(dir, path).apply { parentFile.mkdirs(); writeText(text.trimIndent()) }
        }

        write(
            "settings.gradle.kts",
            """
            rootProject.name = "sharing"
            include(":base", ":mid", ":app")
            """
        )
        write(
            "base/build.gradle.kts",
            """
            plugins { id("java-library"); id("xdl-gradle-plugin") }
            """
        )
        write(
            "base/src/main/xdl/base.xdls",
            """
            package my.base.dsl

            trait Base {
              tag: String = "b"
            }
            """
        )
        write(
            "mid/build.gradle.kts",
            """
            plugins { id("java-library"); id("xdl-gradle-plugin") }
            dependencies { implementation(project(":base")) }
            """
        )
        write(
            "mid/src/main/xdl/mid.xdls",
            """
            package my.mid.dsl

            import my.base.dsl

            trait Mid {
              size: Int = 1
            }

            record MidRec with Base {
              name: String
            }
            """
        )
        write(
            "app/build.gradle.kts",
            """
            plugins { id("java-library"); id("xdl-gradle-plugin") }
            dependencies { implementation(project(":mid")) }
            """
        )
        // `:app` imports only `my.mid.dsl`, whose schema imports `my.base.dsl`.
        write(
            "app/src/main/xdl/app.xdls",
            """
            package my.app.dsl

            import my.mid.dsl

            root App with Mid {
              app {}
            }
            """
        )

        val result = distribution.runner(dir, ":app:xdlCodegen", "--stacktrace").build()

        // Gradle builds the jars of the dependencies before `:app:xdlCodegen`, whose input is their transformed view.
        result.task(":base:jar")?.outcome shouldBe TaskOutcome.SUCCESS
        result.task(":mid:jar")?.outcome shouldBe TaskOutcome.SUCCESS
        result.task(":app:xdlCodegen")?.outcome shouldBe TaskOutcome.SUCCESS

        val appFacade = File(dir, "app/build/generated/xdl/java/my/app/dsl/App.java")
        appFacade.exists() shouldBe true
        appFacade.readText() shouldContain "import my.mid.dsl.Mid;"
        appFacade.readText() shouldContain "public interface App extends RootFacade, Mid {"
        File(dir, "app/build/generated/xdl/java/my/mid/dsl").exists() shouldBe false
        File(dir, "app/build/generated/xdl/java/my/base/dsl").exists() shouldBe false
    }
})
