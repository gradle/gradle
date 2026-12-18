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

package org.gradle.internal.cc.impl.incremental

import org.gradle.api.internal.project.ProjectState
import org.gradle.api.logging.Logging
import org.gradle.internal.build.BuildState
import org.gradle.internal.component.local.model.LocalComponentGraphResolveState
import org.gradle.util.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong


/**
 * What a partial update knows about the projects whose stored state it reuses, and which projects it configures.
 */
internal
class UnconfiguredProjects(
    private val rootBuild: BuildState,
    editedProjects: Set<Path>,
    private val storedEntry: IncrementalEntry,
    private val readMetadataFile: (String) -> LocalComponentGraphResolveState
) {
    /** The projects that the partial update configures and whose work it replaces: the edited projects and the projects that spreading adds. */
    val invalidProjects: MutableSet<Path> = ConcurrentHashMap.newKeySet<Path>().apply { addAll(editedProjects) }

    /** The invalid projects whose facts are compared and unchanged, or that no project observed. */
    val settledProjects: MutableSet<Path> = ConcurrentHashMap.newKeySet()

    /** While changed facts spread, a project configured instead of restored becomes invalid. */
    @Volatile
    var isSpreading = true

    private
    val placeholders = ConcurrentHashMap<String, TaskPlaceholder>()

    /** Why the metadata of a project could not be restored, by project path. */
    val unrestorable = ConcurrentHashMap<Path, String>()

    val restoredProjects: MutableSet<Path> = ConcurrentHashMap.newKeySet()

    /** Time spent reading stored metadata, summed over threads. */
    val restoreNanos = AtomicLong()

    private
    val restoredMetadata = ConcurrentHashMap<Path, LocalComponentGraphResolveState>()

    private
    val configuredBefore: Set<Path> =
        rootBuild.projects.allProjects.filter { !it.mutableModel.state.isUnconfigured }.mapTo(HashSet()) { it.identityPath }

    private
    val targetsByConsumer: Map<Path, List<Path>> =
        storedEntry.observations.entries.associate { (consumer, targets) -> Path.path(consumer) to targets.map(Path::path) }

    private
    val consumersByTarget: Map<Path, List<Path>> =
        targetsByConsumer.entries
            .flatMap { (consumer, targets) -> targets.map { it to consumer } }
            .groupBy({ it.first }, { it.second })

    /**
     * Whether the stored work and metadata of a project of the root build are reused, whether the project is configured or not.
     * A configured project that is not invalid, such as a parent of an invalid project, has an unchanged fingerprint,
     * so its stored metadata and nodes describe it as its live state does.
     */
    fun isReused(projectPath: Path): Boolean =
        projectPath !in invalidProjects && rootBuild.projects.findProject(projectPath) != null

    fun placeholderFor(taskPath: Path): Any? {
        val projectPath = taskPath.parent ?: return null
        if (!isReused(projectPath)) {
            return null
        }
        val path = taskPath.asString()
        return placeholders.computeIfAbsent(path, ::TaskPlaceholder)
    }

    fun restoreMetadata(projectPath: Path): LocalComponentGraphResolveState? = when {
        !isReused(projectPath) -> null
        else -> restoredMetadata[projectPath] ?: readStoredMetadata(projectPath)?.let { restoredMetadata.putIfAbsent(projectPath, it) ?: it }
    }

    private
    fun readStoredMetadata(projectPath: Path): LocalComponentGraphResolveState? {
        if (isSpreading) {
            observedUnsettledProjectOf(projectPath)?.let {
                // The stored metadata may come from a resolution that saw the old facts of that project
                logger.info("Incremental configuration: configures project '{}' instead of restoring it, as it observes project '{}'", projectPath, it)
                invalidProjects.add(projectPath)
                return null
            }
        }
        val path = projectPath.asString()
        val file = storedEntry.metadataFiles[path]
        if (file == null) {
            return cannotRestore(projectPath, storedEntry.unrestorableMetadata[path] ?: "it has no stored metadata")
        }
        val start = System.nanoTime()
        val metadata = try {
            readMetadataFile(file)
        } catch (e: Exception) {
            logger.info("Incremental configuration: cannot read the stored metadata of project '{}'", path, e)
            return cannotRestore(projectPath, "reading the stored metadata failed: $e")
        }
        restoreNanos.addAndGet(System.nanoTime() - start)
        restoredProjects.add(projectPath)
        return metadata
    }

    private
    fun cannotRestore(projectPath: Path, reason: String): LocalComponentGraphResolveState? {
        unrestorable[projectPath] = reason
        if (isSpreading) {
            invalidProjects.add(projectPath)
        }
        return null
    }

    /**
     * An invalid project that is not settled and that [projectPath] observes through the stored observations, directly or through other projects.
     */
    private
    fun observedUnsettledProjectOf(projectPath: Path): Path? {
        val seen = hashSetOf(projectPath)
        val queue = ArrayDeque(listOf(projectPath))
        while (queue.isNotEmpty()) {
            for (target in targetsByConsumer[queue.removeFirst()].orEmpty()) {
                if (target in invalidProjects && target !in settledProjects) {
                    return target
                }
                if (seen.add(target)) {
                    queue.add(target)
                }
            }
        }
        return null
    }

    /** The projects that observed [projectPath] when the entry was stored. */
    fun storedObserversOf(projectPath: Path): List<Path> =
        consumersByTarget[projectPath].orEmpty()

    private
    fun isExpectedConfigured(project: ProjectState): Boolean =
        project.identityPath in configuredBefore || invalidProjects.any { project.isParentOf(it) }

    private
    fun ProjectState.isParentOf(projectPath: Path): Boolean =
        generateSequence(projectPath.parent) { it.parent }.any { it == identityPath }

    /** The configured projects that are neither invalid, configured before the partial update, nor parents of invalid projects. */
    fun unexpectedlyConfiguredProjects(): List<Path> =
        rootBuild.projects.allProjects
            .filter { it.identityPath !in invalidProjects && !it.mutableModel.state.isUnconfigured && !isExpectedConfigured(it) }
            .map { it.identityPath }

    private
    companion object {
        val logger = Logging.getLogger(UnconfiguredProjects::class.java)
    }
}
