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
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * The `skills` command: it installs the raw skills of a Gradle installation's `tools/skills` into a project's
 * `.agents/skills`, and links each from `.claude/skills` with a relative symbolic link. These tests run the program
 * in-process ([runSync]) against a fake installation, and drive the unsupported-filesystem fallback through the
 * [Linker] seam of [performSkills].
 */
class SkillsSpec : FunSpec({

    fun installWith(vararg skills: String): File {
        val home = tempdir()
        skills.forEach { skill ->
            File(home, "tools/skills/$skill").mkdirs()
            File(home, "tools/skills/$skill/SKILL.md").writeText("# $skill\n")
        }
        return home
    }

    fun runSkills(project: File, install: File, out: Appendable = StringBuilder(), err: Appendable = StringBuilder()) =
        runSync(arrayOf("skills", project.path, "--gradle-installation", install.path), out, err)

    test("copies every skill and links it with a relative symlink into .claude/skills") {
        val install = installWith("xdl-authoring", "xdl-gradle-authoring")
        val project = tempdir()
        val out = StringBuilder()

        runSkills(project, install, out) shouldBe 0

        File(project, ".agents/skills/xdl-authoring/SKILL.md").isFile shouldBe true
        File(project, ".agents/skills/xdl-gradle-authoring/SKILL.md").isFile shouldBe true
        val link = File(project, ".claude/skills/xdl-authoring").toPath()
        Files.isSymbolicLink(link) shouldBe true
        // The link is relative; on Windows the stored target uses `\` separators, so normalize before comparing.
        Files.readSymbolicLink(link).toString().replace('\\', '/') shouldBe "../../.agents/skills/xdl-authoring"
        link.toRealPath() shouldBe File(project, ".agents/skills/xdl-authoring").toPath().toRealPath()
        out.toString() shouldContain "installed 2 skills into .agents/skills (2 linked in .claude/skills, 0 removed)"
    }

    test("removal is scoped to the names the source ships; a user's own skill is untouched") {
        val install = installWith("xdl-authoring")
        val project = tempdir()
        File(project, ".agents/skills/my-own/SKILL.md").apply { parentFile.mkdirs(); writeText("mine") }
        File(project, ".claude/skills/my-own").apply { parentFile.mkdirs(); mkdir() }

        runSkills(project, install) shouldBe 0

        File(project, ".agents/skills/my-own/SKILL.md").readText() shouldBe "mine"
        File(project, ".claude/skills/my-own").isDirectory shouldBe true
        File(project, ".agents/skills/xdl-authoring/SKILL.md").isFile shouldBe true
    }

    test("replaces a real directory at a managed .claude/skills name, and rewrites the install") {
        val install = installWith("xdl-authoring")
        val project = tempdir()
        File(project, ".claude/skills/xdl-authoring/old.txt").apply { parentFile.mkdirs(); writeText("old") }
        File(project, ".agents/skills/xdl-authoring/STALE.md").apply { parentFile.mkdirs(); writeText("stale") }
        val out = StringBuilder()

        runSkills(project, install, out) shouldBe 0

        Files.isSymbolicLink(File(project, ".claude/skills/xdl-authoring").toPath()) shouldBe true
        File(project, ".agents/skills/xdl-authoring/STALE.md").exists() shouldBe false
        File(project, ".agents/skills/xdl-authoring/SKILL.md").isFile shouldBe true
        out.toString() shouldContain "1 removed"
    }

    test("removing a managed skill deletes a link inside it, and not the link's target") {
        val install = installWith("xdl-authoring")
        val project = tempdir()
        val outside = File(tempdir(), "shared").apply { mkdirs() }
        File(outside, "keep.txt").writeText("keep")
        val managed = File(project, ".agents/skills/xdl-authoring").apply { mkdirs() }
        Files.createSymbolicLink(File(managed, "shared").toPath(), outside.toPath())

        runSkills(project, install) shouldBe 0

        File(outside, "keep.txt").readText() shouldBe "keep"
        Files.exists(File(managed, "shared").toPath(), LinkOption.NOFOLLOW_LINKS) shouldBe false
    }

    test("a steady-state reinstall removes each managed name before copying it back") {
        val install = installWith("xdl-authoring", "xdl-gradle-authoring")
        val project = tempdir()
        runSkills(project, install) shouldBe 0
        val out = StringBuilder()

        runSkills(project, install, out) shouldBe 0

        out.toString() shouldContain "installed 2 skills into .agents/skills (2 linked in .claude/skills, 2 removed)"
    }

    test("fails with exit 1 and makes no change when the installation ships no skills") {
        val install = tempdir().apply { File(this, "tools/skills").mkdirs() }
        val project = tempdir()
        val err = StringBuilder()

        runSkills(project, install, err = err) shouldBe 1

        err.toString() shouldContain "ships no XDL skills"
        File(project, ".agents/skills").exists() shouldBe false
    }

    test("fails with exit 1 when the installation has no tools/skills at all") {
        val install = tempdir()
        val project = tempdir()
        val err = StringBuilder()

        runSkills(project, install, err = err) shouldBe 1

        err.toString() shouldContain "ships no XDL skills"
    }

    test("fails with exit 1 when the source overlaps the destination") {
        val install = installWith("xdl-authoring")
        val project = File(install, "tools/skills/inside") // its .agents/skills would sit under the source
        val err = StringBuilder()

        runSkills(project, install, err = err) shouldBe 1

        err.toString() shouldContain "overlaps the destination"
    }

    test("skills without --gradle-installation outside an installation is a usage error") {
        val project = tempdir()
        val err = StringBuilder()

        val code = runSync(arrayOf("skills", project.path), StringBuilder(), err)

        code shouldBe 2
        err.toString() shouldContain "skills requires --gradle-installation"
    }

    test("installs the skills and skips the links on a filesystem without symbolic links") {
        val install = installWith("xdl-authoring", "xdl-gradle-authoring")
        val project = tempdir()
        val err = StringBuilder()
        val unsupported = Linker { _, _ -> throw FileSystemException("symbolic links are not supported") }

        val result = performSkills(project, install, err, unsupported)

        result.installed.size shouldBe 2
        result.linkedCount shouldBe 0
        result.linksSkipped.shouldNotBeNull()
        result.failures.shouldBeEmpty()
        File(project, ".agents/skills/xdl-authoring/SKILL.md").isFile shouldBe true
        File(project, ".claude/skills/xdl-authoring").exists() shouldBe false
        err.toString() shouldContain "does not support symbolic links"
    }
})
