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

package xdl.classpath

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import kotlin.io.path.createTempDirectory

/**
 * The reading of packed schemas and plugin descriptors by [ClasspathSchemaLoader], from extracted directories and from
 * jars, with the document names it gives them.
 */
class ClasspathSchemaLoaderSpec : FunSpec({

    test("loads a single xdls entry from META-INF/xdl/") {
        val out = extractedJar("a.jar", mapOf(
            "META-INF/xdl/foo.xdls" to "root Foo { foo {} }",
        ))

        val schemas = ClasspathSchemaLoader.loadDirectories(listOf(SchemaRoot(out, null)))

        schemas.size shouldBe 1
        schemas[0].source shouldBe "root Foo { foo {} }"
        schemas[0].documentName shouldContain "a.jar"
        schemas[0].documentName shouldContain "META-INF/xdl/foo.xdls"
    }

    test("loads xdls entries from nested paths under META-INF/xdl/") {
        val out = extractedJar("nested.jar", mapOf(
            "META-INF/xdl/a.xdls" to "root A { a {} }",
            "META-INF/xdl/sub/b.xdls" to "root B { b {} }",
            "META-INF/xdl/sub/deep/c.xdls" to "root C { c {} }",
        ))

        val schemas = ClasspathSchemaLoader.loadDirectories(listOf(SchemaRoot(out, null)))

        schemas.map { it.source } shouldContainExactlyInAnyOrder listOf(
            "root A { a {} }",
            "root B { b {} }",
            "root C { c {} }",
        )
    }

    test("ignores non-xdls files and files outside META-INF/xdl/") {
        val out = extractedJar("mixed.jar", mapOf(
            "META-INF/xdl/yes.xdls" to "root Yes { yes {} }",
            "META-INF/xdl/readme.txt" to "ignore me",
            "META-INF/xdl/notes.md" to "ignore me too",
            "other/place/no.xdls" to "root No { no {} }",
            "META-INF/other/no.xdls" to "root No { no {} }",
        ))

        val schemas = ClasspathSchemaLoader.loadDirectories(listOf(SchemaRoot(out, null)))

        schemas.map { it.source } shouldContainExactlyInAnyOrder listOf(
            "root Yes { yes {} }",
        )
    }

    test("loads from multiple jars in order") {
        // TODO: Assert the order of the schemas, with `shouldContainExactly`. Today the test passes whatever their
        // order.
        val aOut = extractedJar("a.jar", mapOf("META-INF/xdl/a.xdls" to "root A { a {} }"))
        val bOut = extractedJar("b.jar", mapOf("META-INF/xdl/b.xdls" to "root B { b {} }"))

        val schemas = ClasspathSchemaLoader.loadDirectories(listOf(SchemaRoot(aOut, null), SchemaRoot(bOut, null)))

        schemas.map { it.source } shouldContainExactlyInAnyOrder listOf(
            "root A { a {} }",
            "root B { b {} }",
        )
    }

    test("empty classpath yields empty list") {
        ClasspathSchemaLoader.loadDirectories(emptyList()) shouldBe emptyList()
    }

    test("extract copies only schema entries, preserving nested paths") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val jar = tmp.resolve("plugin.jar")
        writeJar(jar, mapOf(
            "META-INF/xdl/a.xdls" to "root A { a {} }",
            "META-INF/xdl/sub/b.xdls" to "root B { b {} }",
            "META-INF/gradle/no-kotlin-dsl-extensions.marker" to "",
            "META-INF/xdl/readme.txt" to "ignore me",
            "other/place/no.xdls" to "ignore me too",
        ))
        val out = tmp.resolve("out/plugin.jar").toFile()

        ClasspathSchemaLoader.extract(jar.toFile()) { out } shouldBe 2

        out.resolve("META-INF/xdl/a.xdls").readText() shouldBe "root A { a {} }"
        out.resolve("META-INF/xdl/sub/b.xdls").readText() shouldBe "root B { b {} }"
        // The marker, metadata of the distribution build, is outside `PACKED_ROOT`.
        out.resolve("META-INF/gradle").exists() shouldBe false
        out.resolve("META-INF/xdl/readme.txt").exists() shouldBe false
        out.resolve("other").exists() shouldBe false
    }

    test("extract never asks for an output directory for a schema-less jar") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val jar = tmp.resolve("plain.jar")
        writeJar(jar, mapOf("META-INF/MANIFEST.MF" to "Manifest-Version: 1.0", "com/x/Foo.txt" to ""))

        var supplied = false
        val count = ClasspathSchemaLoader.extract(jar.toFile()) {
            supplied = true
            tmp.resolve("out").toFile()
        }

        count shouldBe 0
        supplied shouldBe false
    }

    test("loadDirectories names each schema <dirname>!<relative-path>") {
        val dir = schemaDir("plugin.jar", mapOf(
            "META-INF/xdl/a.xdls" to "root A { a {} }",
            "META-INF/xdl/sub/b.xdls" to "root B { b {} }",
            "META-INF/xdl/readme.txt" to "ignore me",
        ))

        val schemas = ClasspathSchemaLoader.loadDirectories(listOf(SchemaRoot(dir, "com.example:plugin:1.0")))

        schemas.map { it.documentName } shouldContainExactlyInAnyOrder listOf(
            "plugin.jar!META-INF/xdl/a.xdls",
            "plugin.jar!META-INF/xdl/sub/b.xdls",
        )
        schemas.first { it.documentName.endsWith("a.xdls") }.source shouldBe "root A { a {} }"
    }

    test("same-named roots disambiguate with their component id; distinct names stay plain") {
        val a = schemaDir("plugin.jar", mapOf("META-INF/xdl/s.xdls" to "root A { a {} }"))
        val b = schemaDir("plugin.jar", mapOf("META-INF/xdl/s.xdls" to "root B { b {} }"))
        val c = schemaDir("other.jar", mapOf("META-INF/xdl/s.xdls" to "root C { c {} }"))

        val schemas = ClasspathSchemaLoader.loadDirectories(listOf(
            SchemaRoot(a, "com.example:a:1.0"),
            SchemaRoot(b, "project :build-logic"),
            SchemaRoot(c, "com.example:c:1.0"),
        ))

        schemas.map { it.documentName } shouldContainExactlyInAnyOrder listOf(
            "plugin.jar@com.example:a:1.0!META-INF/xdl/s.xdls",
            "plugin.jar@project :build-logic!META-INF/xdl/s.xdls",
            "other.jar!META-INF/xdl/s.xdls",
        )
    }

    test("roots without an owner fall back to the directory path on collision") {
        val a = schemaDir("plugin.jar", mapOf("META-INF/xdl/s.xdls" to "root A { a {} }"))
        val b = schemaDir("plugin.jar", mapOf("META-INF/xdl/s.xdls" to "root B { b {} }"))

        val names = ClasspathSchemaLoader.loadDirectories(listOf(SchemaRoot(a, null), SchemaRoot(b, null)))
            .map { it.documentName }

        names shouldContainExactlyInAnyOrder listOf(
            "plugin.jar@${a.absolutePath}!META-INF/xdl/s.xdls",
            "plugin.jar@${b.absolutePath}!META-INF/xdl/s.xdls",
        )
    }

    test("same-named jars disambiguate by full path in descriptorDocsFromJars") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val a = tmp.resolve("a/plugin.jar")
        val b = tmp.resolve("b/plugin.jar")
        writeJar(a, mapOf("META-INF/xdl/com.example.s.xdl" to "plugin { a {} }"))
        writeJar(b, mapOf("META-INF/xdl/com.example.s.xdl" to "plugin { b {} }"))

        val names = ClasspathSchemaLoader.descriptorDocsFromJars(listOf(a.toFile(), b.toFile())).map { it.documentName }

        names shouldContainExactlyInAnyOrder listOf(
            "plugin.jar@${a.toFile().absolutePath}!META-INF/xdl/com.example.s.xdl",
            "plugin.jar@${b.toFile().absolutePath}!META-INF/xdl/com.example.s.xdl",
        )
    }

    test("output feeds SchemaRegistry.build successfully") {
        val out = extractedJar("lib.jar", mapOf(
            "META-INF/xdl/foo.xdls" to "root Foo { foo { name: String } }",
        ))

        val result = SchemaRegistry.build(ClasspathSchemaLoader.loadDirectories(listOf(SchemaRoot(out, null))))

        result.shouldBeInstanceOf<RegistryBuildResult.Built>()
        result.registry.resolveRoot("foo") shouldNotBe null
    }

    test("allPluginIdsFromJars unions defaults-descriptor ids and gradle-plugins descriptor ids") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val a = tmp.resolve("a.jar")
        val b = tmp.resolve("b.jar")
        writeJar(a, mapOf(
            "META-INF/xdl/com.example.foo.xdl" to "plugin { defaults { t {} } }",
            "META-INF/xdl/schema.xdls" to "root T { t {} }",
        ))
        // A plugin with no packed descriptor, and only the descriptor of Gradle.
        writeJar(b, mapOf(
            "META-INF/gradle-plugins/com.example.reactionsOnly.properties" to "implementation-class=com.example.Foo",
        ))

        ClasspathSchemaLoader.allPluginIdsFromJars(listOf(a.toFile(), b.toFile(), tmp.resolve("missing.jar").toFile())) shouldBe
            setOf("com.example.foo", "com.example.reactionsOnly")
    }

    test("allPluginIdsFromJars ignores non-properties files under META-INF/gradle-plugins/") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val jar = tmp.resolve("a.jar")
        writeJar(jar, mapOf(
            "META-INF/gradle-plugins/com.example.real.properties" to "implementation-class=com.example.Foo",
            "META-INF/gradle-plugins/readme.txt" to "ignore me",
        ))

        ClasspathSchemaLoader.allPluginIdsFromJars(listOf(jar.toFile())) shouldBe setOf("com.example.real")
    }

    test("descriptorDocsFromJars reads a packed .xdl entry as a plugin descriptor doc") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val jar = tmp.resolve("plugin.jar")
        writeJar(jar, mapOf(
            "META-INF/xdl/com.example.base.xdl" to "plugin { defaults { t {} } }",
        ))

        val docs = ClasspathSchemaLoader.descriptorDocsFromJars(listOf(jar.toFile()))

        docs shouldBe listOf(
            PluginDescriptorDoc(
                pluginId = "com.example.base",
                documentName = "plugin.jar!META-INF/xdl/com.example.base.xdl",
                source = "plugin { defaults { t {} } }",
            ),
        )
    }

    test("descriptorDocsFromJars returns empty list for a schemas-only jar") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val jar = tmp.resolve("schemas.jar")
        writeJar(jar, mapOf(
            "META-INF/xdl/foo.xdls" to "root Foo { foo {} }",
        ))

        ClasspathSchemaLoader.descriptorDocsFromJars(listOf(jar.toFile())) shouldBe emptyList()
    }

    test("descriptorDocsFromJars follows jar order across jars; skips a missing jar silently") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val a = tmp.resolve("a.jar")
        val b = tmp.resolve("b.jar")
        writeJar(a, mapOf("META-INF/xdl/com.example.a.xdl" to "plugin { a {} }"))
        writeJar(b, mapOf("META-INF/xdl/com.example.b.xdl" to "plugin { b {} }"))

        val docs = ClasspathSchemaLoader.descriptorDocsFromJars(
            listOf(a.toFile(), tmp.resolve("missing.jar").toFile(), b.toFile())
        )

        docs.map { it.pluginId } shouldBe listOf("com.example.a", "com.example.b")
    }

    test("descriptorDocsFromJars orders entries within one jar by path") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val jar = tmp.resolve("multi.jar")
        writeJar(jar, mapOf(
            "META-INF/xdl/z.xdl" to "plugin { z {} }",
            "META-INF/xdl/a.xdl" to "plugin { a {} }",
        ))

        val docs = ClasspathSchemaLoader.descriptorDocsFromJars(listOf(jar.toFile()))

        docs.map { it.pluginId } shouldBe listOf("a", "z")
    }

    test("descriptorDocsFromJars keeps both entries when the same plugin id is packed in two jars") {
        val tmp = createTempDirectory("xdl-classpath-test")
        val a = tmp.resolve("a.jar")
        val b = tmp.resolve("b.jar")
        writeJar(a, mapOf("META-INF/xdl/com.example.dup.xdl" to "plugin { a {} }"))
        writeJar(b, mapOf("META-INF/xdl/com.example.dup.xdl" to "plugin { b {} }"))

        val docs = ClasspathSchemaLoader.descriptorDocsFromJars(listOf(a.toFile(), b.toFile()))

        docs.map { it.pluginId } shouldBe listOf("com.example.dup", "com.example.dup")
        docs.map { it.source } shouldBe listOf("plugin { a {} }", "plugin { b {} }")
    }
})
