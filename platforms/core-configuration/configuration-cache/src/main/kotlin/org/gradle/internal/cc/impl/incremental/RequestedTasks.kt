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

import org.gradle.StartParameter
import org.gradle.api.Task
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.util.Path
import org.gradle.util.internal.NameMatcher


internal
sealed class RequestedTask {
    abstract fun matches(taskPath: Path): Boolean

    class ByName(val name: String) : RequestedTask() {
        override fun matches(taskPath: Path) = taskPath.name == name
    }

    class ByPath(val path: Path) : RequestedTask() {
        override fun matches(taskPath: Path) = taskPath == path
    }

    /** A shortened task name, which selected the tasks named [name] when the entry was stored, see [RequestedTasks.abbreviationsOf]. */
    class ByAbbreviation(val argument: String, val name: String) : RequestedTask() {
        override fun matches(taskPath: Path) = taskPath.name == name
    }
}


internal
object RequestedTasks {

    /**
     * The requested tasks, or `null` when the request is not plain task names or paths.
     * A name with an entry in [abbreviations] is a shortened name.
     */
    @Suppress("ReturnCount")
    fun of(startParameter: StartParameter, abbreviations: Map<String, String> = emptyMap()): List<RequestedTask>? {
        if (startParameter.excludedTaskNames.isNotEmpty()) {
            return null
        }
        val requests = startParameter.taskRequests
        if (requests.any { it.projectPath != null || it.rootDir != null }) {
            return null
        }
        val args = requests.flatMap { it.args }
        if (args.isEmpty()) {
            return null
        }
        return args.map { arg ->
            when {
                arg.startsWith("-") -> return null
                arg.startsWith(":") -> RequestedTask.ByPath(Path.path(arg))
                arg.contains(":") -> return null
                else -> abbreviations[arg]?.let { RequestedTask.ByAbbreviation(arg, it) } ?: RequestedTask.ByName(arg)
            }
        }
    }

    /**
     * The task name that each shortened task name argument selected, from the names of the [entryTaskPaths] of a graph stored in full.
     *
     * The task selector picks the one name that the argument matches best among the task names of the projects in scope,
     * and all tasks with that name become entry tasks. The names of the entry tasks in scope are some of these names and include the picked one,
     * so the matcher picks the same name among them.
     */
    fun abbreviationsOf(startParameter: StartParameter, entryTaskPaths: List<String>, defaultProjectPath: Path): Map<String, String> {
        val names = entryTaskPaths.map(Path::path)
            .filter { isSelectedByName(it.parent ?: Path.ROOT, defaultProjectPath) }
            .mapNotNullTo(HashSet()) { it.name }
        return of(startParameter).orEmpty().filterIsInstance<RequestedTask.ByName>()
            .mapNotNull { request -> NameMatcher().find(request.name, names)?.takeIf { it != request.name }?.let { request.name to it } }
            .toMap()
    }

    sealed class Selection {
        /** The selected tasks, with the position of the first argument that selects each task, which is its ordinal in the execution plan. */
        class Selected(val tasks: List<Task>, val ordinals: Map<Task, Int> = emptyMap()) : Selection()
        class NotPossible(val reason: String) : Selection()
    }

    /**
     * Selects the requested tasks of the edited [projects]. A request that matches no task of them must match a stored entry task of another project.
     */
    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    fun select(
        projects: List<ProjectInternal>,
        requestedTasks: List<RequestedTask>,
        storedWork: StoredProjectWork,
        storedTaskNames: Map<String, List<String>>,
        tasksImplyingSubprojects: Set<Path>,
        defaultProjectPath: Path
    ): Selection {
        val projectPaths = projects.map { it.identityPath }.toSet()
        val projectsInScope = projects.filter { isSelectedByName(it.identityPath, defaultProjectPath) }
        val storedEntriesOfOtherProjects = storedWork.entryTaskPaths.map(Path::path).filter { it.parent !in projectPaths }
        val selected = LinkedHashMap<Task, Int>()
        for ((ordinal, request) in requestedTasks.withIndex()) {
            fun select(tasks: Collection<Task>) = tasks.forEach { selected.putIfAbsent(it, ordinal) }
            when (request) {
                is RequestedTask.ByName -> {
                    val tasks = when (val named = tasksNamed(request.name, projectsInScope, tasksImplyingSubprojects, defaultProjectPath)) {
                        is Selection.Selected -> named.tasks
                        is Selection.NotPossible -> return named
                    }
                    if (tasks.isNotEmpty()) {
                        select(tasks)
                    } else if (storedEntriesOfOtherProjects.none(request::matches)) {
                        return Selection.NotPossible("no task matches '${request.name}' exactly")
                    }
                }

                is RequestedTask.ByAbbreviation -> {
                    val liveNames = projectsInScope.flatMapTo(HashSet()) { it.tasks.names }
                    val isNameOfReusedProject = storedTaskNames.any { (projectPath, names) ->
                        Path.path(projectPath).let { it !in projectPaths && isSelectedByName(it, defaultProjectPath) } && request.name in names
                    }
                    if (request.name !in liveNames && !isNameOfReusedProject) {
                        return Selection.NotPossible("no task is named '${request.name}', which '${request.argument}' selected")
                    }
                    // A task of the configured projects that the argument matches as well as or better than the selected name would change the selection
                    if (NameMatcher().find(request.argument, liveNames + request.name) != request.name) {
                        return Selection.NotPossible("'${request.argument}' may no longer select the tasks named '${request.name}'")
                    }
                    val tasks = when (val named = tasksNamed(request.name, projectsInScope, tasksImplyingSubprojects, defaultProjectPath)) {
                        is Selection.Selected -> named.tasks
                        is Selection.NotPossible -> return named
                    }
                    if (tasks.isNotEmpty()) {
                        select(tasks)
                    } else if (storedEntriesOfOtherProjects.none(request::matches)) {
                        return Selection.NotPossible("no task matches '${request.name}', which '${request.argument}' selected, exactly")
                    }
                }

                is RequestedTask.ByPath -> {
                    val project = projects.firstOrNull { it.identityPath == request.path.parent }
                    if (project != null) {
                        select(
                            listOf(
                                project.tasks.findByName(request.path.name!!)
                                    ?: return Selection.NotPossible("task '${request.path}' does not exist")
                            )
                        )
                    } else if (storedEntriesOfOtherProjects.none(request::matches)) {
                        return Selection.NotPossible("task '${request.path}' is not in the stored work graph")
                    }
                }
            }
        }
        return Selection.Selected(selected.keys.toList(), selected)
    }

    /**
     * The tasks named [name] that the task selector takes from [projectsInScope].
     * It does not look into the child projects of a project whose task implies them, as `help` does.
     */
    private
    fun tasksNamed(name: String, projectsInScope: List<ProjectInternal>, tasksImplyingSubprojects: Set<Path>, defaultProjectPath: Path): Selection {
        val tasks = mutableListOf<Task>()
        for (project in projectsInScope) {
            val projectPath = project.identityPath
            if (parentsInScopeOf(projectPath, defaultProjectPath).any { it.child(name) in tasksImplyingSubprojects }) {
                continue
            }
            val task = project.tasks.findByName(name)
            val taskPath = projectPath.child(name)
            val didImplySubprojects = taskPath in tasksImplyingSubprojects
            val impliesSubprojects = (task as TaskInternal?)?.impliesSubProjects ?: false
            if (impliesSubprojects != didImplySubprojects) {
                // The tasks with this name in the child projects would join or leave the selection
                return Selection.NotPossible("task '$taskPath' ${if (didImplySubprojects) "no longer implies" else "now implies"} the tasks of the child projects")
            }
            task?.let(tasks::add)
        }
        return Selection.Selected(tasks)
    }

    private
    fun parentsInScopeOf(projectPath: Path, defaultProjectPath: Path): Sequence<Path> =
        generateSequence(projectPath.parent) { it.parent }.takeWhile { isSelectedByName(it, defaultProjectPath) }

    private
    fun isSelectedByName(projectPath: Path, defaultProjectPath: Path): Boolean =
        defaultProjectPath == projectPath || defaultProjectPath == Path.ROOT ||
            projectPath.asString().startsWith(defaultProjectPath.asString() + ":")
}
