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
import org.gradle.api.xdl.internal.UniverseComposition
import xdl.classpath.ProjectOwner
import xdl.classpath.SchemaRoot
import xdl.classpath.schemaDir
import xdl.gradle.defaults.PluginContribution
import java.io.File

/** The compositions that [UniverseComposer] builds and copies. */
class UniverseComposerSpec : FunSpec({

    test("carries the project-owner identity through the root entries") {
        val root = schemaDir("build-logic.jar", mapOf(
            "META-INF/xdl/bl.xdls" to "root Bl { bl { v: Int } }",
        ))

        val composition = UniverseComposer.compose(schemaRoots = listOf(
            SchemaRoot(root, "project ':build-logic'", ProjectOwner(":build-logic", ":")),
        ))

        val entry = composition.classpathRoots.single()
        entry.owningBuildPath shouldBe ":build-logic"
        entry.owningProjectPath shouldBe ":"
        entry.toSchemaRoot() shouldBe SchemaRoot(root, "project ':build-logic'", ProjectOwner(":build-logic", ":"))
    }

    test("carries the bootstrap schemas text-carried, so a consumer mirrors the COMPOSING side's bootstrap") {
        val composition = UniverseComposer.compose()

        composition.bootstrapSchemas.map { it.documentName } shouldBe
            BootstrapSchemas.all().map { it.documentName }
        composition.bootstrapSchemas.map { it.source } shouldBe
            BootstrapSchemas.all().map { it.source }
    }

    test("maps plugin contributions 1:1 including presets") {
        val composition = UniverseComposer.compose(pluginDefaults = listOf(
            PluginContribution("com.example.jvm", "defaults [ Jvm { jvm { v = 1 } } ]", listOf("com.example.base"), "presets [ p: Jvm { } ]"),
        ))

        val entry = composition.pluginDefaults.single()
        entry.pluginId shouldBe "com.example.jvm"
        entry.defaults shouldBe "defaults [ Jvm { jvm { v = 1 } } ]"
        entry.presets shouldBe "presets [ p: Jvm { } ]"
        entry.dependsOn shouldBe listOf("com.example.base")
    }

    test("withPluginDefaults completes the composition without touching the other legs") {
        val root = schemaDir("acme-plugin-1.0.jar", mapOf(
            "META-INF/xdl/acme.xdls" to "root Acme { acme { v: Int } }",
        ))
        val early = UniverseComposer.compose(schemaRoots = listOf(SchemaRoot(root, "com.example:acme-plugin:1.0")))

        val completed = early.withPluginDefaults(listOf(PluginContribution("com.example.p", "", emptyList())))

        completed.pluginDefaults.map { it.pluginId } shouldBe listOf("com.example.p")
        completed.classpathRoots shouldBe early.classpathRoots
        completed.bootstrapSchemas shouldBe early.bootstrapSchemas
    }

    test("materialize deep-copies a FOREIGN composition through the shared interfaces alone") {
        val foreign = object : UniverseComposition {
            override fun getBootstrapSchemas() = listOf(object : UniverseComposition.BootstrapSchema {
                override fun getDocumentName() = "boot.xdls"
                override fun getSource() = "package p"
            })
            override fun getClasspathRoots() = listOf(object : UniverseComposition.ClasspathRootEntry {
                override fun getDirectory() = File("/tmp/root")
                override fun getOwner() = "org.gradle:gradle-xdl-jvm-ecosystem:9.7"
                override fun getOwningBuildPath(): String? = null
                override fun getOwningProjectPath(): String? = null
            })
            override fun getAppliedBuilds() = listOf(object : UniverseComposition.AppliedBuildEntry {
                override fun getBuildPath() = ":b"
                override fun getProjectPath() = ":"
            })
            override fun getPluginDefaults() = listOf(object : UniverseComposition.PluginDefaultEntry {
                override fun getPluginId() = "p"
                override fun getDefaults() = "d"
                override fun getPresets() = "pre"
                override fun getDependsOn() = listOf("q")
            })
        }

        val copy = UniverseComposer.materialize(foreign)

        copy.bootstrapSchemas.single().documentName shouldBe "boot.xdls"
        copy.classpathRoots.single().owner shouldBe "org.gradle:gradle-xdl-jvm-ecosystem:9.7"
        copy.appliedBuilds.single().buildPath shouldBe ":b"
        copy.pluginDefaults.single().presets shouldBe "pre"
    }
})
