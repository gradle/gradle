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

package xdl.gradle

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import xdl.classpath.SchemaRoot
import xdl.classpath.schemaDir

/**
 * The registry that [SettingsRegistryAssembler.assemble] builds from a composition of extracted schema directories, or
 * the located diagnostics of its build. The directories that the fixtures write stand for the outputs of
 * [xdl.classpath.SchemaExtractionTransform].
 */
class SettingsRegistryAssemblerSpec : FunSpec({

    fun assemble(schemaRoots: List<SchemaRoot> = emptyList()) =
        SettingsRegistryAssembler.assemble(UniverseComposer.compose(schemaRoots = schemaRoots))

    // An error of the registry build, and not of the parse.
    val unresolvedReferenceSchema = "root Bad {\n  bad {\n    x: Undefined\n  }\n}\n"

    test("assembles the bootstrap schema alone when the classpath is empty") {
        val result = assemble(emptyList())

        result.shouldBeInstanceOf<AssemblyResult.Assembled>()
        result.registry.resolveRoot("settings") shouldNotBe null
    }

    test("folds plugin-contributed schemas from extracted directories into the registry") {
        val dir = schemaDir("plugin.jar", mapOf(
            "META-INF/xdl/foo.xdls" to "root Foo { foo { name: String } }",
        ))

        val result = assemble(listOf(SchemaRoot(dir, "com.example:plugin:1.0")))

        result.shouldBeInstanceOf<AssemblyResult.Assembled>()
        result.registry.resolveRoot("settings") shouldNotBe null   // bootstrap
        result.registry.resolveRoot("foo") shouldNotBe null        // plugin
    }

    test("folds several plugin schemas across roots (parallel parse path) into one registry") {
        val a = schemaDir("a.jar", mapOf("META-INF/xdl/a.xdls" to "root A { a { name: String } }"))
        val b = schemaDir("b.jar", mapOf("META-INF/xdl/b.xdls" to "root B { b { count: Int } }"))
        val c = schemaDir("c.jar", mapOf("META-INF/xdl/c.xdls" to "root C { c { on: Bool } }"))

        val result = assemble(listOf(
            SchemaRoot(a, "com.example:a:1.0"),
            SchemaRoot(b, "com.example:b:1.0"),
            SchemaRoot(c, "com.example:c:1.0"),
        ))

        result.shouldBeInstanceOf<AssemblyResult.Assembled>()
        result.registry.resolveRoot("settings") shouldNotBe null   // bootstrap
        result.registry.resolveRoot("a") shouldNotBe null
        result.registry.resolveRoot("b") shouldNotBe null
        result.registry.resolveRoot("c") shouldNotBe null
    }

    test("a SYNTACTICALLY malformed plugin schema fails with located diagnostics (parse-error path)") {
        // See `buildParallel` in `SettingsRegistryAssembler.kt`.
        val dir = schemaDir("syntax.jar", mapOf(
            "META-INF/xdl/syntax.xdls" to "root Bad {\n  bad {\n    x: 123\n  }\n}\n",
        ))

        val result = assemble(listOf(SchemaRoot(dir, "com.example:syntax:1.0")))

        result.shouldBeInstanceOf<AssemblyResult.Failed>()
        result.errors.isEmpty() shouldBe false
        Regex("""syntax\.jar!META-INF/xdl/syntax\.xdls:\d+:\d+""").containsMatchIn(result.diagnostics) shouldBe true
    }

    test("a malformed plugin schema fails with file:line:column diagnostics naming the jar entry") {
        val dir = schemaDir("bad.jar", mapOf(
            "META-INF/xdl/bad.xdls" to unresolvedReferenceSchema,
        ))

        val result = assemble(listOf(SchemaRoot(dir, "com.example:bad:1.0")))

        result.shouldBeInstanceOf<AssemblyResult.Failed>()
        result.errors.isEmpty() shouldBe false
        result.diagnostics shouldContain "bad.jar!META-INF/xdl/bad.xdls:"
        Regex("""bad\.jar!META-INF/xdl/bad\.xdls:\d+:\d+""").containsMatchIn(result.diagnostics) shouldBe true
    }

    test("plugin extensions resolve in documentName order regardless of classpath-root order") {
        // See `SettingsRegistryAssembler.assemble`.
        val base = schemaDir("base.jar", mapOf("META-INF/xdl/base.xdls" to "root App { app { name: String } }"))
        val aext = schemaDir("a.jar", mapOf("META-INF/xdl/aext.xdls" to "extension AExt for App { aext { x: Int } }"))
        val bext = schemaDir("b.jar", mapOf("META-INF/xdl/bext.xdls" to "extension BExt for App { bext { y: Int } }"))
        val forward = listOf(
            SchemaRoot(base, "com.example:base:1.0"),
            SchemaRoot(aext, "com.example:a:1.0"),
            SchemaRoot(bext, "com.example:b:1.0"),
        )

        fun extensionOrder(roots: List<SchemaRoot>): List<String> {
            val result = assemble(roots)
            result.shouldBeInstanceOf<AssemblyResult.Assembled>()
            val app = result.registry.resolveRoot("app")!!
            return result.registry.extensionsFor(app).map { it.qname.last }
        }

        extensionOrder(forward) shouldBe listOf("AExt", "BExt")
        extensionOrder(forward.reversed()) shouldBe listOf("AExt", "BExt")
    }

    test("same-named roots keep distinct diagnostics: the error names the owning component") {
        val good = schemaDir("plugin.jar", mapOf(
            "META-INF/xdl/good.xdls" to "root Good { good { name: String } }",
        ))
        val bad = schemaDir("plugin.jar", mapOf(
            "META-INF/xdl/bad.xdls" to unresolvedReferenceSchema,
        ))

        val result = assemble(listOf(
            SchemaRoot(good, "com.example:good:1.0"),
            SchemaRoot(bad, "com.example:bad:1.0"),
        ))

        result.shouldBeInstanceOf<AssemblyResult.Failed>()
        // See `ClasspathSchemaLoader`, for the root name of a root that shares its name.
        Regex("""plugin\.jar@com\.example:bad:1\.0!META-INF/xdl/bad\.xdls:3:\d+""").containsMatchIn(result.diagnostics) shouldBe true
    }
})
