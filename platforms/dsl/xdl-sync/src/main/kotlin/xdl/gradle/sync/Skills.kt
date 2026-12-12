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

import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * The failure of a `skills` run that makes no change to the project: an absent or empty source, or a source that
 * overlaps the destination. [runSkillsCommand] prints the message and exits with 1.
 */
internal class SkillsError(message: String) : RuntimeException(message)

/**
 * What a `skills` run did, which [runSkillsCommand] turns into the one-line summary and the exit code.
 *
 * @property installed the skill names copied into `.agents/skills`
 * @property linkedCount the number of `.claude/skills` links created (0 when [linksSkipped] is set)
 * @property removedCount the managed skill names that already existed and were deleted before reinstalling
 * @property linksSkipped the reason the links were not created (an unsupported filesystem), or null when they were
 * @property failures the per-skill failures; a non-empty list makes the command exit 1 after attempting them all
 */
internal data class SkillsResult(
    val installed: List<String>,
    val linkedCount: Int,
    val removedCount: Int,
    val linksSkipped: String?,
    val failures: List<String>,
)

/** Creates a relative symbolic link. A seam so a test drives the unsupported-filesystem fallback. */
internal fun interface Linker {
    /** Creates a symbolic link at [link] whose target is [target], relative to the link's own directory. */
    fun createLink(link: Path, target: Path)
}

private val DEFAULT_LINKER = Linker { link, target -> Files.createSymbolicLink(link, target) }

/**
 * Installs the raw skills of [gradleInstallation]'s `tools/skills` into [projectDir]: copies each skill directory
 * into `<projectDir>/.agents/skills/`, and links each from `<projectDir>/.claude/skills/` with a relative symbolic
 * link. The run is a deterministic rewrite — it removes the skills it manages (the names the source ships) and
 * reinstalls them — so it is safe to repeat and self-heals a partial install. It never touches a directory or link
 * the user keeps under a name the source does not ship.
 *
 * It fails ([SkillsError], no change made) when the source ships no skills, or when the source overlaps the
 * destination (a delete-then-copy from the same tree would destroy the source). On a filesystem without symbolic
 * links it installs the skills, skips the links, and records the reason in [SkillsResult.linksSkipped].
 *
 * [linker] is the seam a test uses to drive the unsupported-filesystem path; production passes [DEFAULT_LINKER].
 */
@Suppress("ThrowsCount") // Two validation failures (no skills, overlap) plus the rethrow of an unexpected link error.
internal fun performSkills(
    projectDir: File,
    gradleInstallation: File,
    stderr: Appendable,
    linker: Linker = DEFAULT_LINKER,
): SkillsResult {
    val source = File(gradleInstallation, "tools/skills")
    val skillDirs = (source.listFiles()?.filter { it.isDirectory } ?: emptyList()).sortedBy { it.name }
    if (skillDirs.isEmpty()) {
        throw SkillsError("this Gradle installation ships no XDL skills (${source.path})")
    }

    val agentsSkills = File(projectDir, ".agents/skills").toPath().toAbsolutePath().normalize()
    val claudeSkills = File(projectDir, ".claude/skills").toPath().toAbsolutePath().normalize()
    val sourcePath = source.toPath().toAbsolutePath().normalize()
    if (sourcePath == agentsSkills || sourcePath.startsWith(agentsSkills) || agentsSkills.startsWith(sourcePath)) {
        throw SkillsError("the source ($source) overlaps the destination ($agentsSkills); refusing to install")
    }

    val names = skillDirs.map { it.name }

    // Remove the managed skills (the names the source ships) from both trees, leaving any other entry untouched.
    var removed = 0
    for (name in names) {
        val installed = agentsSkills.resolve(name)
        if (deleteIfPresent(installed)) removed++
        deleteIfPresent(claudeSkills.resolve(name))
    }

    // Copy each source skill into .agents/skills.
    Files.createDirectories(agentsSkills)
    val failures = mutableListOf<String>()
    val installed = mutableListOf<String>()
    for (dir in skillDirs) {
        try {
            dir.copyRecursively(agentsSkills.resolve(dir.name).toFile(), overwrite = true)
            installed += dir.name
        } catch (e: IOException) {
            failures += "could not install ${dir.name}: ${e.message}"
        }
    }

    // Link each installed skill from .claude/skills with a relative symlink. On the first unsupported-filesystem
    // failure, warn and skip the rest: the links are all-or-nothing, and the user completes them by hand.
    Files.createDirectories(claudeSkills)
    var linked = 0
    var linksSkipped: String? = null
    for (name in installed) {
        val link = claudeSkills.resolve(name)
        val target = claudeSkills.relativize(agentsSkills.resolve(name))
        try {
            linker.createLink(link, target)
            linked++
        } catch (e: Exception) {
            if (e is UnsupportedOperationException || e is FileSystemException || e is IOException) {
                linksSkipped = e.message ?: e.javaClass.simpleName
                stderr.appendMessageLine(
                    "this filesystem does not support symbolic links ($linksSkipped); skipped the .claude/skills " +
                        "links — copy or move the skill directories from .agents/skills into .claude/skills to use " +
                        "them with a Claude-based harness",
                )
                break
            }
            throw e
        }
    }

    return SkillsResult(installed, linked, removed, linksSkipped, failures)
}

/**
 * Deletes whatever is at [path] — a symbolic link (the link, not its target), a regular file, or a directory and its
 * contents — and returns whether anything was there. A broken symbolic link counts as present. A link inside the
 * directory is deleted, not followed.
 */
private fun deleteIfPresent(path: Path): Boolean {
    if (Files.isSymbolicLink(path)) {
        Files.delete(path)
        return true
    }
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return false
    if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
        // Unlike File.deleteRecursively, which descends into a linked directory, the walk visits a link as a file.
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    } else {
        Files.delete(path)
    }
    return true
}
