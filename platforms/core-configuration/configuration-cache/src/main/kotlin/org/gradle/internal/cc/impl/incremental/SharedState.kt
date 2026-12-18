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

import org.gradle.api.internal.provider.ConfigurationTimeBarrier
import org.gradle.api.services.internal.BuildServiceProvider
import org.gradle.api.services.internal.ProjectScopedWhileConfiguring
import org.gradle.initialization.ClassLoaderRegistry
import org.gradle.internal.cc.impl.fingerprint.ConfigurationCacheFingerprintController
import org.gradle.internal.cc.impl.initialization.ConfigurationCacheStartParameter
import org.gradle.internal.code.UserCodeApplicationContext
import org.gradle.internal.serialize.codecs.core.IndexedNode
import org.gradle.internal.serialize.codecs.core.IndexedNodeKind
import org.gradle.internal.serialize.codecs.core.NodeComparatorKey
import org.gradle.internal.serialize.codecs.core.SuccessorKind
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex
import org.gradle.internal.service.scopes.ParallelListener
import org.gradle.internal.service.scopes.Scope
import org.gradle.internal.service.scopes.ServiceScope
import org.gradle.internal.work.WorkerLeaseService
import org.gradle.invocation.GradleCallbackRegistrationListener
import org.gradle.util.Path
import java.util.concurrent.ConcurrentHashMap


/**
 * Records the state that projects share with other projects while they are configured, and the projects that observe the task graph.
 * A partial update does not run the reused projects, so it cannot give them what such state would carry in a full run.
 * Records nothing without incremental configuration.
 *
 * With incremental configuration, a project-scoped build service gives each project that configures its own instance, which is not shared state.
 */
@ServiceScope(Scope.BuildTree::class)
@ParallelListener
internal
class SharedStateRecords(
    startParameter: ConfigurationCacheStartParameter,
    private val configurationTimeBarrier: ConfigurationTimeBarrier,
    private val userCodeContext: UserCodeApplicationContext,
    private val fingerprintController: ConfigurationCacheFingerprintController,
    private val workerLeaseService: WorkerLeaseService,
    classLoaderRegistry: ClassLoaderRegistry
) : BuildServiceProvider.Listener, BuildServiceProvider.ProjectInstances, GradleCallbackRegistrationListener {

    val isEnabled = startParameter.isIncrementalConfiguration

    private
    val isEveryServiceProjectScoped = startParameter.isEveryBuildServiceProjectScoped

    private
    val trustedCallbackSources = startParameter.trustedCallbackSources

    private
    val gradleClassLoaders = setOf(classLoaderRegistry.runtimeClassLoader, classLoaderRegistry.pluginsClassLoader)

    private
    val projectReasons = ConcurrentHashMap<String, String>()

    private
    val buildReasons = ConcurrentHashMap.newKeySet<String>()

    private
    val graphObservers = ConcurrentHashMap.newKeySet<String>()

    private
    val uses = ConcurrentHashMap.newKeySet<String>()

    override fun beforeGet(provider: BuildServiceProvider<*, *>) {
        if (!isUserServiceAtConfigurationTime(provider)) {
            return
        }
        val reason = "build service '${provider.name}'"
        val application = userCodeContext.current()
        val project = projectOf(application)
        if (project != null && isProjectScoped(provider)) {
            uses.add("$project\t$reason (project instance)\t${sourceOf(application)}")
            return
        }
        uses.add("${project ?: "-"}\t$reason\t${sourceOf(application)}${if (project == null) "\t" + callerFrames() else ""}")
        when {
            project != null -> projectUses(project, reason)
            // Outside user code, a build thread runs the lazy values of a project, such as the dependencies of a task.
            // Gradle gets the services of build event listeners on threads of its own.
            application != null || workerLeaseService.isWorkerThread -> buildReasons.add("$reason is used by code that does not belong to a project")
        }
    }

    override fun ownerOf(provider: BuildServiceProvider<*, *>): Path? =
        if (isProjectScoped(provider) && isUserServiceAtConfigurationTime(provider)) projectOf(userCodeContext.current()) else null

    // Gradle uses its own services, such as the one of the script classpath instrumentation, while it configures a project
    private
    fun isUserServiceAtConfigurationTime(provider: BuildServiceProvider<*, *>) =
        configurationTimeBarrier.isAtConfigurationTime && provider.type.classLoader !in gradleClassLoaders

    private
    fun isProjectScoped(provider: BuildServiceProvider<*, *>) =
        isEnabled && (isEveryServiceProjectScoped || provider.type.isAnnotationPresent(ProjectScopedWhileConfiguring::class.java))

    private
    fun projectOf(application: UserCodeApplicationContext.Application?): Path? =
        lockedProject() ?: fingerprintController.currentProject() ?: (application?.target as? UserCodeApplicationContext.Target.Project)?.projectIdentityPath

    /**
     * Gradle runs the lazy values of a project, such as its version or the dependencies and inputs of its tasks, outside user code
     * but under the lock of the project, also when another project asks for them.
     * Prototype shortcut: the lock has no accessor for its project, so this reads its name.
     */
    private
    fun lockedProject(): Path? =
        workerLeaseService.currentProjectLocks.singleOrNull()?.displayName
            ?.takeIf { it.startsWith(PROJECT_LOCK_NAME_PREFIX) }
            ?.let { Path.path(it.removePrefix(PROJECT_LOCK_NAME_PREFIX)) }

    override fun onCallbackRegistration(registrationPoint: String) {
        val application = userCodeContext.current() ?: return
        if (application.target is UserCodeApplicationContext.Target.Project) {
            return
        }
        val callback = "gradle." + registrationPoint.removePrefix("Gradle.").replace("TaskExecutionGraph.", "taskGraph.")
        val source = sourceOf(application)
        if (trustedCallbackSources.any { it in source }) {
            uses.add("-\t$callback (trusted)\t$source")
            return
        }
        uses.add("-\t$callback\t$source")
        buildReasons.add(
            when {
                registrationPoint.startsWith("TaskExecutionGraph.") -> "a callback that is not isolated sees the tasks of all projects ($callback)"
                registrationPoint == "Gradle.projectsEvaluated" -> "a callback that is not isolated sees all projects ($callback)"
                else -> "a callback that is not isolated runs for every project ($callback)"
            }
        )
    }

    fun projectUses(project: Path, reason: String) {
        if (isEnabled) {
            // The smallest reason, so that parallel configuration records the same one
            projectReasons.merge(project.asString(), reason) { a, b -> minOf(a, b) }
        }
    }

    fun graphObserver(project: Path) {
        if (isEnabled) {
            graphObservers.add(project.asString())
        }
    }

    /** The reason of each project that used shared state, by identity path. */
    fun projects(): Map<String, String> = projectReasons.toSortedMap()

    fun build(): List<String> = buildReasons.sorted()

    fun graphObservers(): List<String> = graphObservers.sorted()

    /** Prototype aid for measurements: every use in this build as project, state and the plugin or script that used it. */
    fun uses(): List<String> = uses.sorted()

    private
    fun sourceOf(application: UserCodeApplicationContext.Application?) =
        application?.source?.displayName?.displayName ?: "no user code"

    private
    fun callerFrames() =
        Thread.currentThread().stackTrace.asSequence()
            .filter { frame -> CALLER_FRAME_NOISE.none { frame.className.startsWith(it) } }
            .take(CALLER_FRAME_COUNT)
            .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }

    private
    companion object {
        const val PROJECT_LOCK_NAME_PREFIX = "state of project "
        const val CALLER_FRAME_COUNT = 8
        val CALLER_FRAME_NOISE = listOf(
            "org.gradle.internal.cc.impl.incremental.SharedState", "org.gradle.api.services.internal.", "org.gradle.api.internal.provider.",
            "org.gradle.internal.event.", "org.gradle.internal.dispatch.", "java.", "jdk.", "kotlin.", "com.sun.proxy.", "jdk.proxy"
        )
    }
}


/**
 * The reasons why a partial update cannot reuse the stored work of projects because of shared state, see [SharedStateRecords].
 * With [isIgnoringSharedState], only a change of the tasks of a project that observes the task graph is a reason.
 */
internal
class SharedStateChecks(private val records: SharedStateRecords, private val isIgnoringSharedState: Boolean) {

    fun checkStored(storedEntry: IncrementalEntry, invalidProjects: Collection<Path>): String? {
        if (isIgnoringSharedState) {
            return null
        }
        storedEntry.buildSharedState.firstOrNull()?.let {
            return it
        }
        return invalidProjects.firstNotNullOfOrNull { project ->
            storedEntry.projectSharedState[project.asString()]?.let { "project '$project' uses state shared with other projects ($it)" }
        }
    }

    /**
     * Checks the shared state used by this build so far. A project that the update configures but that is not invalid keeps its stored work,
     * so its use does not matter.
     */
    fun checkNow(invalidProjects: Set<Path>): String? {
        if (isIgnoringSharedState) {
            return null
        }
        records.build().firstOrNull()?.let {
            return it
        }
        val projects = records.projects()
        return invalidProjects.firstNotNullOfOrNull { project ->
            projects[project.asString()]?.let { "project '$project' now uses state shared with other projects ($it)" }
        }
    }

    fun graphObserversOutside(storedEntry: IncrementalEntry, invalidProjects: Set<Path>): Set<String> {
        val invalidPaths = invalidProjects.mapTo(HashSet()) { it.asString() }
        return (storedEntry.graphObservers + records.graphObservers()).filterTo(sortedSetOf()) { it !in invalidPaths }
    }

    /**
     * A task graph listener of a project that the update does not run would see the tasks of the project in the stored graph.
     * The update can only remove tasks of such a project: a task that the stored graph does not have makes it fall back earlier.
     */
    fun checkGraphObservers(storedEntry: IncrementalEntry, invalidProjects: Set<Path>, placeholderPaths: Set<String>, observers: Set<String>): String? {
        if (observers.isEmpty()) {
            return null
        }
        val removed = GraphObservers.removedTasks(storedEntry.index, invalidProjects.mapTo(HashSet()) { it.asString() }, placeholderPaths, observers)
        return removed.keys.firstOrNull()?.let { "the tasks of project '$it' in the task graph change, and the project observes the task graph" }
    }
}


/**
 * Predicts what a partial update does to the tasks of projects that it does not configure, before anything is scheduled.
 */
internal
object GraphObservers {

    /**
     * The tasks of [projects] that the stored graph has and that [WorkGraphPatch.patch] removes, when it replaces the nodes of
     * [invalidProjects] by new nodes that reach the stored tasks [placeholderPaths].
     * The patch removes nodes that the old nodes of [invalidProjects] reach and that the entry nodes no longer reach.
     * This assumes the new nodes are reached, so it can miss a removal; the caller checks the patched graph again.
     */
    fun removedTasks(index: WorkGraphIndex, invalidProjects: Set<String>, placeholderPaths: Set<String>, projects: Set<String>): Map<String, List<String>> {
        val nodes = index.nodes.filter { it.comparatorRank != NodeComparatorKey.ORDINAL }
        val nodesById = nodes.associateBy { it.id }
        val oldIds = nodes.filter { it.ownerProject in invalidProjects }.mapTo(HashSet()) { it.id }
        val finalizersOf = HashMap<Int, MutableList<Int>>()
        for (node in nodes) {
            for (finalized in node.successorsOrEmpty(SuccessorKind.FINALIZING)) {
                finalizersOf.getOrPut(finalized) { mutableListOf() }.add(node.id)
            }
        }
        fun reach(start: Collection<Int>): Set<Int> {
            val reached = HashSet<Int>()
            val queue = ArrayDeque(start)
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst()
                if (id in oldIds || id !in nodesById || !reached.add(id)) {
                    continue
                }
                val node = nodesById.getValue(id)
                REACHING_KINDS.forEach { queue.addAll(node.successorsOrEmpty(it).asList()) }
                finalizersOf[id]?.let(queue::addAll)
            }
            return reached
        }
        val candidates = reach(nodes.filter { it.id in oldIds }.flatMap { node -> REACHING_KINDS.flatMap { node.successorsOrEmpty(it).asList() } })
        val kept = reach(
            index.entryNodeIds.filter { it !in oldIds } +
                nodes.filter { it.kind == IndexedNodeKind.TASK && it.label in placeholderPaths }.map { it.id }
        )
        return candidates.asSequence()
            .filter { it !in kept }
            .map(nodesById::getValue)
            .filter { it.kind == IndexedNodeKind.TASK && it.ownerProject in projects }
            .groupBy({ it.ownerProject!! }, { it.label })
            .mapValues { it.value.sorted() }
            .toSortedMap()
    }

    fun tasksOf(index: WorkGraphIndex, project: String): Set<String> =
        index.nodes.filter { it.kind == IndexedNodeKind.TASK && it.ownerProject == project }.mapTo(HashSet()) { it.label }

    private
    val REACHING_KINDS = listOf(SuccessorKind.DEPENDENCY, SuccessorKind.LIFECYCLE)

    private
    fun IndexedNode.successorsOrEmpty(kind: SuccessorKind): IntArray =
        if (kind.ordinal < successors.size) successorsOf(kind) else IntArray(0)
}
