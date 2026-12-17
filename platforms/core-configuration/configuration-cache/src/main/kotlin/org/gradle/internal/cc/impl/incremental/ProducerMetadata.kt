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
import org.gradle.api.artifacts.PublishArtifact
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.LocalComponentCache
import org.gradle.api.internal.tasks.AbstractTaskDependencyResolveContext
import org.gradle.api.internal.tasks.NodeExecutionContext
import org.gradle.api.internal.tasks.TaskDependencyContainer
import org.gradle.api.internal.tasks.TaskDependencyInternal
import org.gradle.api.internal.tasks.TaskDependencyResolveContext
import org.gradle.api.internal.tasks.TaskDependencyUtil
import org.gradle.api.internal.tasks.WorkNodeAction
import org.gradle.internal.cc.impl.ConfigurationCacheOperationIO
import org.gradle.internal.cc.impl.metadata.ProjectMetadataCodec
import org.gradle.internal.component.local.model.KnownFilePublishArtifact
import org.gradle.internal.component.local.model.LocalComponentArtifactMetadata
import org.gradle.internal.component.local.model.LocalComponentGraphResolveState
import org.gradle.internal.component.local.model.LocalComponentGraphResolveStateFactory
import org.gradle.internal.component.local.model.PublishArtifactLocalArtifactMetadata
import org.gradle.internal.component.model.ComponentArtifactMetadata
import org.gradle.internal.serialize.graph.IsolateOwner
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.readList
import org.gradle.internal.serialize.graph.readNonNull
import org.gradle.internal.serialize.graph.writeCollection
import org.gradle.util.Path
import java.io.File
import java.util.Date
import java.util.function.Function


/**
 * Gives the stored metadata of projects that a partial update does not configure, see [restorer].
 * Without a restorer, it creates the metadata as without a cache.
 */
internal
class IncrementalLocalComponentCache : LocalComponentCache {

    @Volatile
    var restorer: ((Path) -> LocalComponentGraphResolveState?)? = null

    override fun computeIfAbsent(projectIdentityPath: Path, factory: Function<Path, LocalComponentGraphResolveState>): LocalComponentGraphResolveState =
        restorer?.invoke(projectIdentityPath) ?: factory.apply(projectIdentityPath)
}


/**
 * Stands in for a task of a project that a partial update does not configure.
 * It is never executed: the stored node with the same task path replaces it when the work graph is patched.
 */
internal
class TaskPlaceholder(val taskPath: String) : WorkNodeAction {

    override fun run(context: NodeExecutionContext): Unit =
        error("The placeholder for task '$taskPath' cannot run.")

    override fun toString() = "placeholder for task '$taskPath'"
}


/**
 * Stores the metadata of a project with the paths of the tasks that produce each artifact,
 * and restores artifacts whose build dependencies are those tasks, or placeholders for them, see [taskFor].
 */
internal
class ProducerMetadataCodec(
    isolateOwner: IsolateOwner,
    cacheIO: ConfigurationCacheOperationIO,
    resolveStateFactory: LocalComponentGraphResolveStateFactory,
    private val taskFor: (String) -> Any
) : ProjectMetadataCodec(isolateOwner, cacheIO, resolveStateFactory) {

    override suspend fun WriteContext.writeArtifacts(artifacts: List<ComponentArtifactMetadata>) {
        writeCollection(artifacts) { artifact ->
            write(artifact)
            val taskPaths = producingTaskPathsOf((artifact as LocalComponentArtifactMetadata).buildDependencies)!!
            writeSmallInt(taskPaths.size)
            taskPaths.forEach(::writeString)
        }
    }

    override suspend fun ReadContext.readArtifacts(): List<LocalComponentArtifactMetadata> =
        readList {
            val artifact = readNonNull<PublishArtifactLocalArtifactMetadata>()
            val taskPaths = List(readSmallInt()) { readString() }
            PublishArtifactLocalArtifactMetadata(artifact.componentIdentifier, RestoredPublishArtifact(artifact.publishArtifact, taskPaths, taskFor))
        }

    companion object {

        /**
         * Why the metadata of the component cannot be restored, or `null` when it can.
         */
        fun unsupportedReasonOf(component: LocalComponentGraphResolveState): String? {
            for (variant in component.candidatesForGraphVariantSelection.allSelectableVariants) {
                for (fileDependency in variant.files) {
                    val taskPaths = (fileDependency.files.buildDependencies as? TaskDependencyContainer)?.let(::producingTaskPathsOf)
                    if (taskPaths == null || taskPaths.isNotEmpty()) {
                        return "variant '${variant.name}' has a file dependency that is built by other work"
                    }
                }
                for (artifactSet in variant.prepareForArtifactResolution().artifactVariants) {
                    for (artifact in artifactSet.artifacts) {
                        if (artifact !is PublishArtifactLocalArtifactMetadata) {
                            return "artifact '${artifact.id.displayName}' of variant '${variant.name}' is a ${artifact.javaClass.name}"
                        }
                        if (producingTaskPathsOf(artifact.buildDependencies) == null) {
                            return "artifact '${artifact.id.displayName}' of variant '${variant.name}' is built by work that is not a task"
                        }
                    }
                }
            }
            return null
        }

        /**
         * The sorted paths of the tasks in [dependencies], or `null` when it contains other work.
         */
        fun producingTaskPathsOf(dependencies: TaskDependencyContainer): List<String>? {
            val paths = sortedSetOf<String>()
            val queue = ArrayDeque<Any>()
            val context = object : AbstractTaskDependencyResolveContext() {
                override fun add(dependency: Any) {
                    queue.add(dependency)
                }

                override fun getTask(): Task? = null
            }
            dependencies.visitDependencies(context)
            while (queue.isNotEmpty()) {
                when (val dependency = queue.removeFirst()) {
                    is Task -> paths.add((dependency as TaskInternal).identityPath.asString())
                    is TaskDependencyContainer -> dependency.visitDependencies(context)
                    is Buildable -> queue.add(dependency.buildDependencies)
                    else -> return null
                }
            }
            return paths.toList()
        }
    }
}


private
class RestoredPublishArtifact(
    private val delegate: PublishArtifact,
    private val taskPaths: List<String>,
    private val taskFor: (String) -> Any
) : KnownFilePublishArtifact {

    private
    val buildDependencies = object : TaskDependencyInternal {
        override fun visitDependencies(context: TaskDependencyResolveContext) {
            taskPaths.forEach { context.add(taskFor(it)) }
        }

        override fun getDependencies(task: Task?): Set<Task> =
            TaskDependencyUtil.getDependencies(task, this)
    }

    override fun getBuildDependencies(): TaskDependencyInternal = buildDependencies

    override fun getName(): String = delegate.name

    override fun getExtension(): String = delegate.extension

    override fun getType(): String = delegate.type

    override fun getClassifier(): String? = delegate.classifier

    override fun getFile(): File = delegate.file

    override fun getDate(): Date? = delegate.date

    override fun equals(other: Any?): Boolean =
        other is RestoredPublishArtifact && other.delegate == delegate && other.taskPaths == taskPaths

    override fun hashCode(): Int = delegate.hashCode() * 31 + taskPaths.hashCode()
}
