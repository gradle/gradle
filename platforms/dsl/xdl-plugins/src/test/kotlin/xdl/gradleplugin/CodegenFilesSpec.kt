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
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.File
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/**
 * The runs of [CodegenFiles.generate] over the files of a temporary directory: what a run reads, writes, returns and
 * throws, as [CodegenFiles.generate] states it.
 */
class CodegenFilesSpec : FunSpec({
    // TODO: Assert that a run deletes the temporary directory into which it extracts a jar.

    test("a run writes the Java under java and packs the schemas and the descriptors under resources/META-INF/xdl") {
        val dirs = newDirs()
        dirs.writeSchema("app.xdls", APP_SCHEMA)
        dirs.writeSchema("com.example.app.xdl", EMPTY_DESCRIPTOR)

        val result = dirs.generate()

        dirs.outputFiles() shouldBe listOf(
            "java/org/example/App.java",
            "java/xdl/generated/plugins/ComExampleAppPlugin.java",
            "resources/META-INF/xdl/app.xdls",
            "resources/META-INF/xdl/com.example.app.xdl",
        )
        File(dirs.output, "resources/META-INF/xdl/app.xdls").readText() shouldBe APP_SCHEMA
        File(dirs.output, "resources/META-INF/xdl/com.example.app.xdl").readText() shouldBe EMPTY_DESCRIPTOR
        result.summary shouldBe "xdlCodegen: wrote 2 Java files (1 facade); packed 2 files"
        result.warnings.shouldBeEmpty()
    }

    test("a run reads only the .xdls and .xdl files directly under the schemas directory") {
        val dirs = newDirs()
        dirs.writeSchema("app.xdls", APP_SCHEMA)
        dirs.writeSchema("notes.txt", "not a schema")
        dirs.writeSchema("nested/broken.xdls", "root {")
        dirs.writeSchema("nested/broken.xdl", "plugin {")

        val result = dirs.generate()

        dirs.outputFiles() shouldBe listOf("java/org/example/App.java", "resources/META-INF/xdl/app.xdls")
        result.summary shouldBe "xdlCodegen: wrote 1 Java file (1 facade); packed 1 file"
    }

    test("a run deletes the java and resources subdirectories before it writes them, and nothing else of the output") {
        val dirs = newDirs()
        dirs.writeSchema("app.xdls", APP_SCHEMA)
        dirs.writeOutput("java/org/example/Removed.java", "stale")
        dirs.writeOutput("resources/META-INF/xdl/removed.xdls", "stale")
        dirs.writeOutput("other/kept.txt", "kept")

        dirs.generate()

        dirs.outputFiles() shouldBe listOf(
            "java/org/example/App.java",
            "other/kept.txt",
            "resources/META-INF/xdl/app.xdls",
        )
    }

    test("a run with no schema and no descriptor writes nothing, keeps the previous output and says so") {
        val dirs = newDirs()
        dirs.writeSchema("notes.txt", "not a schema")
        dirs.writeOutput("java/org/example/Previous.java", "previous")

        val result = dirs.generate()

        dirs.outputFiles() shouldBe listOf("java/org/example/Previous.java")
        result.summary shouldBe "No .xdls schemas or .xdl configs found under ${dirs.schemas}; nothing to generate."
        result.warnings.shouldBeEmpty()
    }

    test("a missing schemas directory has nothing to generate") {
        val dirs = newDirs()
        dirs.schemas.deleteRecursively()

        val result = dirs.generate()

        dirs.output.exists() shouldBe false
        result.summary shouldBe "No .xdls schemas or .xdl configs found under ${dirs.schemas}; nothing to generate."
    }

    test("a refused schema fails with the located message of its CodegenException and leaves the output as it was") {
        val dirs = newDirs()
        dirs.writeSchema("broken.xdls", "package org.example\nroot App {\n")
        dirs.writeOutput("java/org/example/Previous.java", "previous")

        val failure = shouldThrow<RuntimeException> { dirs.generate() }

        failure.cause.shouldBeInstanceOf<CodegenException>()
        failure.message shouldBe failure.cause?.message
        (failure.message ?: "") shouldStartWith "broken.xdls:"
        dirs.outputFiles() shouldBe listOf("java/org/example/Previous.java")
    }

    test("the warnings of the generation are returned, located, and are not written") {
        val dirs = newDirs()
        dirs.writeSchema(
            "docs.xdls",
            """
            package org.example

            /// Not configured by [Nope].
            root App {
              app {
                name: String
              }
            }
            """.trimIndent(),
        )

        val result = dirs.generate()

        result.warnings shouldHaveSize 1
        result.warnings.single() shouldStartWith "docs.xdls:3:"
        result.warnings.single() shouldContain "Nope"
        dirs.outputFiles() shouldBe listOf("java/org/example/App.java", "resources/META-INF/xdl/docs.xdls")
    }

    test("an imported schema root, an extracted directory or a jar alike, resolves references and generates nothing") {
        val fromDirectory = newDirs()
        fromDirectory.writeSchema("app.xdls", IMPORTING_SCHEMA)
        // The directory that the artifact transform of `:xdl-runtime` writes for `base.jar`.
        val extracted = File(fromDirectory.root, "extracted/base.jar")
        File(extracted, "META-INF/xdl/base.xdls").also { it.parentFile.mkdirs() }.writeText(BASE_SCHEMA)

        val fromJar = newDirs()
        fromJar.writeSchema("app.xdls", IMPORTING_SCHEMA)
        val jar = fromJar.writeJar("base.jar", "META-INF/xdl/base.xdls" to BASE_SCHEMA)

        fromDirectory.generate(importedSchemaRoots = listOf(extracted))
        fromJar.generate(importedSchemaRoots = listOf(jar))

        fromJar.outputFiles() shouldBe listOf("java/my/app/dsl/MyApplication.java", "resources/META-INF/xdl/app.xdls")
        fromJar.outputFiles() shouldBe fromDirectory.outputFiles()
        for (path in fromJar.outputFiles()) {
            File(fromJar.output, path).readText() shouldBe File(fromDirectory.output, path).readText()
        }
        File(fromJar.output, "java/my/app/dsl/MyApplication.java").readText() shouldContain
            "public interface MyApplication extends RootFacade, MyComponent {"
    }

    test("a jar among the imported schema roots is named in a diagnostic as its extracted directory is") {
        val dirs = newDirs()
        dirs.writeSchema("app.xdls", IMPORTING_SCHEMA)
        val base = dirs.writeJar("base.jar", "META-INF/xdl/base.xdls" to BASE_SCHEMA)
        // `other.jar` declares the trait of `base.jar` again, so the run fails at a schema of a jar.
        val other = dirs.writeJar("other.jar", "META-INF/xdl/other.xdls" to BASE_SCHEMA)

        val failure = shouldThrow<RuntimeException> { dirs.generate(importedSchemaRoots = listOf(base, other)) }

        (failure.message ?: "") shouldContain ".jar!META-INF/xdl/"
    }

    test("an imported schema root that is neither a directory nor a file is skipped") {
        val dirs = newDirs()
        dirs.writeSchema("app.xdls", APP_SCHEMA)

        dirs.generate(importedSchemaRoots = listOf(File(dirs.root, "missing.jar")))

        dirs.outputFiles() shouldBe listOf("java/org/example/App.java", "resources/META-INF/xdl/app.xdls")
    }

    test("the importedSchemasDir resolves references and generates nothing") {
        val dirs = newDirs()
        dirs.writeSchema("app.xdls", IMPORTING_SCHEMA)
        val imports = File(dirs.root, "imports").also { it.mkdirs() }
        File(imports, "base.xdls").writeText(BASE_SCHEMA)

        dirs.generate(importedSchemasDir = imports)

        dirs.outputFiles() shouldBe listOf("java/my/app/dsl/MyApplication.java", "resources/META-INF/xdl/app.xdls")
    }

    test("the jars of the dependency classpath declare the plugin ids that a descriptor names") {
        val dirs = newDirs()
        dirs.writeSchema(
            "com.example.app.xdl",
            "plugin {\n  plugins [\"com.example.base\", \"com.example.reactions\"]\n}\n",
        )
        val base = dirs.writeJar("base.jar", "META-INF/xdl/com.example.base.xdl" to EMPTY_DESCRIPTOR)
        val reactions = dirs.writeJar(
            "reactions.jar",
            "META-INF/gradle-plugins/com.example.reactions.properties" to "implementation-class=com.example.Foo\n",
        )

        val result = dirs.generate(dependencyClasspath = listOf(base, reactions))

        File(dirs.output, "java/xdl/generated/plugins/ComExampleAppPlugin.java").readText() shouldContain
            "dependsOn = {\"com.example.base\", \"com.example.reactions\"}"
        result.summary shouldBe "xdlCodegen: wrote 1 Java file (0 facades); packed 1 file"
    }
})

private const val APP_SCHEMA = "package org.example\nroot App { app { name: String } }\n"

private const val EMPTY_DESCRIPTOR = "plugin {}\n"

private val IMPORTING_SCHEMA = """
    package my.app.dsl
    import my.base.dsl

    root MyApplication with MyComponent {
      application { }
    }
""".trimIndent()

private val BASE_SCHEMA = """
    package my.base.dsl

    trait MyComponent {
      description: String = "My component."
    }
""".trimIndent()

/** The temporary directory [root] of one run of [CodegenFiles.generate], which holds its inputs and its output. */
private class Dirs(val root: File) {
    val schemas = File(root, "src/main/xdl").also { it.mkdirs() }
    val output = File(root, "build/generated/xdl")

    fun writeSchema(path: String, source: String) {
        File(schemas, path).also { it.parentFile.mkdirs() }.writeText(source)
    }

    fun writeOutput(path: String, text: String) {
        File(output, path).also { it.parentFile.mkdirs() }.writeText(text)
    }

    fun writeJar(name: String, vararg entries: Pair<String, String>): File {
        val jar = File(root, "deps/$name").also { it.parentFile.mkdirs() }
        JarOutputStream(jar.outputStream()).use { out ->
            for ((entry, text) in entries) {
                out.putNextEntry(JarEntry(entry))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
        return jar
    }

    fun generate(
        importedSchemasDir: File? = null,
        importedSchemaRoots: List<File> = emptyList(),
        dependencyClasspath: List<File> = emptyList(),
    ): CodegenFiles.Result =
        CodegenFiles.generate(schemas, importedSchemasDir, importedSchemaRoots, dependencyClasspath, output)

    fun outputFiles(): List<String> =
        output.walkTopDown().filter { it.isFile }
            .map { it.relativeTo(output).invariantSeparatorsPath }
            .sorted()
            .toList()
}

private fun newDirs(): Dirs =
    // TODO: Delete the temporary directory after each test. Today it stays after the tests, since `deleteOnExit`
    // deletes only an empty directory.
    Dirs(Files.createTempDirectory("xdl-codegen-files-spec").toFile().also { it.deleteOnExit() })
