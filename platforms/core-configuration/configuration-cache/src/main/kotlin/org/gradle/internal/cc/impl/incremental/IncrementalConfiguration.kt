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

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import org.gradle.api.CircularReferenceException
import org.gradle.api.Task
import org.gradle.api.internal.GradleInternal
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.artifacts.DefaultModuleVersionIdentifier
import org.gradle.api.internal.artifacts.configurations.ProjectComponentObservationListener
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.BuildTreeLocalComponentProvider
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.LocalComponentCache
import org.gradle.api.internal.project.HoldsProjectState
import org.gradle.api.internal.project.ProjectState
import org.gradle.api.logging.Logging
import org.gradle.configuration.ProjectConfigurationDeferral
import org.gradle.execution.plan.ActionNode
import org.gradle.execution.plan.LocalTaskNode
import org.gradle.execution.plan.Node
import org.gradle.execution.plan.TaskInAnotherBuild
import org.gradle.execution.plan.TaskNode
import org.gradle.initialization.ProjectsEvaluatedNotifier
import org.gradle.internal.Factory
import org.gradle.internal.build.BuildStateRegistry
import org.gradle.internal.buildtree.BuildTreeWorkGraph
import org.gradle.internal.cc.base.serialize.IsolateOwners
import org.gradle.internal.cc.impl.CheckedFingerprint
import org.gradle.internal.cc.impl.ConfigurationCacheBuildTreeIO
import org.gradle.internal.cc.impl.ConfigurationCacheRepository
import org.gradle.internal.cc.impl.ConfigurationCacheStateFile
import org.gradle.internal.cc.impl.StateType
import org.gradle.internal.cc.impl.serialize.ChainedStringDecoder
import org.gradle.internal.cc.impl.serialize.SharedClassLoaderScopes
import org.gradle.internal.cc.impl.serialize.openAll
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.internal.operations.BuildOperationRunner
import org.gradle.internal.serialize.codecs.core.IdForNode
import org.gradle.internal.serialize.codecs.core.IndexedNode
import org.gradle.internal.serialize.codecs.core.IndexedNodeKind
import org.gradle.internal.serialize.codecs.core.SuccessorKind
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex
import org.gradle.internal.serialize.graph.InlineStringDecoder
import org.gradle.internal.serialize.graph.InlineStringEncoder
import org.gradle.internal.serialize.graph.IsolateOwner
import org.gradle.internal.service.scopes.ParallelListener
import org.gradle.util.Path
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap


/**
 * Updates a stored work graph by configuring a single project, see [tryPartialUpdate].
 */
@Suppress("LargeClass")
internal
class IncrementalConfiguration(
    private val buildStateRegistry: BuildStateRegistry,
    private val cacheIO: ConfigurationCacheBuildTreeIO,
    private val observedProjects: ObservedProjects,
    private val isolateOwner: () -> IsolateOwner
) {

    sealed class Outcome {
        class NotPossible(val reason: String) : Outcome()
        class Updated(
            val graph: BuildTreeWorkGraph.FinalizedGraph,
            /** The identity paths of the projects whose stored state and fingerprint are kept. */
            val reusedProjects: Set<Path>
        ) : Outcome()
    }

    private
    val rootBuild
        get() = buildStateRegistry.rootBuild

    private
    val rootGradle: GradleInternal
        get() = rootBuild.mutableModel

    private
    val taskArguments
        get() = TaskArguments(rootBuild)

    /**
     * Writes the [IncrementalEntry] for a work graph that was just stored in full, or deletes a stale one.
     * Deletes the node files of [previousEntry] that the new graph does not use.
     */
    fun storeEntry(indexedWorkGraph: IndexedWorkGraph?, previousEntry: IncrementalEntry?, layout: ConfigurationCacheRepository.Layout) {
        val workFile = layout.fileFor(StateType.Work)
        val entryFile = workFile.incrementalEntryFile()
        val index = indexedWorkGraph?.written
        if (index == null) {
            entryFile.delete()
            return
        }
        // Nodes of the root build's graph can belong to projects of included builds, such as the artifacts they produce
        val ownerProjects = index.nodes.mapNotNullTo(LinkedHashSet()) { it.ownerProject }
            .filterTo(LinkedHashSet()) { rootBuild.projects.findProject(Path.path(it)) != null }
        val allProjects = rootBuild.projects.allProjects
        val facts = factsOf(observedProjects.targets())
        val metadataStart = System.nanoTime()
        // The metadata is written after the work graph closed its string table, so it continues the ids in a table of its own
        val firstStrings = indexedWorkGraph.writtenStrings
        val metadataStrings = firstStrings?.let { cacheIO.nextStringTable(it, workFile.relatedStateFile(Path.path(stringTableName(1)))) }
        val metadata = (metadataStrings ?: InlineStringEncoder).use {
            storedMetadata.write(facts.keys, 0, workFile, it)
        }
        val stringTables = when {
            firstStrings == null -> emptyList()
            metadataStrings!!.isWritten -> listOf(FIRST_STRING_TABLE, stringTableName(1))
            else -> listOf(FIRST_STRING_TABLE)
        }
        logger.info(
            "Incremental configuration: stored the metadata of {} projects in {} ms, {} bytes, {} projects cannot be restored: {}",
            metadata.files.size, (System.nanoTime() - metadataStart) / 1_000_000,
            metadata.files.values.sumOf { workFile.relatedStateFile(Path.path(it)).stateFile.file.length() },
            metadata.unrestorable.size, metadata.unrestorable
        )
        val buildServiceFiles = BuildServiceTable.writeTables(cacheIO, workFile, IsolateOwners.OwnerGradle(rootGradle), indexedWorkGraph.encodedBuildServices, 0)
        val entry = IncrementalEntry(
            index,
            buildServiceFiles,
            stringTables,
            indexedWorkGraph.isOnlyRootBuildWithWork,
            facts,
            ownerProjects.associateWith { records.recordOf(projectStateOf(it)) },
            records.buildScopedRecord(),
            allProjects.filter { it.childProjects.isNotEmpty() }.associate { it.identityPath.asString() to records.classLoaderExportsOf(it) },
            allProjects.associate { it.identityPath.asString() to records.publicationsOf(it) },
            allProjects.associate { it.identityPath.asString() to it.mutableModel.run { listOf(group.toString(), version.toString()) } },
            ownerProjects.associateWith { records.taskNamesOf(projectStateOf(it)) },
            records.lookedUpTaskNames(),
            buildServiceRecords.current(),
            metadata.files,
            metadata.unrestorable,
            observedProjects.observations(),
            observedProjects.buildTargets().sorted(),
            records.systemPropertyChanges.all(),
            RequestedTasks.abbreviationsOf(rootGradle.startParameter, entryTaskPathsOf(index), rootGradle.defaultProjectState.identityPath),
            records.tasksImplyingSubprojects(),
            projectSharedState = sharedState.projects().filterKeys { rootBuild.projects.findProject(Path.path(it)) != null },
            buildSharedState = sharedState.build(),
            graphObservers = sharedState.graphObservers().filter { rootBuild.projects.findProject(Path.path(it)) != null }
        ).let { entry ->
            if (taskArguments.isSeveral()) entry.copy(entryOrdinals = taskArguments.entryOrdinalsOf(index), taskKinds = taskArguments.taskKindsOfPlan()) else entry
        }
        write(entry, entryFile)
        if (isDebugOptionEnabled(CHECK_RELINK_OPTION)) {
            taskArguments.checkRelink(entry)
        }
        if (previousEntry != null) {
            deleteUnusedNodeFiles(workFile, previousEntry.index, index)
            deleteUnusedMetadataFiles(workFile, previousEntry, entry)
            (previousEntry.stringTables - stringTables.toSet()).forEach {
                workFile.relatedStateFile(Path.path(it)).delete()
            }
        }
    }

    fun deleteUnusedNodeFiles(workFile: ConfigurationCacheStateFile, previous: WorkGraphIndex, current: WorkGraphIndex) {
        (previous.ownerFiles - current.ownerFiles.toSet()).forEach {
            workFile.relatedStateFile(Path.path(it)).delete()
        }
    }

    private
    fun entryTaskPathsOf(index: WorkGraphIndex): List<String> {
        val entryNodeIds = index.entryNodeIds.toSet()
        return index.nodes.filter { it.id in entryNodeIds && it.kind == IndexedNodeKind.TASK }.map { it.label }
    }

    private
    fun factsOf(projectPaths: Collection<Path>): Map<String, String> {
        val componentProvider = rootGradle.serviceOf<BuildTreeLocalComponentProvider>()
        return projectPaths
            .filter { it.asString().let { path -> rootBuild.projects.findProject(Path.path(path)) != null } }
            .sortedBy { it.asString() }
            .associate { path -> path.asString() to ProjectFacts.fingerprintOf(projectStateOf(path.asString()), componentProvider) }
    }

    /**
     * Configures only the invalid projects and replaces their part of the stored work graph.
     * Reused projects contribute their stored metadata and placeholders for their tasks.
     * Returns [Outcome.NotPossible] when the normal full path must be taken; this is decided before any work is scheduled.
     */
    @Suppress("ReturnCount", "CyclomaticComplexMethod", "LongParameterList")
    fun tryPartialUpdate(
        graph: BuildTreeWorkGraph,
        invalidProjects: CheckedFingerprint.InvalidProjects,
        hasPlainTaskSelection: Boolean,
        storedEntry: IncrementalEntry?,
        readStateFile: StateFileReader,
        store: (write: (ConfigurationCacheRepository.Layout) -> Pair<() -> Unit, () -> Unit>) -> Unit,
        discardEntry: () -> Unit
    ): Outcome {
        if (invalidProjects.all.values.any { it.buildPath != Path.ROOT }) {
            return notPossible("a changed project is not in the root build")
        }
        if (!hasPlainTaskSelection) {
            return notPossible("the task selection is not supported")
        }
        val requestedTasks = RequestedTasks.of(rootGradle.startParameter, storedEntry?.abbreviations.orEmpty())
            ?: return notPossible("the requested tasks are not plain task names or paths")
        if (storedEntry == null) {
            return notPossible("the entry has no work graph index")
        }
        if (!storedEntry.isOnlyRootBuildWithWork) {
            return notPossible("builds other than the root build have work")
        }
        if (requestedTasks.size > 1 && storedEntry.entryOrdinals.isEmpty()) {
            return notPossible("the task argument of each stored entry task is not known")
        }
        val editedProjects = invalidProjects.all.values.mapTo(sortedSetOf(compareBy<Path> { it.asString() })) { it.projectPath }
        // A cheap first check; the projects that spreading adds are checked again
        checkStoredWork(storedEntry, editedProjects, requestedTasks)?.let {
            return notPossible(it)
        }
        sharedStateChecks.checkStored(storedEntry, editedProjects)?.let {
            return notPossible(it)
        }
        val invalidShareLimit = invalidShareLimitOf(storedEntry)
        invalidShareLimit(editedProjects)?.let {
            return notPossible(it)
        }
        val componentCache = rootGradle.serviceOf<LocalComponentCache>() as? IncrementalLocalComponentCache
            ?: return notPossible("the component metadata cache does not support incremental configuration")

        val deferral = rootGradle.serviceOf<ProjectConfigurationDeferral>()
        timings.start()
        deferral.isDeferred = true
        try {
            rootBuild.ensureProjectsConfigured()
        } finally {
            deferral.isDeferred = false
        }
        // Read in the background; the stored metadata of reused projects and the new string table need them
        val strings = storedEntry.stringTables.takeIf { it.isNotEmpty() }?.let { tables ->
            tables.openAll { table -> readStateFile.read(table, cacheIO::openStringTable) }.let(::ChainedStringDecoder)
        }
        val sharedScopes = SharedClassLoaderScopes()
        val unconfigured = UnconfiguredProjects(rootBuild, editedProjects, storedEntry) { file ->
            readStateFile.read(file) { storedMetadata.read(it, strings ?: InlineStringDecoder, sharedScopes) }
        }
        componentCache.restorer = unconfigured::restoreMetadata
        deferral.setTaskPlaceholders(unconfigured::placeholderFor)
        deferral.setStoredModuleIds { path ->
            storedEntry.moduleIds[path.asString()]?.takeIf { unconfigured.isReused(path) }?.let { (group, version) ->
                DefaultModuleVersionIdentifier.newId(group, rootBuild.projects.getProject(path).name, version)
            }
        }
        val outcome = try {
            configureProjectsAndUpdate(graph, requestedTasks, storedEntry, unconfigured, readStateFile, invalidShareLimit, strings, store)
        } catch (e: Throwable) {
            if (unconfigured.restoredProjects.isNotEmpty()) {
                // The failure may come from restored metadata, and retrying on the live resolution state is not safe, so the next build runs in full
                discardEntry()
            }
            throw e
        } finally {
            strings?.close()
            componentCache.restorer = null
            deferral.setTaskPlaceholders(null)
            deferral.setStoredModuleIds(null)
            // Projects configured later must resolve against their own metadata
            (rootGradle.serviceOf<BuildTreeLocalComponentProvider>() as HoldsProjectState).discardAll()
        }
        if (outcome is Outcome.NotPossible) {
            // The full path must see the projects configured as without incremental configuration
            deferral.runDeferredConfiguration()
        } else {
            deferral.discardDeferredConfiguration()
        }
        logger.info("Incremental configuration timings: {}", timings)
        return outcome
    }

    /**
     * Checks that the stored work graph can be patched for [projects], and returns why not.
     */
    private
    fun checkStoredWork(storedEntry: IncrementalEntry, projects: Set<Path>, requestedTasks: List<RequestedTask>): String? {
        val analysis = WorkGraphPatch.analyze(storedEntry.index, projects.mapTo(LinkedHashSet()) { it.asString() })
        if (analysis is Analysis.NotPossible) {
            return analysis.reason
        }
        for (entryTaskPath in (analysis as Analysis.Possible).work.entryTaskPaths) {
            val taskPath = Path.path(entryTaskPath)
            if (taskPath.parent !in projects && requestedTasks.none { it.matches(taskPath) }) {
                return "the stored entry task '$entryTaskPath' does not match the requested tasks"
            }
        }
        return null
    }

    /**
     * Gives why a partial update with the given invalid projects costs more than a full run, or `null` when it does not.
     * Configuring and walking most projects again costs more than configuring all of them once.
     */
    private
    fun invalidShareLimitOf(storedEntry: IncrementalEntry): (Collection<Path>) -> String? {
        val share = debugOption(MAX_INVALID_SHARE_OPTION)?.toDouble() ?: DEFAULT_MAX_INVALID_SHARE
        if (share >= 1.0) {
            return { null }
        }
        val projectsWithWork = storedEntry.index.nodes.mapNotNullTo(HashSet()) { it.ownerProject }.size
        return { invalid ->
            if (invalid.size > share * projectsWithWork) "${invalid.size} of $projectsWithWork projects with work must be configured" else null
        }
    }

    /**
     * Reads a state file of the stored entry.
     */
    interface StateFileReader {
        fun <T : Any> read(fileName: String, read: (ConfigurationCacheStateFile) -> T): T
    }

    @Suppress("ReturnCount", "LongMethod", "LongParameterList", "CyclomaticComplexMethod")
    private
    fun configureProjectsAndUpdate(
        graph: BuildTreeWorkGraph,
        requestedTasks: List<RequestedTask>,
        storedEntry: IncrementalEntry,
        unconfigured: UnconfiguredProjects,
        readStateFile: StateFileReader,
        invalidShareLimit: (Collection<Path>) -> String?,
        strings: ChainedStringDecoder?,
        store: (write: (ConfigurationCacheRepository.Layout) -> Pair<() -> Unit, () -> Unit>) -> Unit
    ): Outcome {
        val factSpreading = FactSpreading(rootBuild)
        val spreading = factSpreading.spread(unconfigured, storedEntry, invalidShareLimit)
        timings.mark("configure")
        timings.addNanos("of which facts", factSpreading.factsNanos)
        timings.addNanos("of which restoring metadata", unconfigured.restoreNanos.get())
        if (spreading is FactSpreading.Outcome.NotPossible) {
            return notPossible(spreading.reason)
        }
        val spread = spreading as FactSpreading.Outcome.Done
        unconfigured.restoredProjects.firstOrNull { it in spread.changedProjects }?.let {
            // A consumer may hold a resolution of the old metadata, which the full path would keep
            error("Incremental configuration restored the metadata of project '$it' before its facts changed. Disable incremental configuration to work around this.")
        }
        val invalidProjects: Set<Path> = unconfigured.invalidProjects.sortedBy { it.asString() }.toCollection(LinkedHashSet())
        logger.lifecycle(
            "Incremental configuration: spreading added {} projects in {} rounds, {} projects have changed facts",
            spread.addedProjects, spread.rounds, spread.changedProjects.size
        )
        checkStoredWork(storedEntry, invalidProjects, requestedTasks)?.let {
            return notPossible(it)
        }
        sharedStateChecks.checkStored(storedEntry, invalidProjects)?.let {
            return notPossible(it)
        }
        val storedWork = (WorkGraphPatch.analyze(storedEntry.index, invalidProjects.mapTo(LinkedHashSet()) { it.asString() }) as Analysis.Possible).work
        checkConfiguredProjects(unconfigured)?.let {
            return notPossible(it)
        }
        val projectStates = invalidProjects.map { rootBuild.projects.getProject(it) }
        val selection = RequestedTasks.select(
            projectStates.map { it.mutableModel }, requestedTasks, storedWork, storedEntry.taskNames,
            storedEntry.tasksImplyingSubprojects.mapTo(HashSet(), Path::path), rootGradle.defaultProjectState.identityPath
        )
        if (selection is RequestedTasks.Selection.NotPossible) {
            return notPossible(selection.reason)
        }
        val requestedTasksOfProjects = (selection as RequestedTasks.Selection.Selected).tasks
        val selectionOrdinals = selection.ordinals
        val requiredTasks = storedWork.requiredTaskPaths.map { taskPath ->
            val path = Path.path(taskPath)
            rootBuild.projects.getProject(path.parent!!).mutableModel.tasks.findByName(path.name!!)
                ?: return notPossible("task '$taskPath', which other projects depend on, no longer exists")
        }
        val walkStart = System.nanoTime()
        val restoreNanosBeforeWalk = unconfigured.restoreNanos.get()
        val workCheck = rootBuild.projects.withMutableStateOfAllProjects(Factory {
            WorkWalk.check(invalidProjects, requestedTasksOfProjects + requiredTasks, buildStateRegistry)
        })
        timings.add("of which walk", walkStart)
        timings.addNanos("of which walk restoring metadata", unconfigured.restoreNanos.get() - restoreNanosBeforeWalk)
        // Resolving the dependencies of the walked work configures a project whose metadata cannot be restored
        checkConfiguredProjects(unconfigured)?.let {
            return notPossible(it)
        }
        if (workCheck is WorkCheck.NotPossible) {
            return notPossible(workCheck.reason)
        }
        val work = workCheck as WorkCheck.Possible
        work.taskPaths.firstOrNull { it in storedWork.unscheduledOrderingTargets }?.let {
            return notPossible("task '$it' would be scheduled, and a task of another project must or should run after it")
        }
        val storedTaskIds = storedEntry.index.nodes
            .filter { it.kind == IndexedNodeKind.TASK && it.ownerProject?.let(Path::path) !in invalidProjects }
            .associate { it.label to it.id }
        work.placeholderPaths.firstOrNull { it !in storedTaskIds }?.let {
            return notPossible("task '$it' of a reused project would be scheduled, but it is not in the stored work graph")
        }
        for (projectState in projectStates) {
            records.checkProjectRecords(projectState, storedEntry)?.let {
                return notPossible(it)
            }
        }
        val observedInvalidProjects = (observedProjects.targets().filter { it in invalidProjects }.map { it.asString() } +
            storedEntry.facts.keys.filter { Path.path(it) in invalidProjects }).toSortedSet()
        val componentProvider = rootGradle.serviceOf<BuildTreeLocalComponentProvider>()
        val facts = observedInvalidProjects.associateWith { spread.factsByProject[it] ?: ProjectFacts.fingerprintOf(projectStateOf(it), componentProvider) }
        val projectsWithWork = work.taskPaths.mapNotNullTo(HashSet()) { Path.path(it).parent }
        for (projectState in projectStates) {
            val stored = storedEntry.projectRecords[projectState.identityPath.asString()]
            if ((stored != null || projectState.identityPath in projectsWithWork) && records.recordOf(projectState) != stored) {
                return notPossible("the build directory or input normalization of project '${projectState.identityPath}' has changed")
            }
        }
        records.checkBuildScopedRecord(storedEntry.buildScopedRecord)?.let {
            return notPossible(it)
        }
        sharedStateChecks.checkNow(invalidProjects)?.let {
            return notPossible(it)
        }
        val graphObservers = sharedStateChecks.graphObserversOutside(storedEntry, invalidProjects)
        sharedStateChecks.checkGraphObservers(storedEntry, invalidProjects, work.placeholderPaths, graphObservers)?.let {
            return notPossible(it)
        }
        records.checkSystemPropertyChanges(storedEntry)?.let {
            return notPossible(it)
        }
        val buildServices = buildServiceRecords.current()
        buildServiceRecords.check(buildServices, storedEntry.buildServices)?.let {
            return notPossible(it)
        }
        timings.mark("checks")

        ProjectsEvaluatedNotifier(rootGradle.serviceOf<BuildOperationRunner>()).notify(rootGradle)
        val entryNodes = requestedTasksOfProjects.map(::nodeOf)
        val scheduledTasks = (requestedTasksOfProjects + requiredTasks).distinct()
        val finalizedGraph = graph.scheduleWork { builder ->
            builder.withWorkGraph(rootBuild) { workGraph ->
                rootBuild.projects.withMutableStateOfAllProjects { workGraph.addEntryTasks(scheduledTasks) }
            }
        }
        val scheduledNodes = rootGradle.taskGraph.executionPlan?.contents?.scheduledNodes?.scheduledNodes.orEmpty()
        val (placeholderNodes, nodes) = scheduledNodes.partition(::isPlaceholder)
        checkScheduledNodes(nodes, invalidProjects)
        val invalidPaths = invalidProjects.map { it.asString() }.toSet()
        val isOfInvalidProject = { taskPath: String -> Path.path(taskPath).parent?.asString() in invalidPaths }
        val ordinalsUpdate = if (requestedTasks.size > 1) {
            taskArguments.update(storedEntry, nodes.filterIsInstance<LocalTaskNode>(), selectionOrdinals, isOfInvalidProject, requestedTasks.size)
        } else {
            null
        }
        val storedRootBuildServices = storedEntry.buildServiceFiles[Path.ROOT.asString()]
            ?.let { file -> readStateFile.read(file) { BuildServiceTable.read(cacheIO, it, IsolateOwners.OwnerGradle(rootGradle)) } }
            .orEmpty()
        timings.mark("schedule")

        store { layout ->
            val generation = storedEntry.index.nextNodeId
            val newOrdinalNodes = ordinalsUpdate?.newOrdinalNodes.orEmpty()
            val ids = assignNodeIds(nodes + newOrdinalNodes, generation, placeholderNodes, storedTaskIds)
            val workFile = layout.fileFor(StateType.Work)
            // A table that a failed update wrote is not in the entry, and the next update at this position replaces it
            val stringTable = stringTableName(storedEntry.stringTables.size)
            val stringEncoder = strings?.let { cacheIO.stringTableAfter(it.allStrings(), workFile.relatedStateFile(Path.path(stringTable))) }
            timings.mark("string tables preload")
            strings?.let { timings.addNanos("string tables read in the background", it.readNanos) }
            val (writtenNodes, encodedServices, metadata) = (stringEncoder ?: InlineStringEncoder).use { encoder ->
                val (writtenNodes, encodedServices) = rootGradle.serviceOf<EncodedBuildServices>().recording {
                    cacheIO.writeNodesOfOwnersTo(workFile, nodes + newOrdinalNodes, ids.first, generation, encoder)
                }
                timings.mark("write nodes")
                Triple(writtenNodes, encodedServices, storedMetadata.write(observedInvalidProjects, generation, workFile, encoder))
            }
            val stringTables = storedEntry.stringTables + listOfNotNull(stringTable.takeIf { stringEncoder?.isWritten == true })
            val rootBuildServiceFile = BuildServiceTable.writeTables(
                cacheIO, workFile, IsolateOwners.OwnerGradle(rootGradle), buildServiceRecords.updatedRootTable(storedRootBuildServices, encodedServices), generation
            )
            val newOrdinalNodeIds = newOrdinalNodes.mapTo(HashSet(), ids.first)
            val (writtenOrdinalNodes, writtenProjectNodes) = writtenNodes.partition { it.id in newOrdinalNodeIds }
            val newNodes = withOrderingToPlaceholders(writtenProjectNodes, nodes, ids.first, storedTaskIds)
            timings.mark("write metadata")
            val newEntryNodeIds = nodes.filter { it in entryNodes }.map(ids.first)
            val patchOrdinals = ordinalsUpdate?.let { PatchOrdinals(it.entryOrdinals, it.taskKinds::kindOf, writtenOrdinalNodes) }
            val patched = try {
                WorkGraphPatch.patch(storedEntry.index, storedWork, newNodes, newEntryNodeIds, ids.second, patchOrdinals)
            } catch (e: CircularReferenceException) {
                // The stored graph no longer matches the build, and a full run reports the cycle the usual way
                layout.fileFor(StateType.Entry).delete()
                throw e
            }
            timings.mark("patch")
            graphObservers.firstOrNull { GraphObservers.tasksOf(patched, it) != GraphObservers.tasksOf(storedEntry.index, it) }?.let {
                layout.fileFor(StateType.Entry).delete()
                error("Incremental configuration changed the tasks of project '$it', which observes the task graph, after it checked them. Disable incremental configuration to work around this.")
            }
            // The file of the ordinal nodes is only listed when the patched graph uses one of them
            writtenOrdinalNodes.map { it.ownerFile }.distinct().filter { it !in patched.ownerFiles }.forEach {
                workFile.relatedStateFile(Path.path(it)).delete()
            }
            val nextEntryFile = workFile.relatedStateFile(Path.path("index@$generation"))
            val patchedEntryTasks = patched.nodes.filter { it.id in patched.entryNodeIds.toSet() }.mapTo(HashSet()) { it.label }
            val entry = storedEntry.copy(
                index = patched,
                buildServiceFiles = (storedEntry.buildServiceFiles + rootBuildServiceFile).toSortedMap(),
                stringTables = stringTables,
                facts = (storedEntry.facts + facts).toSortedMap(),
                taskNames = storedEntry.taskNames + projectStates.associate { it.identityPath.asString() to records.taskNamesOf(it) },
                buildServices = storedEntry.buildServices + buildServices,
                metadataFiles = (storedEntry.metadataFiles - invalidPaths + metadata.files).toSortedMap(),
                unrestorableMetadata = (storedEntry.unrestorableMetadata - invalidPaths + metadata.unrestorable).toSortedMap(),
                observations = (storedEntry.observations - invalidPaths + observedProjects.observations().filterKeys { it in invalidPaths }).toSortedMap(),
                buildObservedProjects = (storedEntry.buildObservedProjects + observedProjects.buildTargets()).sorted().distinct(),
                systemPropertyChanges = (storedEntry.systemPropertyChanges.filterKeys { Path.path(it) !in records.configuredProjects() } + records.systemPropertyChanges.all()).toSortedMap(),
                entryOrdinals = ordinalsUpdate?.entryOrdinals?.filterKeys { it in patchedEntryTasks }.orEmpty(),
                taskKinds = ordinalsUpdate?.taskKinds ?: TaskKinds.NONE,
                projectSharedState = (storedEntry.projectSharedState - invalidPaths + sharedState.projects().filterKeys { it in invalidPaths }).toSortedMap(),
                buildSharedState = (storedEntry.buildSharedState + sharedState.build()).distinct().sorted(),
                graphObservers = (storedEntry.graphObservers - invalidPaths + sharedState.graphObservers().filter { it in invalidPaths }).sorted()
            )
            timings.mark("new entry")
            write(entry, nextEntryFile)
            timings.mark("write index")
            check(!isDebugOptionEnabled(FAIL_BEFORE_COMMIT_OPTION)) { "Incremental configuration failed before the commit, as requested." }
            val commit = {
                // A build that stops before the fingerprint is committed must not leave the new graph with the old fingerprint
                layout.fileFor(StateType.Entry).delete()
                workFile.incrementalEntryFile().moveFrom(nextEntryFile.stateFile.file)
            }
            val cleanUp = {
                deleteUnusedNodeFiles(workFile, storedEntry.index, patched)
                deleteUnusedMetadataFiles(workFile, storedEntry, entry)
            }
            // A project configured this late is not in the reused projects, so the fingerprint would miss the inputs of its stored work
            unconfigured.unexpectedlyConfiguredProjects().firstOrNull()?.let {
                layout.fileFor(StateType.Entry).delete()
                error("Incremental configuration configured project '$it' after it checked the configured projects. Disable incremental configuration to work around this.")
            }
            // Such as a task graph listener of an updated project that gets a shared build service
            sharedStateChecks.checkNow(invalidProjects)?.let {
                layout.fileFor(StateType.Entry).delete()
                error("Incremental configuration found shared state after it checked for it: $it. Disable incremental configuration to work around this.")
            }
            commit to cleanUp
        }

        val reusedProjects = rootBuild.projects.allProjects
            .filter { it.mutableModel.state.isUnconfigured }
            .mapTo(LinkedHashSet()) { it.identityPath }
        logger.lifecycle(
            "Incremental configuration: reused {} projects, updated {}, restored the metadata of {} projects, {} placeholders",
            reusedProjects.size, invalidProjects.joinToString(", ") { "'$it'" }, unconfigured.restoredProjects.size, work.placeholderPaths.size
        )
        return Outcome.Updated(finalizedGraph, reusedProjects)
    }

    private
    fun checkConfiguredProjects(unconfigured: UnconfiguredProjects): String? {
        val configured = unconfigured.unexpectedlyConfiguredProjects()
        if (configured.isEmpty()) {
            return null
        }
        val reason = unconfigured.unrestorable[configured.first()]?.let { " because its metadata cannot be restored: $it" } ?: ""
        return "project '${configured.first()}' was configured$reason"
    }

    private
    fun stringTableName(position: Int): String =
        // Named by position in the chain, so a table of an update that was not committed is replaced, never continued
        ":@strings$position"

    private
    fun deleteUnusedMetadataFiles(workFile: ConfigurationCacheStateFile, previous: IncrementalEntry, current: IncrementalEntry) {
        val currentFiles = current.metadataFiles.values.toSet() + current.buildServiceFiles.values
        (previous.metadataFiles.values + previous.buildServiceFiles.values).filter { it !in currentFiles }.forEach {
            workFile.relatedStateFile(Path.path(it)).delete()
        }
    }


    private
    fun debugOption(name: String): String? =
        rootGradle.startParameter.systemPropertiesArgs[name] ?: System.getProperty(name)

    private
    fun isDebugOptionEnabled(name: String): Boolean =
        debugOption(name)?.let { it.isEmpty() || it.toBoolean() } ?: false

    private
    val storedMetadata by lazy { StoredMetadata(rootBuild, cacheIO, isolateOwner) }

    private
    val buildServiceRecords by lazy { BuildServiceRecords(rootGradle) }

    private
    val records by lazy { BuildRecords(rootBuild) }

    private
    val sharedState
        get() = rootGradle.serviceOf<SharedStateRecords>()

    private
    val sharedStateChecks
        get() = SharedStateChecks(sharedState, isDebugOptionEnabled(IGNORE_SHARED_STATE_OPTION))

    private
    val timings = Timings()

    private
    class Timings {
        private
        val phases = mutableListOf<String>()

        private
        var last = 0L

        fun start() {
            last = System.nanoTime()
        }

        fun mark(phase: String) {
            val now = System.nanoTime()
            phases.add("$phase=${(now - last) / 1_000_000}ms")
            last = now
        }

        fun add(phase: String, start: Long) {
            addNanos(phase, System.nanoTime() - start)
        }

        fun addNanos(phase: String, nanos: Long) {
            phases.add("$phase=${nanos / 1_000_000}ms")
        }

        override fun toString() = phases.joinToString(" ")
    }

    private
    fun notPossible(reason: String): Outcome {
        logger.lifecycle("Incremental configuration: not possible because $reason")
        return Outcome.NotPossible(reason)
    }

    /**
     * After scheduling there is no way back to the full path, so anything unexpected fails the build.
     */
    private
    fun checkScheduledNodes(nodes: List<Node>, editedProjects: Set<Path>) {
        for (node in nodes) {
            check(node.owningProject?.identityPath in editedProjects) {
                "Incremental configuration scheduled '$node', which is not owned by an edited project. Disable incremental configuration to work around this."
            }
            val successors = node.allSuccessors + ((node as? TaskNode)?.lifecycleSuccessors ?: emptySet())
            for (successor in successors) {
                check(isPlaceholder(successor) || isExecutedInAnotherBuild(successor) || successor.owningProject?.identityPath in editedProjects) {
                    "Incremental configuration scheduled '$node', which depends on '$successor' outside the edited projects. Disable incremental configuration to work around this."
                }
            }
        }
    }

    private
    fun isExecutedInAnotherBuild(node: Node): Boolean =
        node is TaskInAnotherBuild && node.isExecuted && node.isSuccessful

    private
    fun isPlaceholder(node: Node): Boolean =
        node is ActionNode && node.action is TaskPlaceholder

    private
    fun placeholderPathOf(node: Node): String? =
        ((node as? ActionNode)?.action as? TaskPlaceholder)?.taskPath

    /**
     * Gives new ids to [nodes], and to each placeholder the id of the stored node of its task.
     */
    private
    fun assignNodeIds(nodes: List<Node>, firstId: Int, placeholderNodes: List<Node>, storedTaskIds: Map<String, Int>): Pair<IdForNode, Int> {
        val ids = Object2IntOpenHashMap<Node>().apply { defaultReturnValue(-1) }
        var nextId = firstId
        for (node in nodes) {
            ids.put(node, nextId++)
            if (node is LocalTaskNode) {
                ids.put(node.prepareNode, nextId++)
            }
        }
        for (node in placeholderNodes) {
            val taskPath = placeholderPathOf(node)!!
            ids.put(node, checkNotNull(storedTaskIds[taskPath]) { "Incremental configuration scheduled $node, which is not in the stored work graph." })
        }
        val idForNode: IdForNode = { node ->
            ids.getInt(node).also { require(it >= 0) { "Node id missing for node $node" } }
        }
        return idForNode to nextId
    }

    /**
     * Must-run-after and should-run-after edges to placeholders are not required, so they are not in the written nodes.
     * They become edges to the stored task, or unscheduled ordering targets when the stored graph does not have the task.
     */
    private
    fun withOrderingToPlaceholders(indexedNodes: List<IndexedNode>, nodes: List<Node>, idForNode: IdForNode, storedTaskIds: Map<String, Int>): List<IndexedNode> {
        val nodesById = nodes.associateBy(idForNode)
        return indexedNodes.map { indexed ->
            val node = nodesById[indexed.id] as? TaskNode ?: return@map indexed
            val should = node.shouldSuccessors.mapNotNull(::placeholderPathOf)
            val must = node.mustSuccessors.mapNotNull(::placeholderPathOf)
            if (should.isEmpty() && must.isEmpty()) {
                return@map indexed
            }
            val successors = indexed.successors.toMutableList()
            val unscheduled = indexed.unscheduledOrderingTargets.toMutableList()
            for ((kind, paths) in listOf(SuccessorKind.SHOULD to should, SuccessorKind.MUST to must)) {
                val ids = paths.mapNotNull { path -> storedTaskIds[path].also { if (it == null) unscheduled.add(path) } }
                successors[kind.ordinal] = (successors[kind.ordinal].asList() + ids).distinct().toIntArray()
            }
            indexed.withSuccessors(successors, unscheduled.distinct())
        }
    }

    private
    fun nodeOf(task: Task): Node =
        rootBuild.workGraph.locateTaskNode(task as TaskInternal)

    private
    fun projectStateOf(projectPath: String): ProjectState =
        rootBuild.projects.getProject(Path.path(projectPath))

    private
    fun write(entry: IncrementalEntry, file: ConfigurationCacheStateFile) {
        val encoder = cacheIO.encoderFor(file.stateType, file::outputStream)
        (encoder as Closeable).use {
            encoder.writeIncrementalEntry(entry)
        }
        debugOption(DUMP_INDEX_OPTION)?.let {
            val start = System.nanoTime()
            dumpIndex(entry, File(it))
            timings.add("of which dump", start)
        }
    }

    /**
     * Prototype aid: writes the index and the stored observations as text, to compare a patched graph with a graph stored from scratch.
     */
    private
    fun dumpIndex(entry: IncrementalEntry, file: File) {
        val index = entry.index
        val groups = WorkGraphRelink.describeGroups(index)
        file.printWriter().use { out ->
            groups.finalizerGroups.forEach { (finalizer, group) -> out.println("finalizer\t$finalizer\t$group") }
            index.nodes.forEach { node ->
                out.println("node\t${node.id}\t${node.kind}\t${node.label}\t${groups.nodeGroups.getValue(node.id)}\t${node.ownerProject.orEmpty()}\t${node.prepareNodeId}")
                node.successors.forEachIndexed { kind, ids ->
                    ids.forEach { out.println("succ\t${node.id}\t${SuccessorKind.entries[kind]}\t$it") }
                }
            }
            index.entryNodeIds.forEach { out.println("entry\t$it") }
            entry.entryOrdinals.forEach { (taskPath, ordinal) -> out.println("entryOrdinal\t$taskPath\t$ordinal") }
            entry.observations.forEach { (consumer, targets) -> targets.forEach { out.println("observes\t$consumer\t$it") } }
            entry.projectSharedState.forEach { (project, reason) -> out.println("sharedState\t$project\t$reason") }
            entry.buildSharedState.forEach { out.println("sharedState\t-\t$it") }
            entry.graphObservers.forEach { out.println("graphObserver\t$it") }
            sharedState.uses().forEach { out.println("sharedStateUse\t$it") }
        }
    }

    fun read(file: ConfigurationCacheStateFile): IncrementalEntry? {
        val start = System.nanoTime()
        return file.takeIf { it.exists }?.let {
            try {
                val decoder = cacheIO.decoderFor(file.stateType, file::inputStream)
                (decoder as Closeable).use {
                    decoder.readIncrementalEntry()
                }
            } catch (e: Exception) {
                // An entry of another prototype version has another format
                logger.info("Incremental configuration: cannot read the stored entry", e)
                null
            }
        }.also { timings.add("read index", start) }
    }

    private
    companion object {
        val logger = Logging.getLogger(IncrementalConfiguration::class.java)

        /** Prototype aid: compares the groups of every fully stored work graph with the groups [WorkGraphRelink] computes. */
        const val CHECK_RELINK_OPTION = "org.gradle.internal.isolated-projects.incremental-configuration.check-relink"

        /** Prototype aid: writes each stored index as text to the given file. */
        const val DUMP_INDEX_OPTION = "org.gradle.internal.isolated-projects.incremental-configuration.dump-index"

        /** Prototype aid for tests: fails a partial update after it wrote all its files, before it commits them. */
        const val FAIL_BEFORE_COMMIT_OPTION = "org.gradle.internal.isolated-projects.incremental-configuration.fail-before-commit"

        /** Prototype aid for measurements: shared state used by projects or by the build does not make a partial update fall back. */
        const val IGNORE_SHARED_STATE_OPTION = "org.gradle.internal.isolated-projects.incremental-configuration.ignore-shared-state"

        /** Above this share of the projects with stored work, a partial update falls back. 1.0 switches the limit off. */
        const val MAX_INVALID_SHARE_OPTION = "org.gradle.internal.isolated-projects.incremental-configuration.max-invalid-share"

        private
        const val DEFAULT_MAX_INVALID_SHARE = 0.8

        private
        const val MAX_REPORTED_DIFFERENCES = 30
    }
}


/**
 * Collects the projects whose dependency resolution metadata other projects or the build observed.
 */
@ParallelListener
internal
class ObservedProjects : ProjectComponentObservationListener {

    private
    val targets = ConcurrentHashMap.newKeySet<Path>()

    private
    val targetsByConsumer = ConcurrentHashMap<Path, MutableSet<Path>>()

    private
    val buildTargets = ConcurrentHashMap.newKeySet<String>()

    override fun projectObserved(consumingProjectPath: Path?, targetProjectPath: Path) {
        if (consumingProjectPath != targetProjectPath) {
            targets.add(targetProjectPath)
            if (consumingProjectPath != null) {
                targetsByConsumer.computeIfAbsent(consumingProjectPath) { ConcurrentHashMap.newKeySet() }.add(targetProjectPath)
            } else {
                buildTargets.add(targetProjectPath.asString())
            }
        }
    }

    fun targets(): Set<Path> = targets.toSet()

    /** The projects that the build observed, with no consuming project. */
    fun buildTargets(): List<String> = buildTargets.toList()

    fun observations(): Map<String, List<String>> =
        targetsByConsumer.entries
            .associate { (consumer, targets) -> consumer.asString() to targets.map { it.asString() }.sorted() }
            .toSortedMap()
}
