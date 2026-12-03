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

package xdl.gradle.skills

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.gradle.test.preconditions.JdkVersionTestPreconditions
import org.gradle.test.preconditions.OsTestPreconditions
import xdl.lsp.manifest.ManifestLayout
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * The two Gradle galleries, run end to end in the Gradle distribution under test. Each test scaffolds a build from the
 * gallery files as they are, with the demo plugin in a `build-logic` included build. It runs `xdl-gradle-sync` and
 * `xdl-lsp-client` of the distribution's `tools/bin`, and its Gradle, on that build.
 *
 * The plugin gallery holds the plugin project in two reaction languages ([PluginVariant]), each with its own pair of
 * build scripts. Each language has a test.
 *
 * The tests run the Unix start scripts of the distribution, and skip on Windows. The test of the Kotlin variant skips
 * on a JDK that the Kotlin compiler does not support (`JdkVersionTestPreconditions.KotlinSupportedJdk`).
 */
class GalleryEndToEndSpec : FunSpec({

    val distro = DistributionUnderTest.installation
    val gradleLauncher = distro.resolve("bin/gradle")
    val syncBin = distro.resolve("tools/bin/xdl-gradle-sync")
    val lspClientBin = distro.resolve("tools/bin/xdl-lsp-client")
    val enabled = OsTestPreconditions.NotWindows().isSatisfied
    val kotlinSupportsJdk = JdkVersionTestPreconditions.KotlinSupportedJdk().isSatisfied

    afterSpec { DistributionUnderTest.stop() }

    fun sync(build: File) = run(
        listOf(syncBin.absolutePath, "sync", build.absolutePath, "--gradle-installation", distro.absolutePath),
    )

    test("both Gradle galleries validate end-to-end against the distro").config(enabled = enabled) {
        val tmp = Files.createTempDirectory("xdl-gallery-e2e").toFile()
        val socketDir = shortSocketDir()
        try {
            scaffold(tmp, PluginVariant.Java)

            // The client starts the `xdl-lsp` beside it in `tools/bin`.
            fun client(vararg args: String) =
                run(listOf(lspClientBin.absolutePath) + args, socketDir)

            // 1. Sync
            // The sync builds the plugin, whose `xdlCodegen` checks the descriptor, and writes the manifest.
            sync(tmp).expectExit(0, "sync (plugin build / codegen / discovery)")
            withClue("sync produced no .gradle/xdl manifest directory") {
                ManifestLayout.xdlDir(tmp).isDirectory shouldBe true
            }

            // 2. Validation
            // The scripts of the root build, among them `greeter`'s, which invokes a preset of the plugin.
            client("validate", "--root", tmp.absolutePath,
                File(tmp, "settings.gradle.xdl").absolutePath, File(tmp, "app/build.gradle.xdl").absolutePath,
                File(tmp, "greeter/build.gradle.xdl").absolutePath)
                .expectExit(0, "validate settings + app/build + greeter/build")

            // 3. Exports
            // An exit code of 0 shows that the installed client and server agree on the format version; see
            // `Validator.emitExport` in `Main.kt` of `:xdl-lsp-client`.
            client("effective", "--root", tmp.absolutePath, File(tmp, "app/build.gradle.xdl").absolutePath)
                .also { it.expectExit(0, "effective") }.output.also {
                    it shouldContain "\"format\": 3"
                    it shouldContain "\"blockName\""
                    // The value of the property `for`, and the property `letterCase`, whose type is the record
                    // `case`. The evaluated data keeps the schema names (`docs/specs/generated-java-names.md` §2.2).
                    it shouldContain "the 1.0 release"
                    it shouldContain "letterCase"
                    // `tags` holds the seed of the settings defaults and the append of the script.
                    it shouldContain "\"demo\""
                    it shouldContain "\"release\""
                }
            client("catalog", "--root", tmp.absolutePath, File(tmp, "app/build.gradle.xdl").absolutePath)
                .also { it.expectExit(0, "catalog") }.output shouldContain "\"roots\""
            client("list-scripts", "--root", tmp.absolutePath).also {
                it.expectExit(0, "list-scripts")
                it.output shouldContain "\"scripts\""          // the envelope, not a bare array
                it.output shouldContain "settings.gradle.xdl"
                it.output shouldContain "app/build.gradle.xdl"
                it.output shouldContain "greeter/build.gradle.xdl"
            }

            // 4. Preset
            // `greeter` invokes the plugin's preset `friendlyGreeting` at the project layer, above the settings
            // default of `greeting` (`docs/specs/presets-spec.md` §6.3).
            client("effective", "--root", tmp.absolutePath, File(tmp, "greeter/build.gradle.xdl").absolutePath).also {
                it.expectExit(0, "effective greeter (preset invocation)")
                it.output shouldContain "Hello there"
                it.output shouldContain "\"kind\": \"preset\""
                it.output shouldContain "friendlyGreeting"
            }

            // 5. Structured edit: `edit` sets a value that the script writes, the export reads it back, and `undo`
            // restores the script byte for byte.
            val app = File(tmp, "app/build.gradle.xdl")
            val before = app.readText()
            client("edit", "--root", tmp.absolutePath, app.absolutePath, """{"op": "set", "node": "greeting", "literal": "\"Howdy\""}""")
                .also { it.expectExit(0, "edit greeting") }.output.also {
                    it shouldContain "\"written\": true"
                    it shouldContain "\"resultSha\""
                }
            app.readText() shouldContain "greeting \"Howdy\""
            client("effective", "--root", tmp.absolutePath, app.absolutePath)
                .also { it.expectExit(0, "effective after edit") }.output shouldContain "Howdy"
            val resultSha = MessageDigest.getInstance("SHA-256").digest(app.readText().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            client("undo", "--root", tmp.absolutePath, app.absolutePath, resultSha).expectExit(0, "undo the edit")
            app.readText() shouldBe before

            // 6. Validation with no manifest, then after a new sync
            ManifestLayout.xdlDir(tmp).deleteRecursively()
            withClue("expected unresolved-schema diagnostics with no manifest, but validation was clean") {
                (client("validate", "--root", tmp.absolutePath,
                    File(tmp, "app/build.gradle.xdl").absolutePath).code != 0) shouldBe true
            }
            sync(tmp).expectExit(0, "re-sync")
            client("validate", "--root", tmp.absolutePath, File(tmp, "app/build.gradle.xdl").absolutePath)
                .expectExit(0, "validate after re-sync")
        } finally {
            killServersUnder(socketDir)
            socketDir.deleteRecursively()
            tmp.deleteRecursively()
        }
    }

    test("the Kotlin plugin variant compiles, ships its schema, and its reaction fires").config(enabled = enabled && kotlinSupportsJdk) {
        // The sync compiles the Kotlin plugin. The output of the two `greet` tasks, which the reaction registers,
        // shows that it ran.
        val tmp = Files.createTempDirectory("xdl-gallery-e2e").toFile()
        val socketDir = shortSocketDir()
        try {
            scaffold(tmp, PluginVariant.Kotlin)

            sync(tmp).expectExit(0, "sync (Kotlin plugin build / codegen / discovery)")

            run(listOf(lspClientBin.absolutePath, "validate", "--root", tmp.absolutePath,
                File(tmp, "settings.gradle.xdl").absolutePath, File(tmp, "app/build.gradle.xdl").absolutePath,
                File(tmp, "greeter/build.gradle.xdl").absolutePath), socketDir)
                .expectExit(0, "validate settings + app/build + greeter/build (Kotlin variant)")

            // Each expected line is what the gallery's reaction, `GreetingReaction.kt`, prints for one project.
            // `app` writes its values and appends to the seed of `tags`. `greeter` invokes the plugin's preset and
            // writes no `tags`, and its `for` is the schema default.
            //
            // The reaction reads the accessor `for_()`, and for `app` the facade `case_` through `letterCase()`,
            // whose `upper` gives `HEY`. The output then shows that the escaped names of
            // `docs/specs/generated-java-names.md` §2.1 reached the dispatch, through the Kotlin compiler and the
            // plugin jar.
            run(listOf(gradleLauncher.absolutePath, "--project-dir", tmp.absolutePath,
                "--console=plain", "-q", ":app:greet", ":greeter:greet")).also {
                it.expectExit(0, "gradle :app:greet :greeter:greet (Kotlin reaction dispatch)")
                it.output shouldContain "HEY, world! (for the 1.0 release) #demo #release"
                it.output shouldContain "Hello there, team! (for the build) #demo"
            }
        } finally {
            killServersUnder(socketDir)
            socketDir.deleteRecursively()
            tmp.deleteRecursively()
        }
    }
})

private const val COMMAND_TIMEOUT_MINUTES = 5L

/** The exit code and the merged output of one [run] of a command. */
private class ProcResult(val code: Int, val output: String) {
    fun expectExit(expected: Int, step: String) =
        withClue("$step: expected exit $expected but got $code\n--- output ---\n$output") { code shouldBe expected }
}

/**
 * The exit code and the merged standard output and error of [cmd], which runs on the Java of this JVM, in the Gradle
 * user home of [DistributionUnderTest]. It kills a child that runs past [COMMAND_TIMEOUT_MINUTES], and then throws
 * with the output captured until then.
 *
 * [socketDir] is the child's `XDG_RUNTIME_DIR`. A run of `xdl-lsp-client` passes it, so that a server that the client
 * starts binds its socket in a directory of the test ([killServersUnder]).
 *
 * Deliberate: a thread reads the output, not a read on this thread before `waitFor`. A child that hangs with its
 * output open would block that read, and the timeout would never fire.
 */
private fun run(cmd: List<String>, socketDir: File? = null): ProcResult {
    val pb = ProcessBuilder(cmd).redirectErrorStream(true)
    // The test task passes no `JAVA_HOME` to this JVM, and a `java` on its `PATH` can be older than the Java 17 that the
    // programs need.
    pb.environment()["JAVA_HOME"] = System.getProperty("java.home")
    pb.environment()["GRADLE_USER_HOME"] = DistributionUnderTest.userHome.absolutePath
    if (socketDir != null) pb.environment()["XDG_RUNTIME_DIR"] = socketDir.absolutePath
    val proc = pb.start()
    // Deliberate: a `StringBuffer`, not a `StringBuilder`. On a timeout, this function reads the buffer while the pump
    // may still append to it.
    val captured = StringBuffer()
    val pump = Thread({
        runCatching { proc.inputStream.bufferedReader().forEachLine { captured.append(it).append('\n') } }
    }, "e2e-output-pump").apply { isDaemon = true; start() }

    val finished = proc.waitFor(COMMAND_TIMEOUT_MINUTES, TimeUnit.MINUTES)
    if (!finished) {
        proc.destroyForcibly()
        proc.waitFor(30, TimeUnit.SECONDS) // so that the pump reaches the end of the output
    }
    pump.join(30_000)
    check(finished) {
        "command timed out after $COMMAND_TIMEOUT_MINUTES minutes: ${cmd.joinToString(" ")}\n" +
            "--- output so far ---\n$captured"
    }
    return ProcResult(proc.exitValue(), captured.toString())
}

/**
 * Destroys every `xdl-lsp` server that the client started with [socketDir] as its socket directory. A server in
 * socket mode runs until it is killed, so without this function each test would leave a JVM running.
 *
 * It finds a server by its process id (pid) file, and by [socketDir], which is unique to the test, in its command
 * line. The pid file can be missing, or name a child that lost the race for the socket (see `Validator.connectOrBoot`
 * in `Main.kt` of `:xdl-lsp-client`). Both searches are best effort.
 */
private fun killServersUnder(socketDir: File) {
    runCatching {
        socketDir.listFiles().orEmpty().filter { it.name.endsWith(".pid") }.forEach { pidFile ->
            pidFile.readText().trim().toLongOrNull()?.let { pid -> ProcessHandle.of(pid).ifPresent { it.destroy() } }
        }
    }
    runCatching {
        ProcessHandle.allProcesses()
            .filter { it.info().commandLine().orElse("").contains(socketDir.absolutePath) }
            .forEach { it.destroy() }
    }
}

/** The reaction language of the gallery's plugin project, with its reaction's file and the directory that holds it. */
private enum class PluginVariant(val reaction: String, val reactionDir: String) {
    Java("GreetingReaction.java", "src/main/java/com/example/greeting"),
    Kotlin("GreetingReaction.kt", "src/main/kotlin/com/example/greeting"),
}

private fun scaffold(tmp: File, variant: PluginVariant) {
    File(tmp, "app").mkdirs()
    File(tmp, "greeter").mkdirs()
    File(tmp, "build-logic/src/main/xdl").mkdirs()
    File(tmp, "build-logic/${variant.reactionDir}").mkdirs()

    // The root build, from the consumer gallery, with the two projects that its settings script includes.
    Galleries.gradleScripts.resolve("settings.gradle.xdl").copyTo(File(tmp, "settings.gradle.xdl"))
    Galleries.gradleScripts.resolve("build.gradle.xdl").copyTo(File(tmp, "app/build.gradle.xdl"))
    Galleries.gradleScripts.resolve("preset-build.gradle.xdl").copyTo(File(tmp, "greeter/build.gradle.xdl"))

    // The included build `build-logic`, from the plugin gallery, with the build scripts of [variant], the schema and
    // the descriptor.
    when (variant) {
        PluginVariant.Java -> {
            Galleries.pluginAuthoring.resolve("settings.gradle.xdl").copyTo(File(tmp, "build-logic/settings.gradle.xdl"))
            Galleries.pluginAuthoring.resolve("build.gradle.xdl").copyTo(File(tmp, "build-logic/build.gradle.xdl"))
        }
        PluginVariant.Kotlin -> {
            Galleries.pluginAuthoring.resolve("settings-kotlin.gradle.xdl").copyTo(File(tmp, "build-logic/settings.gradle.xdl"))
            Galleries.pluginAuthoring.resolve("build-kotlin.gradle.xdl").copyTo(File(tmp, "build-logic/build.gradle.xdl"))
        }
    }
    Galleries.pluginAuthoring.resolve("demo-plugin.xdls").copyTo(File(tmp, "build-logic/src/main/xdl/demo-plugin.xdls"))
    Galleries.pluginAuthoring.resolve("com.example.greeting.xdl").copyTo(File(tmp, "build-logic/src/main/xdl/com.example.greeting.xdl"))
    // The reaction that the descriptor binds. The gallery's `GreetingApp.java` is not copied, since `xdlCodegen`
    // generates it, and a copy would collide with that output.
    Galleries.pluginAuthoring.resolve(variant.reaction)
        .copyTo(File(tmp, "build-logic/${variant.reactionDir}/${variant.reaction}"))
}
