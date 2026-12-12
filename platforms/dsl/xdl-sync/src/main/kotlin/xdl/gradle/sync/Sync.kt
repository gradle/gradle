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

import org.gradle.tooling.GradleConnector
import xdl.gradle.model.CollectMultiverse
import xdl.gradle.model.SyncResult
import xdl.lsp.manifest.ManifestLayout
import xdl.lsp.manifest.ManifestWriter
import java.io.File
import java.io.OutputStream
import java.nio.file.Path

/**
 * The system property that a sync sets to `true` for the builds that it runs. `XdlApply` in `:xdl-provider` reads it,
 * and `XdlApply.LENIENT_SYNC_PROPERTY` states its meaning.
 *
 * Deliberate: this module spells the name again, and does not take it from `:xdl-provider`. It takes nothing else
 * from that module.
 */
internal const val LENIENT_SYNC_PROPERTY = "xdl.sync.lenient"

/** The outcome of [performSync]: the manifest it wrote, the number of universes, and the counts of [SyncResult]. */
internal data class SyncReport(val manifest: Path, val universes: Int, val builds: Int, val schemaProjects: Int, val skipped: Int)

/**
 * The report of a sync of the build in [buildDir]. Runs the build with the Tooling API, and writes the output of
 * Gradle to [log]. The build runs with the Gradle installation [gradleInstallation], whose distribution registers the
 * model builders that [CollectMultiverse] requests.
 *
 * The build action [CollectMultiverse] writes the universe files in the daemon, under the root build's directory.
 * This function then writes the manifest under [buildDir], at each sync; see [ManifestWriter].
 *
 * TODO: Keep the manifest and the universe files that it lists under one directory, also when [buildDir] is the
 * directory of a subproject. Today, given such a directory, this function writes the manifest under it, and looks
 * for the universe files there, where the action did not write them. Under isolated projects, the retry for the
 * missing files then fails the sync. Otherwise, the manifest lists files that a reader of [buildDir] does not find.
 *
 * @throws IllegalArgumentException when [buildDir] is not a directory.
 * @throws org.gradle.tooling.GradleConnectionException when the connection to Gradle or the build fails.
 * @throws java.io.IOException when it cannot write the manifest.
 */
internal fun performSync(buildDir: File, gradleInstallation: File, log: Appendable): SyncReport {
    require(buildDir.isDirectory) { "build directory does not exist: ${buildDir.path}" }
    val connection = GradleConnector.newConnector()
        .forProjectDirectory(buildDir)
        .useInstallation(gradleInstallation)
        .connect()
    try {
        fun run(vararg extraArgs: String): SyncResult =
            connection.action(CollectMultiverse())
                .withArguments("-D$LENIENT_SYNC_PROPERTY=true", *extraArgs)
                .setStandardOutput(appendableStream(log))
                .setStandardError(appendableStream(log))
                .run()

        var result = run()
        // A configuration cache hit does not run the action (see `ManifestWriter`), and a universe file can be
        // missing then, for example when it was deleted while the cache entry stayed.
        //
        // TODO: Make a sync write the universe files again when they are missing after a configuration cache hit
        // (`docs/specs/multiverse-manifest.md` §2). Today the retry passes `--no-configuration-cache`, which
        // Gradle refuses when isolated projects are on (gradle/gradle's `BuildModelParametersProvider`). Gradle
        // serves a model from the cache only in that mode. The sync then fails with exit 1, and writes no manifest.
        if (missingUniverseFiles(buildDir, result.universeAddresses)) result = run("--no-configuration-cache")

        val manifest = ManifestWriter(buildDir).write(result.universeAddresses)
        return SyncReport(manifest, result.universeAddresses.size, result.buildCount, result.schemaProjectCount, result.skippedBuildCount)
    } finally {
        connection.close()
    }
}

private fun missingUniverseFiles(buildDir: File, addresses: List<String>): Boolean {
    val universesDir = ManifestLayout.universesDir(buildDir)
    // TODO: Take the name of a universe file from `ManifestLayout`. Today this function spells it, since
    // `ManifestLayout.universeFile` is internal to `:xdl-lsp-manifest`.
    return addresses.any { !File(universesDir, "$it.json").isFile }
}

private fun appendableStream(target: Appendable): OutputStream = object : OutputStream() {
    override fun write(b: Int) {
        target.append(b.toChar())
    }

    override fun write(bytes: ByteArray, off: Int, len: Int) {
        target.append(String(bytes, off, len, Charsets.UTF_8))
    }
}
