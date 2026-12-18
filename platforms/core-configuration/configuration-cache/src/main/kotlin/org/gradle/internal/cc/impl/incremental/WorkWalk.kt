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

import org.gradle.api.Buildable
import org.gradle.api.Task
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.TaskInternalUtil
import org.gradle.api.internal.artifacts.transform.DefaultTransformNodeDependency
import org.gradle.api.internal.artifacts.transform.TransformStepNode
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.tasks.AbstractTaskDependencyResolveContext
import org.gradle.api.internal.tasks.TaskDependencyContainer
import org.gradle.api.internal.tasks.TaskDependencyResolveException
import org.gradle.api.internal.tasks.WorkNodeAction
import org.gradle.internal.build.BuildStateRegistry
import org.gradle.util.Path
import java.util.Collections
import java.util.IdentityHashMap


internal
sealed class WorkCheck {
    class Possible(
        /** The tasks of the edited projects that scheduling would reach. */
        val taskPaths: Set<String>,
        /** The tasks of projects that are not configured that scheduling would reach. */
        val placeholderPaths: Set<String>
    ) : WorkCheck()

    class NotPossible(val reason: String) : WorkCheck()
}


/**
 * Finds the work that scheduling tasks of the edited projects would reach, before anything is scheduled.
 */
internal
object WorkWalk {

    /**
     * Walks the work that scheduling would reach, to find work outside the edited projects before anything is scheduled.
     * Work of projects that are not configured is reached as placeholders.
     */
    fun check(editedProjects: Set<Path>, roots: List<Task>, builds: BuildStateRegistry): WorkCheck {
        val tasks = LinkedHashSet<String>()
        val placeholders = LinkedHashSet<String>()
        val seen = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        // Each work with the task whose dependencies reach it, to report a failure like scheduling does
        val queue = ArrayDeque<Pair<Any, Task?>>(roots.map { it to null })
        var currentTask: Task? = null
        val context = object : AbstractTaskDependencyResolveContext() {
            override fun add(dependency: Any) {
                queue.add(dependency to currentTask)
            }

            override fun getTask(): Task? = currentTask
        }
        while (queue.isNotEmpty()) {
            val (work, dependent) = queue.removeFirst()
            if (!seen.add(work)) {
                continue
            }
            currentTask = work as? Task ?: dependent
            val outcome = try {
                visit(work, editedProjects, builds, context, queue, tasks, placeholders)
            } catch (e: Exception) {
                throw currentTask?.let { TaskDependencyResolveException("Could not determine the dependencies of $it.", e) } ?: e
            }
            outcome?.let { return it }
        }
        return WorkCheck.Possible(tasks, placeholders)
    }

    @Suppress("ReturnCount", "CyclomaticComplexMethod", "LongParameterList")
    private
    fun visit(
        work: Any,
        editedProjects: Set<Path>,
        builds: BuildStateRegistry,
        context: AbstractTaskDependencyResolveContext,
        queue: ArrayDeque<Pair<Any, Task?>>,
        tasks: MutableSet<String>,
        placeholders: MutableSet<String>
    ): WorkCheck.NotPossible? {
        val dependent = context.task
        when (work) {
            is TaskInternal -> {
                val buildPath = work.taskIdentity.projectIdentity.buildPath
                if (buildPath != Path.ROOT) {
                    if (isExecutedSuccessfully(work, buildPath, builds)) {
                        // Scheduling leaves it out of the plan, see `TaskInAnotherBuild.getInitialState`
                        return null
                    }
                    return WorkCheck.NotPossible("task '${work.identityPath}' of build '$buildPath' would be scheduled")
                }
                if (work.identityPath.parent !in editedProjects) {
                    return WorkCheck.NotPossible("task '${work.identityPath}' of another project would be scheduled")
                }
                if (work.reasonTaskIsIncompatibleWithConfigurationCache.isPresent) {
                    return WorkCheck.NotPossible("task '${work.identityPath}' is not compatible with the configuration cache")
                }
                tasks.add(work.identityPath.asString())
                TaskInternalUtil.getTaskDependencies(work).visitDependencies(context)
                TaskInternalUtil.getLifecycleDependencies(work).visitDependencies(context)
                for (finalizer in orderingTargetsOf(work, TaskInternalUtil.getFinalizedBy(work))) {
                    if (finalizer !is TaskInternal || finalizer.identityPath.parent !in editedProjects) {
                        return WorkCheck.NotPossible("task '${work.identityPath}' is finalized by $finalizer of another project")
                    }
                    queue.add(finalizer to dependent)
                }
                val ordering = orderingTargetsOf(work, TaskInternalUtil.getMustRunAfter(work)) + orderingTargetsOf(work, TaskInternalUtil.getShouldRunAfter(work))
                ordering.firstOrNull { it is TaskInternal && it.identityPath.parent !in editedProjects }?.let {
                    return WorkCheck.NotPossible("task '${work.identityPath}' must run after $it of another project")
                }
            }

            is TaskPlaceholder -> placeholders.add(work.taskPath)
            is TaskDependencyContainer -> work.visitDependencies(context)
            is Buildable -> queue.add(work.buildDependencies to dependent)
            is DefaultTransformNodeDependency -> work.nodes.forEach { queue.add(it to dependent) }
            is TransformStepNode -> {
                queue.add(work.transformStep to dependent)
                queue.add(work.upstreamDependencies to dependent)
                when (work) {
                    is TransformStepNode.InitialTransformStepNode -> queue.add(work.inputArtifact to dependent)
                    is TransformStepNode.ChainedTransformStepNode -> queue.add(work.previousTransformStepNode to dependent)
                }
            }

            is WorkNodeAction -> {
                // Scheduling it would add a node that a partial update cannot store, such as resolving a classes directory of an included build
                val owner = (work.owningProject as ProjectInternal?)?.identityPath
                if (owner != null && owner !in editedProjects) {
                    return WorkCheck.NotPossible("the work '$work' of project '$owner' would be scheduled")
                }
                work.visitDependencies(context)
            }
            else -> return WorkCheck.NotPossible("the work that '$work' stands for is not known")
        }
        return null
    }

    private
    fun isExecutedSuccessfully(task: TaskInternal, buildPath: Path, builds: BuildStateRegistry): Boolean {
        val node = builds.getBuild(buildPath).workGraph.locateTaskNode(task)
        return node.isExecuted && node.isSuccessful
    }

    /**
     * Finalizers and must-run-after or should-run-after targets, which are tasks or placeholders.
     */
    private
    fun orderingTargetsOf(task: Task, dependencies: TaskDependencyContainer): List<Any> {
        val targets = mutableListOf<Any>()
        val queue = ArrayDeque<Any>()
        val context = object : AbstractTaskDependencyResolveContext() {
            override fun add(dependency: Any) {
                queue.add(dependency)
            }

            override fun getTask(): Task = task
        }
        dependencies.visitDependencies(context)
        while (queue.isNotEmpty()) {
            when (val target = queue.removeFirst()) {
                is Task, is TaskPlaceholder -> targets.add(target)
                is TaskDependencyContainer -> target.visitDependencies(context)
                is Buildable -> queue.add(target.buildDependencies)
                else -> targets.add(target)
            }
        }
        return targets
    }
}
