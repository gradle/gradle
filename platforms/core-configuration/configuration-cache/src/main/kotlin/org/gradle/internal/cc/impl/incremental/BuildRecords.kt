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

import org.gradle.api.flow.FlowScope
import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.artifacts.configurations.TasksFromDependentProjects
import org.gradle.api.internal.artifacts.configurations.TasksFromProjectDependencies
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.ProjectPublicationRegistry
import org.gradle.api.internal.project.ProjectState
import org.gradle.api.internal.tasks.DefaultTaskDependency
import org.gradle.api.services.internal.RegisteredBuildServiceProvider
import org.gradle.execution.plan.LocalTaskNode
import org.gradle.internal.build.BuildState
import org.gradle.internal.build.event.BuildEventListenerRegistryInternal
import org.gradle.internal.classloader.ClasspathHasher
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.internal.flow.services.BuildFlowScope
import org.gradle.util.Path


/**
 * What a partial update records about the projects and the build, and checks against the stored entry, besides the work graph and the facts.
 */
internal
class BuildRecords(private val rootBuild: BuildState) {

    private
    val rootGradle: GradleInternal
        get() = rootBuild.mutableModel

    fun classLoaderExportsOf(project: ProjectState): String =
        project.fromMutableState { ClassLoaderExports.fingerprintOf(it, rootGradle.serviceOf<ClasspathHasher>()) }

    fun publicationsOf(project: ProjectState): String =
        project.fromMutableState { ProjectPublications.fingerprintOf(it, rootGradle.serviceOf<ProjectPublicationRegistry>()) }

    /**
     * Finds the names of tasks that scheduled tasks look up by name in other projects.
     * Adding a task with such a name to a project can add an edge to the graph from another project.
     */
    @Suppress("DEPRECATION")
    fun lookedUpTaskNames(): List<String> {
        val nodes = rootGradle.taskGraph.executionPlan?.contents?.scheduledNodes?.scheduledNodes.orEmpty()
        val names = sortedSetOf<String>()
        fun visit(value: Any?) {
            when (value) {
                is TasksFromProjectDependencies -> names.add(value.taskName)
                is TasksFromDependentProjects -> names.add(value.taskName)
                is DefaultTaskDependency -> value.mutableValues.forEach(::visit)
                is Iterable<*> -> value.forEach(::visit)
                is Array<*> -> value.forEach(::visit)
            }
        }
        nodes.filterIsInstance<LocalTaskNode>().forEach { visit(it.task.lifecycleDependencies) }
        return names.toList()
    }

    fun tasksImplyingSubprojects(): List<String> =
        rootGradle.taskGraph.executionPlan?.contents?.scheduledNodes?.scheduledNodes.orEmpty()
            .filterIsInstance<LocalTaskNode>()
            .filter { it.task.impliesSubProjects }
            .map { it.task.identityPath.asString() }
            .sorted()

    fun taskNamesOf(project: ProjectState): List<String> =
        project.fromMutableState { it.tasks.names.sorted() }

    /**
     * Checks what other projects can see of the project without an observation event or an edge in the graph.
     */
    @Suppress("ReturnCount")
    fun checkProjectRecords(project: ProjectState, storedEntry: IncrementalEntry): String? {
        val projectPath = project.identityPath.asString()
        if (project.childProjects.isNotEmpty() && classLoaderExportsOf(project) != storedEntry.classLoaderExports[projectPath]) {
            return "the classes project '$projectPath' exports to its child projects have changed"
        }
        if (publicationsOf(project) != storedEntry.publications[projectPath]) {
            return "the publications of project '$projectPath' have changed"
        }
        val storedTaskNames = storedEntry.taskNames[projectPath]
            ?: return "the task names of project '$projectPath' are not known"
        val addedTaskNames = taskNamesOf(project) - storedTaskNames.toSet()
        addedTaskNames.firstOrNull { it in storedEntry.lookedUpTaskNames }?.let {
            return "task '$it' was added to project '$projectPath', and tasks of other projects look up tasks with this name"
        }
        return null
    }

    /**
     * A partial update keeps the system property changes of this build and copies the changes of the projects it does not configure.
     * That only gives the changes of a full run when the configured projects make the same changes as before.
     */
    fun checkSystemPropertyChanges(storedEntry: IncrementalEntry): String? {
        storedEntry.systemPropertyChanges.entries.firstOrNull { SystemPropertyChanges.CLEARED in it.value }?.let {
            return "project '${it.key}' clears the system properties"
        }
        val current = systemPropertyChanges.all()
        return configuredProjects()
            .map { it.asString() }
            .firstOrNull { current[it].orEmpty() != storedEntry.systemPropertyChanges[it].orEmpty() }
            ?.let { "the system properties that project '$it' changes have changed" }
    }

    fun configuredProjects(): Set<Path> =
        rootBuild.projects.allProjects.filter { !it.mutableModel.state.isUnconfigured }.mapTo(HashSet()) { it.identityPath }

    val systemPropertyChanges
        get() = rootGradle.serviceOf<SystemPropertyChanges>()

    fun checkBuildScopedRecord(stored: BuildScopedRecord): String? {
        val current = buildScopedRecord()
        // AGP and KGP (BuildFusService) name their listener services with an id per daemon, so the first edit after a daemon restart falls back here.
        // Matching names without the id would reuse a listener that the stored work does not know.
        (current.buildEventListeners - stored.buildEventListeners.toSet()).firstOrNull()?.let {
            return "a build event listener was registered: $it"
        }
        val storedFlowActions = stored.flowActions.groupingBy { it }.eachCount()
        val currentFlowActions = current.flowActions.groupingBy { it }.eachCount()
        currentFlowActions.entries.firstOrNull { (type, count) -> count > (storedFlowActions[type] ?: 0) }?.let { (type, count) ->
            return "a flow action was registered: $type ($count, stored ${storedFlowActions[type] ?: 0})"
        }
        return null
    }

    fun buildScopedRecord(): BuildScopedRecord {
        val listeners = rootGradle.serviceOf<BuildEventListenerRegistryInternal>().subscriptions.map { subscription ->
            when (val listener = subscription.listener) {
                is RegisteredBuildServiceProvider<*, *> -> "${listener.buildIdentity.buildPath}:${listener.name}"
                else -> listener.javaClass.name
            }
        }
        val flowActions = (rootGradle.serviceOf<FlowScope>() as BuildFlowScope).pendingActionTypes.map { it.name }
        return BuildScopedRecord(listeners.sorted(), flowActions.sorted())
    }

    /**
     * The project state the root state stream holds for a project with work, see `ProjectWithWork`.
     */
    fun recordOf(project: ProjectState): String =
        project.fromMutableState { model ->
            val normalization = model.normalization.computeCachedState()?.let { "custom $it" } ?: "default"
            "buildDir=${model.layout.buildDirectory.asFile.get().path} normalization=$normalization"
        }
}
