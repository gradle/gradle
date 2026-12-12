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

package xdl.gradle.sync

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import xdl.lsp.manifest.FORMAT_VERSION
import xdl.lsp.manifest.KIND_BUILD_SCRIPTS
import xdl.lsp.manifest.KIND_PLUGIN_SOURCES
import xdl.lsp.manifest.ManifestLayout
import xdl.lsp.manifest.ROLE_LIBRARY
import java.io.File

/** The deletions of the `gc` command (see [Gc.run]) over hand-written `.gradle/xdl/` trees ([MultiverseFixture]). */
class GcSpec : FunSpec({

    fun fixture(): File {
        val dir = createTempBuildDir()
        MultiverseFixture.member(dir, MultiverseFixture.BOOTSTRAP_MEMBER)
        val staleMember = MultiverseFixture.member(dir, "derived/stale.xdls")
        val boot = MultiverseFixture.bootstrapMemberJson(dir)

        MultiverseFixture.universe(dir, "a1", liveUniverse(dir, KIND_BUILD_SCRIPTS, ":", null, boot))
        MultiverseFixture.universe(dir, "b2", liveUniverse(dir, KIND_PLUGIN_SOURCES, ":build-logic", ":", boot))
        MultiverseFixture.universe(dir, "old1", staleUniverse(dir, staleMember))
        MultiverseFixture.universe(dir, "orphan", liveUniverse(dir, KIND_BUILD_SCRIPTS, ":gone", null, boot))

        MultiverseFixture.manifest(dir, 1, listOf("old1"))
        MultiverseFixture.manifest(dir, 2, listOf("a1", "b2"))
        return dir
    }

    fun u(dir: File, addr: String) = File(ManifestLayout.universesDir(dir), "${MultiverseFixture.address(addr)}.json")
    fun m(dir: File, v: Int) = File(ManifestLayout.lspDir(dir), ManifestLayout.fileNameFor(v))
    fun f(dir: File, rel: String) = File(ManifestLayout.xdlDir(dir), rel)

    test("gc keeps the latest generation and prunes stale manifests, orphan universes, orphan members") {
        val dir = fixture()
        val out = StringBuilder()

        val code = runSync(arrayOf("gc", dir.absolutePath), out, StringBuilder())

        code shouldBe 0
        m(dir, 2).exists() shouldBe true
        u(dir, "a1").exists() shouldBe true
        u(dir, "b2").exists() shouldBe true
        f(dir, MultiverseFixture.BOOTSTRAP_MEMBER).exists() shouldBe true
        m(dir, 1).exists() shouldBe false
        u(dir, "old1").exists() shouldBe false
        u(dir, "orphan").exists() shouldBe false
        f(dir, "derived/stale.xdls").exists() shouldBe false
        out.toString() shouldContain "gc: removed"
        out.toString() shouldContain "1 manifest"
        out.toString() shouldContain "2 universes"
        out.toString() shouldContain "1 member"
    }

    test("gc --dry-run deletes nothing") {
        val dir = fixture()
        val out = StringBuilder()

        val code = runSync(arrayOf("gc", dir.absolutePath, "--dry-run"), out, StringBuilder())

        code shouldBe 0
        m(dir, 1).exists() shouldBe true
        u(dir, "old1").exists() shouldBe true
        u(dir, "orphan").exists() shouldBe true
        f(dir, "derived/stale.xdls").exists() shouldBe true
        out.toString() shouldContain "would remove"
    }

    test("gc --keep 2 retains both generations but still prunes the manifest-less orphan") {
        val dir = fixture()
        val out = StringBuilder()

        val code = runSync(arrayOf("gc", dir.absolutePath, "--keep", "2"), out, StringBuilder())

        code shouldBe 0
        m(dir, 1).exists() shouldBe true
        m(dir, 2).exists() shouldBe true
        u(dir, "old1").exists() shouldBe true            // listed by the kept version 1
        f(dir, "derived/stale.xdls").exists() shouldBe true   // a member of `old1`
        u(dir, "orphan").exists() shouldBe false          // listed by no manifest
    }

    test("a live universe gc cannot decode is surfaced, not silently treated as member-less") {
        // See `Gc.run`.
        val dir = createTempBuildDir()
        MultiverseFixture.member(dir, "derived/only-referenced-by-the-broken-one.xdls")
        MultiverseFixture.universe(dir, "broken", "{ this is not json")
        MultiverseFixture.manifest(dir, 1, listOf("broken"))
        val out = StringBuilder()
        val err = StringBuilder()

        val code = runSync(arrayOf("gc", dir.absolutePath), out, err)

        code shouldBe 0
        err.toString() shouldContain "xdl-gradle-sync: "
        err.toString() shouldContain MultiverseFixture.address("broken")
        f(dir, "derived/only-referenced-by-the-broken-one.xdls").exists() shouldBe false
    }

    test("gc on a build with no manifest reports nothing to prune") {
        val dir = createTempBuildDir()
        val out = StringBuilder()

        val code = runSync(arrayOf("gc", dir.absolutePath), out, StringBuilder())

        code shouldBe 0
        out.toString() shouldContain "nothing to prune"
    }
})

private fun liveUniverse(dir: File, kind: String, buildPath: String, project: String?, memberJson: String): String {
    val projectField = project?.let { "\"$it\"" } ?: "null"
    return """
        {
          "formatVersion": $FORMAT_VERSION,
          "kind": "$kind",
          "build": { "path": "$buildPath", "rootDir": "${MultiverseFixture.jsonPath(dir)}" },
          "project": $projectField,
          "selectors": [],
          "members": [ $memberJson ]
        }
    """.trimIndent()
}

private fun staleUniverse(dir: File, member: File): String = """
    {
      "formatVersion": $FORMAT_VERSION,
      "kind": "$KIND_PLUGIN_SOURCES",
      "build": { "path": ":old", "rootDir": "${MultiverseFixture.jsonPath(dir)}/old" },
      "project": ":",
      "selectors": [],
      "members": [ { "documentName": "vendor.jar!x.xdls", "path": "${MultiverseFixture.jsonPath(member)}", "role": "$ROLE_LIBRARY", "readOnly": true, "owner": "vendor:1.0" } ]
    }
""".trimIndent()
