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

package xdl.lsp.gradle

import com.google.gson.JsonObject
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import io.kotest.engine.spec.tempdir
import xdl.lsp.support.ExtensionFixture
import xdl.lsp.support.ExtensionFixture.Companion.uriOf
import java.io.File

/**
 * The recognition of the class slots of [ClassRefs] (`docs/specs/intellij-lsp4ij-plugin.md` §4.9), and the completion
 * marker of [GradleServerExtension] with its option. [ExtensionFixture] runs the extension in the coordinator of the
 * server, in process.
 */
class ClassRefSpec : FunSpec({

    /**
     * The Gradle bootstrap, reduced to its `ClassRef` types and three slots of its plugin descriptor
     * (`settings-bootstrap.xdls` in `:xdl-runtime`).
     */
    val bootstrap = """
        type ClassRef = Symbol
        type PluginClassRef = ClassRef
        type ReactionClassRef = ClassRef

        closed root PluginDescriptor {
          plugin {
            implementationClass: PluginClassRef?
            reactions: [ReactionClassRef]?
            tags: [String]?
          }
        }
    """.trimIndent() + "\n"

    /**
     * The schema of the build. Its `implementationClass` and `reactions` are named like the slots of a plugin
     * descriptor, but are a plain symbol and a `PluginClassRef`. Its `other` has the package's own `ClassRef`, a type
     * other than the bootstrap's.
     */
    val schema = """
        package app

        type ClassRef = Symbol
        type Main = xdl.gradle.bootstrap.ClassRef
        type Handler = xdl.gradle.bootstrap.ReactionClassRef

        root App {
          app {
            entry: xdl.gradle.bootstrap.ClassRef?
            main: Main?
            implementationClass: Symbol?
            other: ClassRef?
            reactions: xdl.gradle.bootstrap.PluginClassRef?
            handlers: [Handler]?
            anyClass: xdl.gradle.bootstrap.ClassRef?
          }
        }
    """.trimIndent() + "\n"

    fun setUp(): Pair<ExtensionFixture, File> {
        val (fx, ws) = ExtensionFixture.withSchema(tempdir(), schema, listOf(GradleServerExtension()), bootstrap, withDefaultsHost = false)
        return autoClose(fx) to ws
    }

    fun List<CompletionItem>.markers(): List<JsonObject> =
        mapNotNull { (it.data as? JsonObject)?.getAsJsonObject(ClassRefs.MARKER_KEY) }

    fun ExtensionFixture.markedSlot(uri: String, line: Int, character: Int): ClassRef? {
        val markers = complete(uri, line, character).markers()
        if (markers.isEmpty()) return null
        val marker = markers.single()
        return ClassRef(marker.get("supertype")?.asString, marker.get("nested")?.asBoolean ?: true)
    }

    test("a plugin descriptor's class slots carry what class they take") {
        val (fx, ws) = setUp()
        fx.initialize(mapOf(ClassRefs.OPTION to true))
        val uri = uriOf(File(ws, "p.gradle.xdl"))
        fx.open(uri, "plugin {\n  implementationClass :a.Main\n  reactions [:a.R, :b]\n  tags [:x]\n}\n")
        fx.markedSlot(uri, 1, 29) shouldBe ClassRef("org.gradle.api.Plugin", nestedAllowed = false)
        fx.markedSlot(uri, 2, 17) shouldBe ClassRef("org.gradle.api.xdl.Reaction")
        fx.markedSlot(uri, 2, 21) shouldBe ClassRef("org.gradle.api.xdl.Reaction")
        fx.markedSlot(uri, 3, 10) shouldBe null
    }

    test("any other ClassRef slot takes any class; a plain symbol, or another ClassRef, takes none") {
        val (fx, ws) = setUp()
        fx.initialize(mapOf(ClassRefs.OPTION to true))
        val uri = uriOf(File(ws, "a.gradle.xdl"))
        fx.open(uri, "app {\n  entry :x\n  main :x\n  implementationClass :x\n  other :x\n}\n")
        fx.markedSlot(uri, 1, 10) shouldBe ClassRef()
        fx.markedSlot(uri, 2, 9) shouldBe ClassRef()
        fx.markedSlot(uri, 3, 24) shouldBe null
        fx.markedSlot(uri, 4, 10) shouldBe null
    }

    test("a slot of the build's own typed by one of the bootstrap's class kinds takes that kind, whatever its name") {
        val (fx, ws) = setUp()
        fx.initialize(mapOf(ClassRefs.OPTION to true))
        val uri = uriOf(File(ws, "a.gradle.xdl"))
        fx.open(uri, "app {\n  reactions :x\n  handlers [:x]\n  anyClass :x\n}\n")
        fx.markedSlot(uri, 1, 14) shouldBe ClassRef("org.gradle.api.Plugin", nestedAllowed = false)
        fx.markedSlot(uri, 2, 14) shouldBe ClassRef("org.gradle.api.xdl.Reaction")
        fx.markedSlot(uri, 3, 13) shouldBe ClassRef()
    }

    test("a completion at a class slot carries the marker, with the symbol typed so far") {
        val (fx, ws) = setUp()
        fx.initialize(mapOf(ClassRefs.OPTION to true))
        val uri = uriOf(File(ws, "p.gradle.xdl"))
        val text = "plugin {\n  implementationClass :a.M\n  reactions [:a.R, ]\n  tags []\n}\n"
        fx.open(uri, text)

        val atImplementation = fx.complete(uri, 1, 26)
        atImplementation.markers().single().toString() shouldBe """{"supertype":"org.gradle.api.Plugin","nested":false}"""
        val marker = atImplementation.single { it.data is JsonObject }
        marker.textEdit.left.range shouldBe Range(Position(1, 22), Position(1, 26))

        val atReaction = fx.complete(uri, 2, 19)
        atReaction.markers().single().toString() shouldBe """{"supertype":"org.gradle.api.xdl.Reaction"}"""
        atReaction.single { it.data is JsonObject }.textEdit shouldBe null

        fx.complete(uri, 3, 8).markers().shouldBeEmpty()
    }

    test("a bare colon is the symbol typed so far: the marker replaces it") {
        val (fx, ws) = setUp()
        fx.initialize(mapOf(ClassRefs.OPTION to true))
        val uri = uriOf(File(ws, "p.gradle.xdl"))
        fx.open(uri, "plugin {\n  implementationClass :\n}\n")

        val atImplementation = fx.complete(uri, 1, 23)
        atImplementation.markers().single().toString() shouldBe """{"supertype":"org.gradle.api.Plugin","nested":false}"""
        atImplementation.single { it.data is JsonObject }.textEdit.left.range shouldBe Range(Position(1, 22), Position(1, 23))
    }

    test("a slot of the build's own takes any class; a plain symbol has no marker") {
        val (fx, ws) = setUp()
        fx.initialize(mapOf(ClassRefs.OPTION to true))
        val uri = uriOf(File(ws, "a.gradle.xdl"))
        fx.open(uri, "app {\n  entry :x\n  implementationClass :y\n}\n")
        fx.complete(uri, 1, 10).markers().single().toString() shouldBe "{}"
        fx.complete(uri, 2, 24).markers().shouldBeEmpty()
    }

    test("a client that did not ask gets no marker") {
        val (fx, ws) = setUp()
        val uri = uriOf(File(ws, "p.gradle.xdl"))
        fx.open(uri, "plugin {\n  implementationClass :a\n}\n")
        fx.complete(uri, 1, 24).markers().shouldBeEmpty()
    }
})
