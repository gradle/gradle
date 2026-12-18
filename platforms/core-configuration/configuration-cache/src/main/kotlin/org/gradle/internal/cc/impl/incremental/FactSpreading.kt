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

import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.BuildTreeLocalComponentProvider
import org.gradle.internal.build.BuildState
import org.gradle.internal.buildtree.BuildModelParameters
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.internal.operations.BuildOperationContext
import org.gradle.internal.operations.BuildOperationDescriptor
import org.gradle.internal.operations.BuildOperationExecutor
import org.gradle.internal.operations.MultipleBuildOperationFailures
import org.gradle.internal.operations.RunnableBuildOperation
import org.gradle.util.Path


/**
 * Configures the invalid projects, and adds the stored observers of each invalid project whose facts changed, until no project is added.
 */
internal
class FactSpreading(private val rootBuild: BuildState) {

    sealed class Outcome {
        class NotPossible(val reason: String) : Outcome()
        class Done(val changedProjects: Set<Path>, val factsByProject: Map<String, String>, val rounds: Int, val addedProjects: Int) : Outcome()
    }

    private
    val rootGradle: GradleInternal
        get() = rootBuild.mutableModel

    private
    val componentProvider by lazy { rootGradle.serviceOf<BuildTreeLocalComponentProvider>() }

    private
    val changed = sortedSetOf(compareBy<Path> { it.asString() })

    private
    val facts = sortedMapOf<String, String>()

    var factsNanos = 0L
        private set

    fun spread(unconfigured: UnconfiguredProjects, storedEntry: IncrementalEntry, limit: (Collection<Path>) -> String?): Outcome {
        val invalid = unconfigured.invalidProjects
        val compared = HashSet<Path>()
        val initial = invalid.size
        var rounds = 0
        while (true) {
            // Configuring a project in this round may already have added projects whose metadata cannot be restored
            limit(invalid)?.let {
                return Outcome.NotPossible(it)
            }
            val toConfigure = invalid.filter { rootBuild.projects.getProject(it).mutableModel.state.isUnconfigured }
            if (toConfigure.isEmpty() && compared.containsAll(invalid)) {
                break
            }
            rounds++
            configureInParallel(toConfigure)
            // A resolution may configure a project that is not invalid yet
            invalid.addAll(unconfigured.unexpectedlyConfiguredProjects())
            for (project in invalid.sortedBy { it.asString() }.filter { compared.add(it) }) {
                compare(project, unconfigured, storedEntry)?.let {
                    return Outcome.NotPossible(it)
                }
            }
        }
        unconfigured.isSpreading = false
        limit(invalid)?.let {
            return Outcome.NotPossible(it)
        }
        return Outcome.Done(changed, facts, rounds, invalid.size - initial)
    }

    /**
     * Compares the facts of [project] with the stored ones, and adds its stored observers to the invalid projects when they differ.
     * A project that no project observed has no stored facts, so no project depends on them.
     */
    private
    fun compare(project: Path, unconfigured: UnconfiguredProjects, storedEntry: IncrementalEntry): String? {
        val path = project.asString()
        val stored = storedEntry.facts[path]
        val start = System.nanoTime()
        val current = stored?.let { ProjectFacts.fingerprintOf(rootBuild.projects.getProject(project), componentProvider) }
        factsNanos += System.nanoTime() - start
        if (current != null) {
            facts[path] = current
        }
        if (current == stored) {
            unconfigured.settledProjects.add(project)
            return null
        }
        changed.add(project)
        if (path in storedEntry.buildObservedProjects) {
            return "what project '$path' publishes has changed, and the build observes it"
        }
        unconfigured.invalidProjects.addAll(unconfigured.storedObserversOf(project))
        return null
    }

    private
    fun configureInParallel(projectPaths: List<Path>) {
        val projects = projectPaths.map { rootBuild.projects.getProject(it) }
        if (projects.size < 2 || !rootGradle.serviceOf<BuildModelParameters>().isParallelProjectConfiguration) {
            projects.forEach { it.ensureConfigured() }
            return
        }
        try {
            rootGradle.serviceOf<BuildOperationExecutor>().runAllWithAccessToProjectState<RunnableBuildOperation> {
                projects.forEach { project ->
                    add(object : RunnableBuildOperation {
                        override fun run(context: BuildOperationContext) = project.ensureConfigured()
                        override fun description(): BuildOperationDescriptor.Builder =
                            BuildOperationDescriptor.displayName("Configure project ${project.identityPath}")
                    })
                }
            }
        } catch (e: MultipleBuildOperationFailures) {
            throw e.causes.singleOrNull() ?: e
        }
    }
}
