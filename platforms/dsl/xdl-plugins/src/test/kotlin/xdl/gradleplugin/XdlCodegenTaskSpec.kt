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
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files

/**
 * The runs of [XdlCodegenTask] in a project of a temporary directory: what a run reads, checks, generates and packs,
 * as [XdlCodegenTask.run] states it.
 */
class XdlCodegenTaskSpec : FunSpec({

    test("a run generates a Java file per declared type that generates one, under outputDir/java") {
        val workspace = newWorkspace()
        workspace.writeSchema("javaLib.xdls", JAVA_LIB_SCHEMA)

        workspace.task().run()

        val facade = workspace.javaFile("org/example/JavaLibrary.java")
        facade.exists() shouldBe true
        facade.readText() shouldContain "public interface JavaLibrary extends RootFacade {"
        facade.readText() shouldContain "Provider<Integer> version();"
    }

    test("outputDir is wiped each run that has an input — a removed type disappears") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "twoRoots.xdls",
            """
            package org.example

            root JavaLibrary {
              javaLib {
                version: Int
              }
            }

            root JavaApplication {
              javaApp {
                mainClassName: String
              }
            }
            """.trimIndent(),
        )
        workspace.task().run()
        workspace.javaFile("org/example/JavaApplication.java").exists() shouldBe true

        workspace.writeSchema(
            "twoRoots.xdls",
            """
            package org.example

            root JavaLibrary {
              javaLib {
                version: Int
              }
            }
            """.trimIndent(),
        )
        workspace.task().run()

        workspace.javaFile("org/example/JavaLibrary.java").exists() shouldBe true
        workspace.javaFile("org/example/JavaApplication.java").exists() shouldBe false
    }

    test("a plugin defaults .xdl is validated and packed under META-INF/xdl/") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "logging.xdls",
            """
            package org.example
            trait Logging { level: String? }
            root App with Logging { app { name: String } }
            """.trimIndent(),
        )
        val config = "plugin {\n  defaults [\n    Logging { level \"info\" }\n  ]\n}\n"
        workspace.writeConfig("defaults.xdl", config)

        workspace.task().run()

        val packed = workspace.resourceFile("META-INF/xdl/defaults.xdl")
        packed.exists() shouldBe true
        packed.readText() shouldBe config
    }

    test("a schema-less plugin (zero .xdls) still validates and packs its own .xdl descriptor") {
        val workspace = newWorkspace()
        // A descriptor whose only type, `PluginRequest`, is a record of the bootstrap schema.
        val config = "plugin {\n  presets [\n    depRequest: PluginRequest {\n      id \"plugin-b\"\n    }\n  ]\n}\n"
        workspace.writeConfig("plugin-b.xdl", config)

        workspace.task().run()

        val packed = workspace.resourceFile("META-INF/xdl/plugin-b.xdl")
        packed.exists() shouldBe true
        packed.readText() shouldBe config
        workspace.javaFile("xdl/generated/plugins/PluginBPlugin.java").exists() shouldBe true
    }

    test("a schema-less plugin's MALFORMED descriptor fails codegen with the same CodegenException a schema-carrying project gets") {
        val workspace = newWorkspace()
        workspace.writeConfig("plugin-b.xdl", "plugin {\n  presets [ 42 ]\n}\n")

        val failure = runCatching { workspace.task().run() }.exceptionOrNull()

        checkNotNull(failure)
        failure.cause.shouldBeInstanceOf<CodegenException>()
        val message = failure.message ?: ""
        message shouldContain "plugin-b.xdl"
        Regex("""plugin-b\.xdl:\d+:\d+:""").containsMatchIn(message) shouldBe true
    }

    test("a run generates the Plugin<Settings> carrier carrying @PluginDefaults for each config") {
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        workspace.writeConfig("com.example.app.xdl", "plugin {\n  defaults [\n    app { name \"x\" }\n  ]\n}\n")

        workspace.task().run()

        val carrier = workspace.javaFile("xdl/generated/plugins/ComExampleAppPlugin.java")
        carrier.exists() shouldBe true
        val src = carrier.readText()
        src shouldContain "@org.gradle.api.xdl.PluginDefaults("
        src shouldContain "pluginId = \"com.example.app\""
        src shouldContain "implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings>"
    }

    test("no plugins declaration means no dependsOn, even with defaults-shipping dependency jars present") {
        // See `docs/specs/presets-spec.md` §15.1.
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        workspace.writeConfig("com.example.app.xdl", "plugin {\n  defaults [\n    app { name \"x\" }\n  ]\n}\n")
        workspace.writeDependencyJar("base.jar", "com.example.base")

        workspace.task().run()

        workspace.javaFile("xdl/generated/plugins/ComExampleAppPlugin.java").readText() shouldNotContain "dependsOn"
    }

    test("a declared plugin id present via a defaults-shipping dependency jar validates and lands in dependsOn") {
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        workspace.writeConfig(
            "com.example.app.xdl",
            "plugin {\n  plugins [\"com.example.base\"]\n  defaults [\n    app { name \"x\" }\n  ]\n}\n",
        )
        workspace.writeDependencyJar("base.jar", "com.example.base")

        workspace.task().run()

        workspace.javaFile("xdl/generated/plugins/ComExampleAppPlugin.java").readText() shouldContain
            "dependsOn = {\"com.example.base\"}"
    }

    test("a real dependency jar's packed preset is available for a DECLARED cross-plugin reference (presets-spec §15.1)") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "dep.xdls",
            """
            package org.example
            record Dep {
              tag: String = "none"
              child: Dep?
            }
            """.trimIndent(),
        )
        workspace.writeConfig(
            "com.example.app.xdl",
            """
            plugin {
              plugins ["com.example.base"]
              presets [
                appPreset: Dep {
                  child basePreset {}
                }
              ]
            }
            """.trimIndent(),
        )
        workspace.writeDependencyJar(
            "base.jar", "com.example.base",
            """
            plugin {
              presets [
                basePreset: Dep { tag "base" }
              ]
            }
            """.trimIndent(),
        )

        workspace.task().run() // must not throw
    }

    test("a real dependency jar's packed preset, referenced but NOT declared, fails codegen naming the owning plugin") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "dep.xdls",
            """
            package org.example
            record Dep {
              tag: String = "none"
              child: Dep?
            }
            """.trimIndent(),
        )
        workspace.writeConfig(
            "com.example.app.xdl",
            """
            plugin {
              presets [
                appPreset: Dep {
                  child basePreset {}
                }
              ]
            }
            """.trimIndent(),
        )
        workspace.writeDependencyJar(
            "base.jar", "com.example.base",
            """
            plugin {
              presets [
                basePreset: Dep { tag "base" }
              ]
            }
            """.trimIndent(),
        )

        val failure = runCatching { workspace.task().run() }.exceptionOrNull()

        checkNotNull(failure)
        val message = failure.message ?: ""
        message shouldContain "basePreset"
        message shouldContain "com.example.base"
    }

    test("same-project siblings: two configs, one declaring the other — task succeeds, both carriers correct (presets-spec §15.1 addendum)") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "dep.xdls",
            """
            package org.example
            record Dep {
              tag: String = "none"
              child: Dep?
            }
            """.trimIndent(),
        )
        workspace.writeConfig(
            "com.example.p.xdl",
            """
            plugin {
              plugins ["com.example.q"]
              presets [
                pPreset: Dep {
                  child qPreset {}
                }
              ]
            }
            """.trimIndent(),
        )
        workspace.writeConfig(
            "com.example.q.xdl",
            """
            plugin {
              presets [
                qPreset: Dep { tag "q" }
              ]
            }
            """.trimIndent(),
        )

        workspace.task().run() // must not throw

        workspace.javaFile("xdl/generated/plugins/ComExamplePPlugin.java").readText() shouldContain
            "dependsOn = {\"com.example.q\"}"
        workspace.javaFile("xdl/generated/plugins/ComExampleQPlugin.java").readText() shouldNotContain "dependsOn"
    }

    test("a declared plugin id present only via a gradle-plugins descriptor (reactions-only dependency) validates") {
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        workspace.writeConfig(
            "com.example.app.xdl",
            "plugin {\n  plugins [\"com.example.reactionsOnly\"]\n  defaults [\n    app { name \"x\" }\n  ]\n}\n",
        )
        workspace.writeGradlePluginDescriptorJar("reactions-only.jar", "com.example.reactionsOnly")

        workspace.task().run()

        workspace.javaFile("xdl/generated/plugins/ComExampleAppPlugin.java").readText() shouldContain
            "dependsOn = {\"com.example.reactionsOnly\"}"
    }

    test("multiple declared plugin ids land in dependsOn sorted, regardless of declaration order") {
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        workspace.writeConfig(
            "com.example.app.xdl",
            "plugin {\n  plugins [\"com.example.zeta\", \"com.example.alpha\"]\n}\n",
        )
        workspace.writeDependencyJar("zeta.jar", "com.example.zeta")
        workspace.writeDependencyJar("alpha.jar", "com.example.alpha")

        workspace.task().run()

        workspace.javaFile("xdl/generated/plugins/ComExampleAppPlugin.java").readText() shouldContain
            "dependsOn = {\"com.example.alpha\", \"com.example.zeta\"}"
    }

    test("an undeclared-on-classpath plugin id fails codegen, located at the list element, with a did-you-mean") {
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        workspace.writeConfig(
            "com.example.app.xdl",
            "plugin {\n  plugins [\"com.example.bas\"]\n}\n",
        )
        workspace.writeDependencyJar("base.jar", "com.example.base")

        val failure = runCatching { workspace.task().run() }.exceptionOrNull()

        checkNotNull(failure)
        val message = failure.message ?: ""
        message shouldContain "com.example.app.xdl"
        Regex("""com\.example\.app\.xdl:\d+:\d+:""").containsMatchIn(message) shouldBe true
        message shouldContain "com.example.bas"
        message shouldContain "does not resolve"
        message shouldContain "did you mean 'com.example.base'"
    }

    test("a non-string element in the plugins list surfaces as a located eval error, not a crash") {
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        workspace.writeConfig("com.example.app.xdl", "plugin {\n  plugins [42]\n}\n")

        val failure = runCatching { workspace.task().run() }.exceptionOrNull()

        checkNotNull(failure)
        // The bootstrap declares `plugins` as `[String]?`.
        failure.cause.shouldBeInstanceOf<CodegenException>()
        (failure.message ?: "") shouldContain "com.example.app.xdl"
        (failure.message ?: "") shouldContain "type mismatch: expected String, got Int"
    }

    test("two plugin ids that collide under carrier naming fail the build loudly") {
        val workspace = newWorkspace()
        workspace.writeSchema("app.xdls", "package org.example\nroot App { app { name: String } }")
        // `a.b` and `a-b` have one carrier class, `ABPlugin` (see `CarrierNaming`).
        workspace.writeConfig("a.b.xdl", "plugin {}\n")
        workspace.writeConfig("a-b.xdl", "plugin {}\n")

        val failure = runCatching { workspace.task().run() }.exceptionOrNull()

        checkNotNull(failure)
        (failure.message ?: "") shouldContain "same carrier class"
    }

    test("importedSchemasDir contributes resolution but not codegen output") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "consumer.xdls",
            """
            package org.consumer
            import org.shared

            root MyLib with JavaComponent {
              myLib {
                version: Int
              }
            }
            """.trimIndent(),
        )
        workspace.writeImportedSchema(
            "shared.xdls",
            """
            package org.shared

            trait JavaComponent {
              javaVersion: Int
            }
            """.trimIndent(),
        )

        workspace.task().run()

        workspace.javaFile("org/consumer/MyLib.java").exists() shouldBe true
        workspace.javaFile("org/shared/JavaComponent.java").exists() shouldBe false
        val myLib = workspace.javaFile("org/consumer/MyLib.java").readText()
        myLib shouldContain "import org.shared.JavaComponent;"
        myLib shouldContain "public interface MyLib extends RootFacade, JavaComponent {"
    }

    test("importedSchemaDirectories (extracted dependency jars) contribute resolution but not codegen output") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "app.xdls",
            """
            package my.app.dsl
            import my.base.dsl

            root MyApplication with MyComponent {
              application { }
            }
            """.trimIndent(),
        )
        workspace.writeExtractedDependencySchema(
            "base.jar", "base.xdls",
            """
            package my.base.dsl

            trait MyComponent {
              description: String = "My component."
            }
            """.trimIndent(),
        )

        workspace.task().run()

        val app = workspace.javaFile("my/app/dsl/MyApplication.java")
        app.exists() shouldBe true
        app.readText() shouldContain "import my.base.dsl.MyComponent;"
        app.readText() shouldContain "public interface MyApplication extends RootFacade, MyComponent {"
        workspace.javaFile("my/base/dsl/MyComponent.java").exists() shouldBe false
        // The nested implementation implements the property of the imported trait.
        app.readText() shouldContain "public Provider<String> description()"
    }

    test("a collision error points at the dependency jar's documentName") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "app.xdls",
            """
            package my.app.dsl
            import my.base.dsl

            root MyApplication with MyComponent {
              application { }
            }
            """.trimIndent(),
        )
        val trait = """
            package my.base.dsl

            trait MyComponent {
              description: String = "My component."
            }
        """.trimIndent()
        workspace.writeExtractedDependencySchema("base.jar", "base.xdls", trait)
        workspace.writeExtractedDependencySchema("other.jar", "other.xdls", trait)

        val failure = runCatching { workspace.task().run() }.exceptionOrNull()

        checkNotNull(failure)
        (failure.message ?: "") shouldContain ".jar!META-INF/xdl/"
    }

    test("multi-package schema lays facades out under their packages") {
        val workspace = newWorkspace()
        workspace.writeSchema(
            "a.xdls",
            """
            package org.a

            trait Capability {
              version: Int = 1
            }

            root Host with Capability {
              host { }
            }
            """.trimIndent(),
        )
        workspace.writeSchema(
            "b.xdls",
            """
            package org.b
            import org.a

            extension Inspector for Capability {
              inspector {
                id: String
              }
            }
            """.trimIndent(),
        )

        workspace.task().run()

        workspace.javaFile("org/a/Capability.java").exists() shouldBe true
        workspace.javaFile("org/a/Host.java").exists() shouldBe true
        val inspector = workspace.javaFile("org/b/Inspector.java")
        inspector.exists() shouldBe true
        inspector.readText() shouldContain "public interface Inspector extends ExtensionFacade {"
    }

    test("a doc reference is translated, an unresolved one warns and does not fail the run") {
        // TODO: Assert that the run logs the warning of `[Nope]`. Today the test passes with the logging of the
        // warnings removed from the task.
        val workspace = newWorkspace()
        workspace.writeSchema(
            "docs.xdls",
            """
            package org.example

            /// Configured by [JavaLibrary], not by [Nope].
            record Server {
              /// Paired with [JavaLibrary.version].
              port: Int
            }

            root JavaLibrary {
              javaLib {
                version: Int
                server: Server
              }
            }
            """.trimIndent(),
        )

        workspace.task().run()

        val facade = workspace.javaFile("org/example/Server.java").readText()
        facade shouldContain "/// Configured by [JavaLibrary][JavaLibrary], not by \\[Nope]."
        facade shouldContain "/// Paired with [JavaLibrary.version][JavaLibrary#version()]."
    }
})

private const val JAVA_LIB_SCHEMA = """
package org.example

root JavaLibrary {
  javaLib {
    version: Int
  }
}
"""

/** A project in a temporary directory with an `xdlCodegen` task, and the files of its inputs and outputs. */
private class Workspace(private val projectDir: File) {
    private val project = ProjectBuilder.builder().withProjectDir(projectDir).build()
    private val schemasDir = File(projectDir, "src/main/xdl").also { it.mkdirs() }
    private val importedSchemasDir = File(projectDir, "src/main/xdl-imports")
    private val outDir = File(projectDir, "build/generated/xdl")
    private var importsConfigured = false

    fun writeSchema(name: String, source: String) {
        File(schemasDir, name).writeText(source)
    }

    /** Writes a plugin descriptor, `<plugin-id>.xdl`, into the schemas directory, as [writeSchema] writes a schema. */
    fun writeConfig(name: String, source: String) {
        File(schemasDir, name).writeText(source)
    }

    fun resourceFile(rel: String): File = File(outDir, "resources/$rel")

    fun writeImportedSchema(name: String, source: String) {
        importedSchemasDir.mkdirs()
        File(importedSchemasDir, name).writeText(source)
        if (!importsConfigured) {
            task.importedSchemasDir.set(importedSchemasDir)
            importsConfigured = true
        }
    }

    /**
     * Writes a dependency jar that packs the plugin descriptor `META-INF/xdl/<plugin-id>.xdl`, of text [content], and
     * adds it to the task's `dependencyClasspath`. The default text is an empty descriptor, which puts only the plugin
     * id on the classpath.
     */
    fun writeDependencyJar(jarName: String, pluginId: String, content: String = "plugin {}\n") {
        val jar = File(projectDir, "deps/$jarName").also { it.parentFile.mkdirs() }
        java.util.jar.JarOutputStream(jar.outputStream()).use { out ->
            out.putNextEntry(java.util.jar.JarEntry("META-INF/xdl/$pluginId.xdl"))
            out.write(content.toByteArray())
            out.closeEntry()
        }
        task.dependencyClasspath.from(jar)
    }

    /**
     * Writes a dependency jar with only a Gradle plugin descriptor, `META-INF/gradle-plugins/<id>.properties`, the jar
     * of a plugin with no `<plugin-id>.xdl`. Adds the jar to the task's `dependencyClasspath`.
     */
    fun writeGradlePluginDescriptorJar(jarName: String, pluginId: String) {
        val jar = File(projectDir, "deps/$jarName").also { it.parentFile.mkdirs() }
        java.util.jar.JarOutputStream(jar.outputStream()).use { out ->
            out.putNextEntry(java.util.jar.JarEntry("META-INF/gradle-plugins/$pluginId.properties"))
            out.write("implementation-class=com.example.Foo\n".toByteArray())
            out.closeEntry()
        }
        task.dependencyClasspath.from(jar)
    }

    /**
     * Writes a schema where [xdl.classpath.SchemaExtractionTransform] extracts it from a jar,
     * `<deps>/<jar-name>/META-INF/xdl/<entry>`, and adds the directory to the task's `importedSchemaDirectories`.
     */
    fun writeExtractedDependencySchema(jarName: String, entryName: String, source: String) {
        val jarDir = File(projectDir, "deps/$jarName")
        val schemaFile = File(jarDir, "META-INF/xdl/$entryName")
        schemaFile.parentFile.mkdirs()
        schemaFile.writeText(source)
        task.importedSchemaDirectories.from(jarDir)
    }

    fun javaFile(rel: String): File = File(outDir, "java/$rel")

    private val task: XdlCodegenTask by lazy {
        project.tasks.register("xdlCodegen", XdlCodegenTask::class.java) {
            it.schemasDir.set(schemasDir)
            it.outputDir.set(outDir)
        }.get()
    }

    fun task(): XdlCodegenTask = task
}

private fun newWorkspace(): Workspace =
    Workspace(Files.createTempDirectory("xdl-task-spec").toFile().also { it.deleteOnExit() })
