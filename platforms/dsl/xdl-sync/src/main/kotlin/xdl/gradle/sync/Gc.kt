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

import xdl.lsp.manifest.ManifestLayout
import xdl.lsp.manifest.MultiverseRead
import java.io.File

/**
 * The `gc` command, which deletes the files of older syncs under a build's `.gradle/xdl/`
 * (`docs/specs/multiverse-manifest.md` §1 and §2). A sync prunes none of them; see
 * `platforms/dsl/docs/xdl/xdl-gradle-sync.md` §4.
 */
internal object Gc {

    /** The manifests that [run] kept, and the files that it deleted, or would delete with [dryRun]. */
    data class Result(
        val keptManifests: List<File>,
        val deletedManifests: List<File>,
        val deletedUniverses: List<File>,
        val deletedMembers: List<File>,
        val dryRun: Boolean,
    ) {
        val deletedCount: Int get() = deletedManifests.size + deletedUniverses.size + deletedMembers.size
    }

    /**
     * The manifests under [buildDir]'s `.gradle/xdl/` that it keeps, and the files that it deletes there. Deletes
     * them, and then the empty directories of `derived/`, unless [dryRun].
     *
     * It keeps the [keep] manifests of the highest versions. It deletes the older manifests and the universe files that
     * no kept manifest lists. It also deletes the materialized members that no universe it decodes from a kept manifest
     * references.
     *
     * It passes to [warn] each universe of a kept manifest that it cannot decode. Such a universe references no
     * member, and the warning is the only trace of why its members are deleted. The warning does not stop the
     * deletion.
     *
     * @throws IllegalArgumentException when [keep] is less than 1.
     */
    fun run(buildDir: File, keep: Int, dryRun: Boolean, warn: (String) -> Unit): Result {
        require(keep >= 1) { "--keep must be at least 1 (keeping 0 would delete the live manifest)" }
        val xdlDir = ManifestLayout.xdlDir(buildDir)
        val lspDir = ManifestLayout.lspDir(buildDir)
        val universesDir = ManifestLayout.universesDir(buildDir)

        val manifests = ManifestLayout.all(lspDir)
        val kept = manifests.take(keep)
        val staleManifests = manifests.drop(keep)

        // TODO: Read the addresses of the kept manifests with `MultiverseRead`, the only reader of the format
        // (`docs/specs/multiverse-manifest.md` §0). Today this function reads their lines itself, since
        // `MultiverseRead` has no public function that returns the addresses of a manifest.
        val liveAddresses = kept.flatMap { it.readLines() }.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        // TODO: Take the name of a universe file from `ManifestLayout`. Today this function spells its extension,
        // since `ManifestLayout.universeFile` is internal to `:xdl-lsp-manifest`.
        val orphanUniverses = (universesDir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .filter { it.nameWithoutExtension !in liveAddresses }
            .sortedBy { it.name }

        val liveMemberPaths = MultiverseRead.entriesFrom(universesDir, buildDir, liveAddresses.toList(), warn)
            .flatMap { it.universe.members }
            .map { it.path.absoluteFile.normalize() }
            .toSet()
        val orphanMembers = ManifestLayout.materializedDirs(xdlDir)
            .filter { it.isDirectory }
            .flatMap { it.walkTopDown().filter(File::isFile).toList() }
            .filter { it.absoluteFile.normalize() !in liveMemberPaths }
            .sortedBy { it.path }

        if (!dryRun) {
            (staleManifests + orphanUniverses + orphanMembers).forEach { it.delete() }
            pruneEmptyDirs(ManifestLayout.derivedDir(xdlDir))
        }
        return Result(kept, staleManifests, orphanUniverses, orphanMembers, dryRun)
    }

    private fun pruneEmptyDirs(dir: File) {
        if (!dir.isDirectory) return
        dir.walkBottomUp().filter { it.isDirectory && it != dir }.forEach { if (it.listFiles()?.isEmpty() == true) it.delete() }
        if (dir.listFiles()?.isEmpty() == true) dir.delete()
    }
}
