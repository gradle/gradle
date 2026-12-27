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

import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.shouldBe
import xdl.editor.model.ClassRef
import xdl.editor.model.Control
import xdl.editor.model.EditorModelJson
import xdl.editor.model.Node
import xdl.json.Json
import xdl.lsp.planner.PlannerCommands
import xdl.lsp.planner.PlannerServerExtension
import xdl.lsp.support.ExtensionFixture
import xdl.lsp.support.ExtensionFixture.Companion.uriOf
import java.io.File

/**
 * The class references of the editor model, which [ClassRefSlotsAdapter] reads with [ClassRefs]
 * (`docs/specs/visual-editor-model.md` §5.1). [ExtensionFixture] runs [PlannerServerExtension] in the coordinator, in
 * process, over a stand-in for the Gradle bootstrap. [PlannerServerExtension] finds [ClassRefSlotsAdapter] through the
 * service file of this module.
 */
class ClassRefSlotsAdapterSpec : FunSpec({

    /**
     * The Gradle bootstrap, reduced to its `ClassRef` types and three properties of its plugin descriptor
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
     * The schema of the build. Its `implementationClass` and `reactions` are named like the class slots of the plugin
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
        val (fx, ws) = ExtensionFixture.withSchema(tempdir(), schema, listOf(PlannerServerExtension()), bootstrap, withDefaultsHost = false)
        return autoClose(fx) to ws
    }

    fun ExtensionFixture.model(uri: String): Node =
        EditorModelJson.decode(Json.parse(executeCommand(PlannerCommands.EDITOR_MODEL, listOf(uri)).get() as String)).root!!

    fun Node.child(name: String): Node = children.single { it.name == name }
    fun Node.textControl(): Control.Text = when (val c = type.control) {
        is Control.Text -> c
        is Control.ListOf -> c.element as Control.Text
        else -> error("no text control on $id: $c")
    }

    test("a plugin descriptor's class slots carry what class they take") {
        val (fx, ws) = setUp()
        val uri = uriOf(File(ws, "p.gradle.xdl"))
        fx.open(uri, "plugin {\n  implementationClass :a.Main\n  reactions [:a.R]\n}\n")
        val root = fx.model(uri)
        root.child("implementationClass").textControl().classRef shouldBe ClassRef("org.gradle.api.Plugin", nestedAllowed = false)
        val reactions = root.child("reactions")
        reactions.textControl().classRef shouldBe ClassRef("org.gradle.api.xdl.Reaction")
        reactions.children.single().textControl().classRef shouldBe ClassRef("org.gradle.api.xdl.Reaction")
        root.child("tags").textControl().classRef shouldBe null
    }

    test("any other ClassRef slot takes any class; a plain symbol, or another ClassRef, takes none") {
        val (fx, ws) = setUp()
        val uri = uriOf(File(ws, "a.gradle.xdl"))
        fx.open(uri, "app {\n}\n")
        val root = fx.model(uri)
        root.child("entry").textControl().classRef shouldBe ClassRef()
        root.child("main").textControl().classRef shouldBe ClassRef()
        root.child("implementationClass").textControl().classRef shouldBe null
        root.child("other").textControl().classRef shouldBe null
    }

    test("a slot of the build's own typed by one of the bootstrap's class kinds takes that kind, whatever its name") {
        val (fx, ws) = setUp()
        val uri = uriOf(File(ws, "a.gradle.xdl"))
        fx.open(uri, "app {\n}\n")
        val root = fx.model(uri)
        root.child("reactions").textControl().classRef shouldBe ClassRef("org.gradle.api.Plugin", nestedAllowed = false)
        root.child("handlers").textControl().classRef shouldBe ClassRef("org.gradle.api.xdl.Reaction")
        root.child("anyClass").textControl().classRef shouldBe ClassRef()
    }
})
