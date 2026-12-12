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
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import xdl.lsp.manifest.KIND_BUILD_SCRIPTS
import xdl.lsp.manifest.KIND_PLUGIN_SOURCES
import xdl.lsp.manifest.MEMBER_KIND_DESCRIPTOR
import xdl.lsp.manifest.Member
import xdl.lsp.manifest.PluginDefault
import xdl.lsp.manifest.ROLE_CONFIG
import xdl.lsp.manifest.ROLE_DEFAULTS
import xdl.lsp.manifest.ROLE_LIBRARY
import xdl.lsp.manifest.ROLE_SOURCE
import xdl.lsp.manifest.SETTINGS_FILE
import xdl.lsp.manifest.LAYER_PROJECT
import xdl.lsp.manifest.Selector
import java.io.File

/** The mapping and the composition of the universe models of a build tree ([MultiverseAssembler]), with no Gradle. */
class MultiverseAssemblerSpec : FunSpec({

    fun schemaSources(
        buildPath: String, projectPath: String, rootDir: String, selectors: List<SelectorData>,
        members: List<MemberData> = emptyList(), projectDependencies: List<AppliedBuildData> = emptyList(),
    ) = UniverseData(
        KIND_PLUGIN_SOURCES, buildPath, File(rootDir), projectPath, selectors, members,
        projectDependencies = projectDependencies,
    )

    fun buildScripts(buildPath: String, rootDir: String, appliedBuilds: List<AppliedBuildData> = emptyList()) =
        UniverseData(
            KIND_BUILD_SCRIPTS, buildPath, File(rootDir), null,
            // The `config` selector and the settings `defaults` selector that `MultiverseFragmentBuilder` writes,
            // without their `paths` and `layer`. The helper leaves out the project `defaults` selector.
            listOf(
                SelectorData("config-scripts", File(rootDir), listOf("**/*.gradle.xdl"), ROLE_CONFIG),
                SelectorData("config-scripts", File(rootDir), listOf(SETTINGS_FILE), ROLE_DEFAULTS),
            ),
            emptyList(),
            appliedBuilds,
        )

    fun source(rootDir: String) = SelectorData("plugin-sources", File("$rootDir/src/main/xdl"), listOf("*.xdls", "*.xdl"), ROLE_SOURCE)

    test("a subproject plugin-sources universe gets its build root from the build's build-scripts universe") {
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            buildScripts(":build-logic", "/x/build-logic"),
            schemaSources(":build-logic", ":core", "/x/build-logic/core", listOf(source("/x/build-logic/core"))),
        ))

        resolved.first { it.kind == KIND_PLUGIN_SOURCES }.buildRootDir shouldBe File("/x/build-logic")
    }

    test("a library selector resolves to the owning project's live source dir by identity match") {
        // `:build-logic` depends on `:build-logic-core`. The `library` selector of `:build-logic` for it has the
        // extracted directory of the jar as its root.
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            schemaSources(":build-logic-core", ":", "/x/blc", listOf(source("/x/blc"))),
            schemaSources(":build-logic", ":", "/x/bl", listOf(
                source("/x/bl"),
                SelectorData("plugin-sources", File("/x/extracted/blc.jar"), listOf("*.xdls", "*.xdl"), ROLE_LIBRARY, ":build-logic-core", ":"),
            )),
        ))

        val lib = resolved.first { it.buildPath == ":build-logic" }.selectors.first { it.role == ROLE_LIBRARY }
        lib.root shouldBe File("/x/blc/src/main/xdl")
    }

    test("a descriptor-only sibling (zero .xdls, so no SchemaArtifacts-derived library selector) still folds in via projectDependencies") {
        // `:plugin-project-a` depends on `:plugin-project-b`, a project that ships no schema (see
        // `UniverseModel.projectDependencies`).
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            schemaSources(":build-logic", ":plugin-project-b", "/x/build-logic", listOf(source("/x/build-logic/plugin-project-b"))),
            schemaSources(
                ":build-logic", ":plugin-project-a", "/x/build-logic", listOf(source("/x/build-logic/plugin-project-a")),
                projectDependencies = listOf(AppliedBuildData(":build-logic", ":plugin-project-b")),
            ),
        ))

        val a = resolved.first { it.projectPath == ":plugin-project-a" }
        val lib = a.selectors.single { it.role == ROLE_LIBRARY }
        lib.root shouldBe File("/x/build-logic/plugin-project-b/src/main/xdl")
        lib.owningBuildPath shouldBe ":build-logic"
        lib.owningProjectPath shouldBe ":plugin-project-b"
    }

    test("an identity already covered by an ordinary library selector does not get a duplicate sibling fold") {
        // `:build-logic-core` ships schemas.
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            schemaSources(":build-logic-core", ":", "/x/blc", listOf(source("/x/blc"))),
            schemaSources(
                ":build-logic", ":", "/x/bl",
                listOf(
                    source("/x/bl"),
                    SelectorData("plugin-sources", File("/x/extracted/blc.jar"), listOf("*.xdls", "*.xdl"), ROLE_LIBRARY, ":build-logic-core", ":"),
                ),
                projectDependencies = listOf(AppliedBuildData(":build-logic-core", ":")),
            ),
        ))

        resolved.first { it.buildPath == ":build-logic" }.selectors.count { it.role == ROLE_LIBRARY } shouldBe 1
    }

    test("a projectDependencies identity with no matching plugin-sources universe contributes nothing") {
        // `:plain-java-lib` stands for a project with no plugin-sources universe, such as a Java project or a project
        // whose model failed.
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            schemaSources(
                ":", ":app", "/x", listOf(source("/x/app")),
                projectDependencies = listOf(AppliedBuildData(":", ":plain-java-lib")),
            ),
        ))

        resolved.single().selectors.count { it.role == ROLE_LIBRARY } shouldBe 0
    }

    test("the R3 fold folds only the root's applied closure (excludes an unapplied build / buildSrc)") {
        // The root build applies a plugin of `:build-logic`, and none of `:buildSrc`, which is on the classpath of the
        // build scripts.
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            buildScripts(":", "/x", appliedBuilds = listOf(AppliedBuildData(":build-logic", ":"))),
            schemaSources(":build-logic", ":", "/x/build-logic", listOf(source("/x/build-logic"))),
            schemaSources(":buildSrc", ":", "/x/buildSrc", listOf(source("/x/buildSrc"))),
        ))

        val root = resolved.first { it.kind == KIND_BUILD_SCRIPTS && it.buildPath == ":" }
        root.selectors.filter { it.role == ROLE_LIBRARY }.map { it.owningBuildPath } shouldContainExactly listOf(":build-logic")
    }

    test("each build-scripts universe folds in the plugins IT applies, not only the root's") {
        // The included build `:build-logic` applies a settings plugin of `:meta-logic`, which the root build does not
        // apply.
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            buildScripts(":", "/x", appliedBuilds = listOf(AppliedBuildData(":build-logic", ":"))),
            buildScripts(":build-logic", "/x/build-logic", appliedBuilds = listOf(AppliedBuildData(":meta-logic", ":"))),
            buildScripts(":meta-logic", "/x/meta-logic"),
            schemaSources(":build-logic", ":", "/x/build-logic", listOf(source("/x/build-logic"))),
            schemaSources(":meta-logic", ":", "/x/meta-logic", listOf(source("/x/meta-logic"))),
        ))

        fun foldsOf(buildPath: String) = resolved
            .first { it.kind == KIND_BUILD_SCRIPTS && it.buildPath == buildPath }
            .selectors.filter { it.role == ROLE_LIBRARY }.map { it.owningBuildPath }

        foldsOf(":build-logic") shouldContainExactly listOf(":meta-logic")
        foldsOf(":") shouldContainExactly listOf(":build-logic")
    }

    test("the defaults-host selector survives assembly (R3 fold doesn't drop or duplicate it)") {
        // The root build-scripts universe gains a `library` selector from the fold, beside its `defaults` selector.
        val resolved = MultiverseAssembler(tempdir()).assemble(listOf(
            buildScripts(":", "/x", appliedBuilds = listOf(AppliedBuildData(":build-logic", ":"))),
            schemaSources(":build-logic", ":", "/x/build-logic", listOf(source("/x/build-logic"))),
        ))

        val root = resolved.first { it.kind == KIND_BUILD_SCRIPTS && it.buildPath == ":" }
        root.selectors.filter { it.role == ROLE_DEFAULTS } shouldContainExactly
            listOf(Selector("config-scripts", File("/x"), listOf(SETTINGS_FILE), ROLE_DEFAULTS))
    }

    test("every wire field of a fully-populated selector / member / pluginDefault reaches the contract value") {
        // The input sets every field that a wire model and the format share, none to its default. See the region
        // "Wire to contract mappings" of `MultiverseAssembler`.
        val buildDir = tempdir()
        val resolved = MultiverseAssembler(buildDir).assemble(listOf(
            UniverseData(
                KIND_PLUGIN_SOURCES, ":build-logic", File("/x/build-logic"), ":lib",
                selectors = listOf(
                    SelectorData(
                        kind = "plugin-sources", root = File("/x/build-logic/lib/src/main/xdl"),
                        glob = listOf("*.xdls", "*.xdl"), role = ROLE_LIBRARY,
                        owningBuildPath = ":other", owningProjectPath = ":dep",
                        layer = LAYER_PROJECT, paths = listOf(File("/x/build-logic/lib/build.gradle.xdl")),
                    ),
                ),
                members = listOf(
                    MemberData(
                        documentName = "vendor.jar!META-INF/xdl/vendor.xdl", role = ROLE_LIBRARY,
                        readOnly = true, owner = "vendor:1.0", sourceFile = null, sourceText = "plugin {\n}\n",
                        owningBuildPath = ":other", owningProjectPath = ":dep",
                        kind = MEMBER_KIND_DESCRIPTOR, pluginId = "vendor",
                    ),
                ),
                pluginDefaults = listOf(PluginDefaultData("com.example.conv", "defaults [\n]", listOf("com.example.base"))),
            ),
        ))

        val u = resolved.single()
        // The owner of the `library` selector has no plugin-sources universe here (see
        // `MultiverseAssembler.resolveLibrarySelectors`).
        u.selectors.single() shouldBe Selector(
            kind = "plugin-sources", root = File("/x/build-logic/lib/src/main/xdl"),
            glob = listOf("*.xdls", "*.xdl"), role = ROLE_LIBRARY,
            owningBuildPath = ":other", owningProjectPath = ":dep",
            layer = LAYER_PROJECT, paths = listOf(File("/x/build-logic/lib/build.gradle.xdl")),
        )
        // `path` is the file that the assembler wrote `sourceText` to, and the comparison replaces it.
        val member = u.members.single()
        member.path.readText() shouldBe "plugin {\n}\n"
        member.copy(path = File("<materialized>")) shouldBe Member(
            documentName = "vendor.jar!META-INF/xdl/vendor.xdl", path = File("<materialized>"),
            role = ROLE_LIBRARY, readOnly = true, owner = "vendor:1.0",
            owningBuildPath = ":other", owningProjectPath = ":dep",
            kind = MEMBER_KIND_DESCRIPTOR, pluginId = "vendor",
        )
        u.pluginDefaults.single() shouldBe PluginDefault("com.example.conv", "defaults [\n]", listOf("com.example.base"))
    }

    test("a descriptor member's kind + pluginId survive materialization (R1)") {
        val buildDir = tempdir()
        val resolved = MultiverseAssembler(buildDir).assemble(listOf(
            schemaSources(":", ":lib", "/x", listOf(source("/x/lib")), members = listOf(
                MemberData(
                    "vendor.jar!META-INF/xdl/vendor.xdl", ROLE_LIBRARY, true, null, null,
                    "plugin {\n}\n", null, null, MEMBER_KIND_DESCRIPTOR, "vendor",
                ),
            )),
        ))

        val member = resolved.single().members.single()
        member.kind shouldBe MEMBER_KIND_DESCRIPTOR
        member.pluginId shouldBe "vendor"
        member.path.readText() shouldBe "plugin {\n}\n"
    }

    test("derived members whose safe filenames collide but differ in content are written separately") {
        val buildDir = tempdir()
        val resolved = MultiverseAssembler(buildDir).assemble(listOf(
            schemaSources(":", ":lib", "/x", listOf(source("/x/lib")), members = listOf(
                MemberData("vendor.jar!a/b.xdls", ROLE_LIBRARY, true, "vendor:1.0", null, "CONTENT-ONE", null, null),
                MemberData("vendor.jar_a_b.xdls", ROLE_LIBRARY, true, "other:1.0", null, "CONTENT-TWO", null, null),
            )),
        ))

        val members = resolved.single().members
        val paths = members.map { it.path }
        paths.distinct().size shouldBe 2
        paths.map { it.readText() }.toSet() shouldBe setOf("CONTENT-ONE", "CONTENT-TWO")
        paths.all { it.parentFile == File(buildDir, ".gradle/xdl/derived") } shouldBe true
    }
})
