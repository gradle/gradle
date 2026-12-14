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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * The `skills` command, run end-to-end as the start script of the distribution under test (`tools/bin/xdl-gradle-sync`),
 * against the distribution's own flat `tools/skills`. It installs the three shipped skills into a project and links
 * them from `.claude/skills`. Omitting `--gradle-installation` also exercises the program's detection of the
 * installation it ships in ([shippingInstallation]).
 *
 * It runs the Unix start script and skips on Windows.
 */
class SkillsEndToEndSpec : FunSpec({

    val distro = DistributionUnderTest.installation
    val skillsBin = distro.resolve("tools/bin/xdl-gradle-sync")
    val enabled = !System.getProperty("os.name").startsWith("Windows")
    val expectedSkills = listOf("xdl-authoring", "xdl-gradle-authoring", "xdl-gradle-plugin-authoring")

    test("installs the distribution's skills into a project and links them").config(enabled = enabled) {
        val project = Files.createTempDirectory("xdl-skills-e2e").toFile()
        try {
            val result = run(listOf(skillsBin.absolutePath, "skills", project.absolutePath))
            withClue(result.output) { result.exitCode shouldBe 0 }
            result.output shouldContain "installed 3 skills"

            expectedSkills.forEach { skill ->
                File(project, ".agents/skills/$skill/SKILL.md").isFile shouldBe true
                val link = File(project, ".claude/skills/$skill").toPath()
                Files.isSymbolicLink(link) shouldBe true
                link.toRealPath() shouldBe File(project, ".agents/skills/$skill").toPath().toRealPath()
            }
        } finally {
            project.deleteRecursively()
        }
    }
})

private class ProcResult(val exitCode: Int, val output: String)

private fun run(cmd: List<String>): ProcResult {
    val pb = ProcessBuilder(cmd).redirectErrorStream(true)
    // The test task passes no JAVA_HOME to this JVM, and a `java` on its PATH can be older than the Java 17 the
    // program needs.
    pb.environment()["JAVA_HOME"] = System.getProperty("java.home")
    val proc = pb.start()
    val captured = StringBuffer()
    val pump = Thread({
        runCatching { proc.inputStream.bufferedReader().forEachLine { captured.append(it).append('\n') } }
    }, "skills-e2e-output-pump").apply { isDaemon = true; start() }
    val finished = proc.waitFor(2, TimeUnit.MINUTES)
    if (!finished) {
        proc.destroyForcibly()
        proc.waitFor(30, TimeUnit.SECONDS)
    }
    pump.join(30_000)
    check(finished) { "command timed out: ${cmd.joinToString(" ")}\n--- output so far ---\n$captured" }
    return ProcResult(proc.exitValue(), captured.toString())
}
