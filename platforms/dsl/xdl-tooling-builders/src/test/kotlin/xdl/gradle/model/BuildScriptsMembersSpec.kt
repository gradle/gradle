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

package xdl.gradle.model

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.lsp.manifest.BOOTSTRAP_OWNER
import xdl.classpath.ProjectOwner
import xdl.classpath.SchemaRoot
import xdl.gradle.UniverseComposer
import kotlin.io.path.createTempDirectory

/** The members of a build-scripts universe from a composition ([buildScriptsMembers]). */
class BuildScriptsMembersSpec : FunSpec({

    fun root(jarName: String, entries: Map<String, String>, project: ProjectOwner? = null): SchemaRoot {
        val dir = createTempDirectory("xdl-root").resolve(jarName).toFile()
        for ((path, content) in entries) {
            val file = dir.resolve(path)
            file.parentFile.mkdirs()
            file.writeText(content)
        }
        return SchemaRoot(dir, "org.gradle:$jarName:1.0", project)
    }

    fun nonBootstrap(members: List<MemberData>) = members.filterNot { it.owner == BOOTSTRAP_OWNER }

    test("an injected built-in ecosystem library folds like any external root, owned by its module coordinate") {
        val builtin = root("gradle-xdl-jvm-ecosystem-9.7.0.jar", mapOf(
            "META-INF/xdl/jvm.xdls" to "root JavaLibrary { javaLibrary { v: Int } }",
        ))
        val thirdParty = root("acme-plugin-1.0.jar", mapOf(
            "META-INF/xdl/acme.xdls" to "root Acme { acme { v: Int } }",
        ))

        val members = buildScriptsMembers(UniverseComposer.compose(schemaRoots = listOf(builtin, thirdParty)))

        nonBootstrap(members).map { it.documentName } shouldBe listOf(
            "gradle-xdl-jvm-ecosystem-9.7.0.jar!META-INF/xdl/jvm.xdls",
            "acme-plugin-1.0.jar!META-INF/xdl/acme.xdls",
        )
        nonBootstrap(members).first().owner shouldBe "org.gradle:gradle-xdl-jvm-ecosystem-9.7.0.jar:1.0"
    }

    test("external roots fold as derived members") {
        val plain = root("plain-plugin-1.0.jar", mapOf(
            "META-INF/xdl/plain.xdls" to "root Plain { plain { v: Int } }",
        ))

        val members = buildScriptsMembers(UniverseComposer.compose(schemaRoots = listOf(plain)))

        nonBootstrap(members).map { it.documentName } shouldBe listOf("plain-plugin-1.0.jar!META-INF/xdl/plain.xdls")
    }

    test("a project-owned root contributes no derived member — it folds via live source instead") {
        val projectOwned = root(
            "build-logic.jar",
            mapOf("META-INF/xdl/bl.xdls" to "root Bl { bl { v: Int } }"),
            project = ProjectOwner(":build-logic", ":"),
        )

        val members = buildScriptsMembers(UniverseComposer.compose(schemaRoots = listOf(projectOwned)))

        nonBootstrap(members) shouldBe emptyList()
    }

    test("the bootstrap members carry the composition's text under the bootstrap owner") {
        val members = buildScriptsMembers(UniverseComposer.compose())
        val composition = UniverseComposer.compose()

        members.map { it.owner }.distinct() shouldBe listOf(BOOTSTRAP_OWNER)
        members.map { it.documentName } shouldBe composition.bootstrapSchemas.map { it.documentName }
        members.map { it.sourceText } shouldBe composition.bootstrapSchemas.map { it.source }
    }
})
