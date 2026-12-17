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
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.util.Path


internal
sealed class RequestedTask {
    abstract fun matches(taskPath: Path): Boolean

    class ByName(val name: String) : RequestedTask() {
        override fun matches(taskPath: Path) = taskPath.name == name
    }

    class ByPath(val path: Path) : RequestedTask() {
        override fun matches(taskPath: Path) = taskPath == path
    }
}


internal
object RequestedTasks {

    /**
     * The requested tasks, or `null` when the request is not plain task names or paths.
     */
    @Suppress("ReturnCount")
    fun of(startParameter: StartParameter): List<RequestedTask>? {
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
                else -> RequestedTask.ByName(arg)
            }
        }
    }

    sealed class Selection {
        class Selected(val tasks: List<Task>) : Selection()
        class NotPossible(val reason: String) : Selection()
    }

    /**
     * Selects the requested tasks of the edited [projects]. A request that matches no task of them must match a stored entry task of another project.
     */
    fun select(projects: List<ProjectInternal>, requestedTasks: List<RequestedTask>, storedWork: StoredProjectWork, defaultProjectPath: Path): Selection {
        val projectPaths = projects.map { it.identityPath }.toSet()
        val storedEntriesOfOtherProjects = storedWork.entryTaskPaths.map(Path::path).filter { it.parent !in projectPaths }
        val selected = mutableListOf<Task>()
        for (request in requestedTasks) {
            when (request) {
                is RequestedTask.ByName -> {
                    val tasks = projects
                        .filter { isSelectedByName(it.identityPath, defaultProjectPath) }
                        .mapNotNull { it.tasks.findByName(request.name) }
                    if (tasks.isNotEmpty()) {
                        selected.addAll(tasks)
                    } else if (storedEntriesOfOtherProjects.none(request::matches)) {
                        return Selection.NotPossible("no task matches '${request.name}' exactly")
                    }
                }

                is RequestedTask.ByPath -> {
                    val project = projects.firstOrNull { it.identityPath == request.path.parent }
                    if (project != null) {
                        selected.add(
                            project.tasks.findByName(request.path.name!!)
                                ?: return Selection.NotPossible("task '${request.path}' does not exist")
                        )
                    } else if (storedEntriesOfOtherProjects.none(request::matches)) {
                        return Selection.NotPossible("task '${request.path}' is not in the stored work graph")
                    }
                }
            }
        }
        return Selection.Selected(selected.distinct())
    }

    private
    fun isSelectedByName(projectPath: Path, defaultProjectPath: Path): Boolean =
        defaultProjectPath == projectPath || defaultProjectPath == Path.ROOT ||
            projectPath.asString().startsWith(defaultProjectPath.asString() + ":")
}
