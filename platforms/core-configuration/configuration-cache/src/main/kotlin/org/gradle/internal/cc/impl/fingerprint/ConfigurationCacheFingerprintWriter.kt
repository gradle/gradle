/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.internal.cc.impl.fingerprint

import com.google.common.collect.Sets.newConcurrentHashSet
import org.gradle.api.Describable
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.internal.SettingsInternal
import org.gradle.api.internal.artifacts.ivyservice.CacheExpirationControl.Expiry
import org.gradle.api.internal.file.FileCollectionFactory
import org.gradle.api.internal.file.FileCollectionInternal
import org.gradle.api.internal.file.FileCollectionStructureVisitor
import org.gradle.api.internal.file.FileTreeInternal
import org.gradle.api.internal.file.collections.DirectoryFileTreeFactory
import org.gradle.api.internal.file.collections.FileSystemMirroringFileTree
import org.gradle.api.internal.project.ProjectIdentity
import org.gradle.api.internal.project.ProjectState
import org.gradle.api.internal.properties.GradlePropertyScope
import org.gradle.api.internal.provider.ValueSourceProviderFactory
import org.gradle.api.internal.provider.sources.EnvironmentVariableValueSource
import org.gradle.api.internal.provider.sources.EnvironmentVariablesPrefixedByValueSource
import org.gradle.api.internal.provider.sources.FileContentValueSource
import org.gradle.api.internal.provider.sources.SystemPropertiesPrefixedByValueSource
import org.gradle.api.internal.provider.sources.SystemPropertyValueSource
import org.gradle.api.internal.provider.sources.process.ProcessOutputValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.api.tasks.util.PatternSet
import org.gradle.groovy.scripts.ScriptSource
import org.gradle.initialization.buildsrc.BuildSrcDetector
import org.gradle.internal.build.BuildStateRegistry
import org.gradle.internal.buildoption.FeatureFlag
import org.gradle.internal.cc.base.logger
import org.gradle.internal.cc.impl.InputTrackingState
import org.gradle.internal.cc.impl.Workarounds
import org.gradle.internal.cc.impl.fingerprint.ConfigurationCacheFingerprint.InputFile
import org.gradle.internal.cc.impl.fingerprint.ConfigurationCacheFingerprint.InputFileSystemEntry
import org.gradle.internal.cc.impl.fingerprint.ConfigurationCacheFingerprint.ValueSource
import org.gradle.internal.cc.impl.incremental.SystemPropertyChanges
import org.gradle.internal.concurrent.CompositeStoppable
import org.gradle.internal.configuration.problems.DocumentationSection
import org.gradle.internal.configuration.problems.PropertyProblem
import org.gradle.internal.configuration.problems.PropertyTrace
import org.gradle.internal.configuration.problems.StructuredMessage
import org.gradle.internal.configuration.problems.StructuredMessageBuilder
import org.gradle.internal.execution.InputVisitor
import org.gradle.internal.execution.InputVisitor.InputFileValueSupplier
import org.gradle.internal.execution.UnitOfWork
import org.gradle.internal.execution.WorkExecutionTracker
import org.gradle.internal.extensions.core.fileSystemEntryType
import org.gradle.internal.extensions.core.uri
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.hash.HashCode
import org.gradle.internal.properties.InputBehavior
import org.gradle.internal.serialize.graph.CloseableWriteContext
import org.gradle.util.Path
import java.io.File
import java.io.PrintWriter
import java.net.URI
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * This class handles various events during the build and records build configuration inputs accordingly.
 *
 * It doesn't listen to events directly, instead it delegates to [ConfigurationCacheFingerprintEventHandler].
 * If you want to add another event, add it to that class.
 */
@Suppress("LargeClass")
internal
class ConfigurationCacheFingerprintWriter(
    private val host: Host,
    buildScopedContext: CloseableWriteContext,
    projectScopedContext: CloseableWriteContext,
    private val fileCollectionFactory: FileCollectionFactory,
    private val directoryFileTreeFactory: DirectoryFileTreeFactory,
    private val workExecutionTracker: WorkExecutionTracker,
    private val inputTrackingState: InputTrackingState,
    private val buildStateRegistry: BuildStateRegistry,
) {

    interface Host {
        val isEncrypted: Boolean
        val encryptionKeyHashCode: HashCode
        val isFineGrainedPropertyTracking: Boolean
        val startParameterProperties: Map<String, Any?>
        val gradleUserHomeDir: File
        val allInitScripts: List<File>
        val buildStartTime: Long
        val cacheIntermediateModels: Boolean
        val modelAsProjectDependency: Boolean
        val ignoreInputsDuringConfigurationCacheStore: Boolean
        val instrumentationAgentUsed: Boolean
        val ignoredFileSystemCheckInputs: String?
        val isIncrementalConfiguration: Boolean
        val fingerprintDumpFile: File?
        fun fingerprintOf(fileCollection: FileCollectionInternal): HashCode
        fun hashCodeOfIsolated(value: Any): HashCode?
        val systemPropertyChanges: SystemPropertyChanges
        fun hashCodeOf(file: File): HashCode
        fun hashCodeOfDirectoryChildrenNames(file: File): HashCode
        fun displayNameOf(file: File): String
        fun reportProblem(name: String, exception: Throwable? = null, documentationSection: DocumentationSection? = null, message: StructuredMessageBuilder)
        fun reportInput(input: PropertyProblem)
        fun location(consumer: String?): PropertyTrace
    }

    private
    val dump = host.fingerprintDumpFile?.let { PrintWriter(it.bufferedWriter()) }

    private
    val buildScopedWriter = ScopedFingerprintWriter<ConfigurationCacheFingerprint>(buildScopedContext, dump?.let { d -> { d.println("build\t" + describe(it) + "\t" + describeKey(it)) } })

    private
    val buildScopedSink = BuildScopedSink(host, ::writeBuildScoped)

    private
    val projectScopedWriter = ScopedFingerprintWriter<ProjectSpecificFingerprint>(projectScopedContext, dump?.let { d -> { d.println("project\t" + describe(it)) } })

    private
    fun describe(fingerprint: Any): String =
        fingerprint.javaClass.name.substringAfterLast('.') + "\t" + fingerprint.toString().replace('\n', ' ').take(400)

    private
    fun describeKey(fingerprint: ConfigurationCacheFingerprint): String = when (fingerprint) {
        is ValueSource -> fingerprint.obtainedValue.let { "${it.valueSourceType.name} ${deduplicationKeyOf(fingerprint)}" }
        is ConfigurationCacheFingerprint.WorkInputs -> (deduplicationKeyOf(fingerprint) ?: filteredWorkInputsKeyOf(fingerprint)).toString()
        else -> ""
    }.replace('\n', ' ').take(400)

    private
    val sinksForProject = ConcurrentHashMap<Path, ProjectScopedSink>()

    private
    val projectForThread = ThreadLocal<ProjectScopedSink>()

    private
    val projectDependencies = newConcurrentHashSet<ProjectSpecificFingerprint>()

    /**
     * Inputs that may be written more than once to the build-scoped fingerprint, as a partial update copies the previous one.
     */
    private
    val writtenBuildScopedInputs = newConcurrentHashSet<Any>()

    private
    val writtenProjectScopedInputs = newConcurrentHashSet<Any>()

    private
    val projectInputCounts = ConcurrentHashMap<String, AtomicInteger>()

    private
    val undeclaredSystemProperties = newConcurrentHashSet<String>()

    private
    val systemPropertiesPrefixedBy = newConcurrentHashSet<String>()

    private
    val undeclaredEnvironmentVariables = newConcurrentHashSet<String>()

    private
    val environmentVariablesPrefixedBy = newConcurrentHashSet<String>()

    private
    val reportedFiles = newConcurrentHashSet<File>()

    private
    val reportedDirectories = newConcurrentHashSet<File>()

    private
    val reportedFileSystemEntries = newConcurrentHashSet<File>()

    private
    val reportedValueSources = newConcurrentHashSet<String>()

    private
    var closestChangingValue: ConfigurationCacheFingerprint.ChangingDependencyResolutionValue? = null

    private
    val propertyTracking: PropertyTracking

    // set to null, once the snapshot has been written, if ever
    private
    val startParameterProjectProperties: AtomicReference<Map<String, Any?>?>

    init {
        val isFineGrainedPropertyTracking = host.isFineGrainedPropertyTracking
        propertyTracking = when {
            isFineGrainedPropertyTracking -> FineGrainedPropertyTracking()
            else -> {
                logger.info("Configuration Cache fine-grained property tracking is disabled.")
                NoPropertyTracking
            }
        }
        buildScopedSink.initScripts(host.allInitScripts)
        buildScopedSink.write(
            ConfigurationCacheFingerprint.GradleEnvironment(
                host.gradleUserHomeDir,
                jvmFingerprint(),
                host.ignoreInputsDuringConfigurationCacheStore,
                host.instrumentationAgentUsed,
                host.ignoredFileSystemCheckInputs
            )
        )

        // defensive copy, since the original state is mutable
        val startParameterPropertiesSnapshot = host.startParameterProperties.toMap()
        startParameterProjectProperties = if (isFineGrainedPropertyTracking) {
            AtomicReference(startParameterPropertiesSnapshot)
        } else {
            addStartParameterProjectPropertiesToFingerprint(startParameterPropertiesSnapshot)
            AtomicReference(null)
        }
    }

    private
    sealed interface PropertyTracking {

        fun shouldTrackPropertyAccess(propertyScope: GradlePropertyScope, propertyName: String): Boolean

        fun shouldTrackPropertiesByPrefix(propertyScope: GradlePropertyScope, prefix: String): Boolean
    }

    private
    object NoPropertyTracking : PropertyTracking {
        override fun shouldTrackPropertyAccess(propertyScope: GradlePropertyScope, propertyName: String): Boolean =
            false

        override fun shouldTrackPropertiesByPrefix(propertyScope: GradlePropertyScope, prefix: String): Boolean =
            false
    }

    private
    class FineGrainedPropertyTracking : PropertyTracking {

        private
        val gradleProperties = ConcurrentHashMap<GradlePropertyScope, MutableSet<String>>()

        private
        val gradlePropertiesByPrefix = ConcurrentHashMap<GradlePropertyScope, MutableSet<String>>()

        override fun shouldTrackPropertyAccess(propertyScope: GradlePropertyScope, propertyName: String): Boolean =
            (shouldTrackGradlePropertyInput(gradleProperties, propertyScope, propertyName)
                && !Workarounds.isIgnoredStartParameterProperty(propertyName))

        override fun shouldTrackPropertiesByPrefix(propertyScope: GradlePropertyScope, prefix: String): Boolean =
            shouldTrackGradlePropertyInput(gradlePropertiesByPrefix, propertyScope, prefix)

        private
        fun shouldTrackGradlePropertyInput(
            keysPerScope: ConcurrentHashMap<GradlePropertyScope, MutableSet<String>>,
            propertyScope: GradlePropertyScope,
            propertyKey: String
        ): Boolean = keysPerScope
            .computeIfAbsent(propertyScope) { newConcurrentHashSet() }
            .add(propertyKey)
    }

    /**
     * Stops all writers.
     *
     * **MUST ALWAYS BE CALLED**
     */
    fun close() {
        synchronized(this) {
            captureBuildSrcPresence()
            closestChangingValue?.let {
                buildScopedSink.write(it)
            }
        }
        if (projectInputCounts.isNotEmpty()) {
            logger.info("Incremental configuration: inputs read in project scope {}", projectInputCounts.toSortedMap())
        }
        CompositeStoppable.stoppable(buildScopedWriter, projectScopedWriter, dump).stop()
        if (host.isIncrementalConfiguration) {
            val counts = buildScopedWriter.writeCounts
            logger.info("Incremental configuration: wrote {} build-scoped inputs {}", counts.values.sum(), counts)
            if (valueSourcesWithoutKey.isNotEmpty()) {
                logger.info("Incremental configuration: value sources that cannot be deduplicated {}", valueSourcesWithoutKey.toSortedMap())
            }
        }
    }

    private
    fun captureBuildSrcPresence() {
        buildStateRegistry.visitBuilds { buildState ->
            val candidateBuildSrc = File(buildState.buildRootDir, SettingsInternal.BUILD_SRC)
            val valid = BuildSrcDetector.isValidBuildSrcBuild(candidateBuildSrc)
            if (!valid) {
                buildScopedSink.write(ConfigurationCacheFingerprint.MissingBuildSrcDir(candidateBuildSrc))
            }
        }
    }

    private
    fun addStartParameterProjectPropertiesToFingerprint(startParameterPropertiesSnapshot: Map<String, Any?>) {
        buildScopedSink.write(ConfigurationCacheFingerprint.StartParameterProjectProperties(startParameterPropertiesSnapshot))
    }

    fun scriptSourceObserved(scriptSource: ScriptSource) {
        if (isInputTrackingDisabled()) {
            return
        }

        scriptSource.uri?.takeIf { it.isHttp }?.let { uri ->
            sink().captureRemoteScript(uri)
        }
    }

    /**
     * Returns `true` if [scheme][URI.scheme] starts with `http`.
     */
    private
    val URI.isHttp: Boolean
        get() = scheme.startsWith("http")

    fun onDynamicVersionSelection(requested: ModuleComponentSelector, expiry: Expiry) {
        val expireAt = host.buildStartTime + expiry.keepFor.toMillis()
        onChangingValue(ConfigurationCacheFingerprint.DynamicDependencyVersion(requested.displayName, expireAt))
    }

    fun onChangingModuleResolve(moduleId: ModuleComponentIdentifier, expiry: Expiry) {
        val expireAt = host.buildStartTime + expiry.keepFor.toMillis()
        onChangingValue(ConfigurationCacheFingerprint.ChangingModule(moduleId.displayName, expireAt))
    }

    private
    fun onChangingValue(changingValue: ConfigurationCacheFingerprint.ChangingDependencyResolutionValue) {
        synchronized(this) {
            if (closestChangingValue == null || closestChangingValue!!.expireAt > changingValue.expireAt) {
                closestChangingValue = changingValue
            }
        }
    }

    private
    fun isInputTrackingDisabled() = !inputTrackingState.isEnabledForCurrentThread()

    private
    fun isExecutingWork() = workExecutionTracker.isExecutingTaskOrTransformAction

    fun fileObserved(file: File) {
        if (isInputTrackingDisabled()) {
            return
        }
        // Ignore consumer for now, only used by Gradle internals and so shouldn't appear in the report.
        captureFile(file)
    }

    fun directoryChildrenObserved(file: File) {
        if (isInputTrackingDisabled()) {
            return
        }
        sink().captureDirectoryChildren(file)
    }

    fun directoryChildrenObserved(directory: File, consumer: String?) {
        if (isInputTrackingDisabled() || isExecutingWork()) {
            return
        }
        sink().captureDirectoryChildren(directory)
        reportUniqueDirectoryChildrenInput(directory, consumer)
    }

    fun fileSystemEntryObserved(file: File, consumer: String?) {
        if (isInputTrackingDisabled() || isExecutingWork()) {
            return
        }
        sink().captureFileSystemEntry(file)
        reportUniqueFileSystemEntryInput(file, consumer)
    }

    fun systemPropertyChanged(key: Any, value: Any?, consumer: String?) {
        sink().systemPropertyChanged(key, value, locationFor(consumer))
    }

    fun systemPropertyRemoved(key: Any) {
        sink().systemPropertyRemoved(key)
    }

    fun systemPropertiesCleared() {
        sink().systemPropertiesCleared()
    }

    fun systemPropertyRead(key: String, value: Any?, consumer: String?) {
        if (isInputTrackingDisabled()) {
            return
        }
        addSystemPropertyToFingerprint(key, value, consumer)
    }

    fun startParameterProjectPropertiesObserved() {
        startParameterProjectProperties.getAndSet(null)?.let {
            addStartParameterProjectPropertiesToFingerprint(it)
        }
    }

    private
    fun addSystemPropertyToFingerprint(key: String, value: Any?, consumer: String? = null) {
        sink().systemPropertyRead(key, value)
        reportUniqueSystemPropertyInput(key, consumer)
    }

    fun envVariableRead(key: String, value: String?, consumer: String?) {
        if (isInputTrackingDisabled()) {
            return
        }
        addEnvVariableToFingerprint(key, value, consumer)
    }

    private
    fun addEnvVariableToFingerprint(key: String, value: String?, consumer: String? = null) {
        sink().envVariableRead(key, value)
        reportUniqueEnvironmentVariableInput(key, consumer)
    }

    fun fileOpened(file: File, consumer: String?) {
        if (isInputTrackingDisabled() || isExecutingWork()) {
            // Ignore files that are read as part of the task actions. These should really be task
            // inputs. Otherwise, we risk fingerprinting files such as
            // - temporary files that will be gone at the end of the build.
            // - files in the output directory, for incremental tasks or tasks that remove stale outputs
            return
        }
        captureFile(file)
        reportUniqueFileInput(file, consumer)
    }

    fun fileCollectionObserved(fileCollection: FileCollectionInternal) {
        if (isInputTrackingDisabled() || isExecutingWork()) {
            // See #fileOpened() above
            return
        }
        captureWorkInputs(host.location(null).toString()) { it(fileCollection) }
    }

    fun systemPropertiesPrefixedBy(prefix: String, snapshot: Map<String, String?>) {
        if (isInputTrackingDisabled()) {
            return
        }
        addSystemPropertiesPrefixedByToFingerprint(prefix, snapshot)
    }

    fun systemProperty(name: String, value: String?) {
        systemPropertyRead(name, value, null)
    }

    private
    fun addSystemPropertiesPrefixedByToFingerprint(prefix: String, snapshot: Map<String, String?>) {
        buildScopedSink.write(ConfigurationCacheFingerprint.SystemPropertiesPrefixedBy(prefix, snapshot))
    }

    fun envVariablesPrefixedBy(prefix: String, snapshot: Map<String, String?>) {
        if (isInputTrackingDisabled()) {
            return
        }
        addEnvVariablesPrefixedByToFingerprint(prefix, snapshot)
    }

    fun envVariable(name: String, value: String?) {
        envVariableRead(name, value, null)
    }

    private
    fun addEnvVariablesPrefixedByToFingerprint(prefix: String, snapshot: Map<String, String?>) {
        buildScopedSink.write(ConfigurationCacheFingerprint.EnvironmentVariablesPrefixedBy(prefix, snapshot))
    }

    fun <T : Any, P : ValueSourceParameters> valueObtained(
        obtainedValue: ValueSourceProviderFactory.ValueListener.ObtainedValue<T, P>,
        source: org.gradle.api.provider.ValueSource<T, P>
    ) {
        obtainedValue.value.failure.ifPresent { exception: Throwable ->
            host.reportProblem("Value source computation failed", exception) {
                text("failed to compute value with custom source ")
                reference(obtainedValue.valueSourceType)
                source.displayNameIfAvailable?.let {
                    text(" ($it)")
                }
                text(" with ")
                text(exception.toString())
            }
        }

        // TODO(https://github.com/gradle/gradle/issues/22494) ValueSources become part of the fingerprint even if they are only obtained
        //  inside other value sources. This is not really necessary for the correctness and causes excessive cache invalidation.
        when (val parameters = obtainedValue.valueSourceParameters) {
            is FileContentValueSource.Parameters -> {
                parameters.file.orNull?.asFile?.let { file ->
                    // TODO - consider the potential race condition in computing the hash code here
                    captureFile(file)
                    reportUniqueFileInput(file)
                }
            }

            is SystemPropertyValueSource.Parameters -> {
                addSystemPropertyToFingerprint(parameters.propertyName.get(), obtainedValue.value.get())
            }

            is SystemPropertiesPrefixedByValueSource.Parameters -> {
                val prefix = parameters.prefix.get()
                addSystemPropertiesPrefixedByToFingerprint(
                    prefix,
                    obtainedValue.value.get()?.uncheckedCast()
                        ?: emptyMap()
                )
                reportUniqueSystemPropertiesPrefixedByInput(prefix)
            }

            is EnvironmentVariableValueSource.Parameters -> {
                addEnvVariableToFingerprint(
                    parameters.variableName.get(),
                    obtainedValue.value.get() as? String
                )
            }

            is EnvironmentVariablesPrefixedByValueSource.Parameters -> {
                val prefix = parameters.prefix.get()
                addEnvVariablesPrefixedByToFingerprint(
                    prefix,
                    obtainedValue.value.get()?.uncheckedCast()
                        ?: emptyMap()
                )
                reportUniqueEnvironmentVariablesPrefixedByInput(prefix)
            }

            is ProcessOutputValueSource.Parameters -> {
                sink().write(ValueSource(obtainedValue.uncheckedCast()))
                reportExternalProcessOutputRead(ProcessOutputValueSource.Parameters.getExecutable(parameters))
            }

            else -> {
                // Custom ValueSource implementations may fail to serialize here.
                // Writing with explicit trace helps to avoid attributing these failures to "Gradle runtime".
                // TODO(mlopatkin): can we do even better and pinpoint the exact stacktrace in case of failure?
                val trace = locationFor(null)
                sink().write(ValueSource(obtainedValue.uncheckedCast()), trace)
                reportUniqueValueSourceInput(
                    trace,
                    displayName = source.displayNameIfAvailable,
                    typeName = obtainedValue.valueSourceType.simpleName
                )
            }
        }
    }

    private
    val org.gradle.api.provider.ValueSource<*, *>.displayNameIfAvailable: String?
        get() = when (this) {
            is Describable -> displayName
            else -> null
        }

    fun onScriptClassLoaded(source: ScriptSource) {
        source.resource.file?.let {
            captureFile(it)
        }
    }

    fun onExecute(work: UnitOfWork, relevantBehaviors: EnumSet<InputBehavior>) {
        captureWorkInputs(work, relevantBehaviors)
    }

    private
    fun captureFile(file: File) {
        sink().captureFile(file)
    }

    private
    fun captureWorkInputs(work: UnitOfWork, relevantInputBehaviors: EnumSet<InputBehavior>) {
        captureWorkInputs(work.displayName) { visitStructure ->
            work.visitMutableInputs(object : InputVisitor {
                override fun visitInputFileProperty(propertyName: String, behavior: InputBehavior, value: InputFileValueSupplier) {
                    if (relevantInputBehaviors.contains(behavior)) {
                        visitStructure(value.files as FileCollectionInternal)
                    }
                }
            })
        }
    }

    private
    inline fun captureWorkInputs(workDisplayName: String, content: ((FileCollectionInternal) -> Unit) -> Unit) {
        val fileSystemInputs = simplify(content)
        sink().write(
            ConfigurationCacheFingerprint.WorkInputs(
                workDisplayName,
                fileSystemInputs,
                host.fingerprintOf(fileSystemInputs)
            )
        )
    }

    private
    inline fun simplify(content: ((FileCollectionInternal) -> Unit) -> Unit): FileCollectionInternal {
        val simplifyingVisitor = SimplifyingFileCollectionStructureVisitor(directoryFileTreeFactory, fileCollectionFactory)
        content {
            it.visitStructure(simplifyingVisitor)
        }
        return simplifyingVisitor.simplify()
    }

    fun <T> runCollectingFingerprintForProject(project: ProjectIdentity, keepAlive: Boolean, action: () -> T): T {
        val previous = projectForThread.get()
        val projectSink = sinksForProject.computeIfAbsent(project.buildTreePath) {
            ProjectScopedSink(host, project, ::writeProjectScoped, privateInputsOf(project), ::writeBuildScoped)
        }
        projectForThread.set(projectSink)
        try {
            return action()
        } finally {
            if (!keepAlive) {
                sinksForProject.remove(project.buildTreePath)
            }
            projectForThread.set(previous)
        }
    }

    /** The identity path of the project whose inputs the current thread collects. */
    fun currentProject(): Path? =
        projectForThread.get()?.projectIdentityPath

    fun projectObserved(consumingProjectPath: Path?, targetProjectPath: Path) {
        if (consumingProjectPath != null) {
            onProjectDependency(consumingProjectPath, targetProjectPath)
        }
    }

    fun onProjectReference(referrer: ProjectIdentity, target: ProjectIdentity) {
        if (referrer == target)
            return

        if (host.cacheIntermediateModels) {
            val dependency = ProjectSpecificFingerprint.CoupledProjects(referrer.buildTreePath, target.buildTreePath)
            if (projectDependencies.add(dependency)) {
                writeProjectScoped(dependency)
            }
        }
    }

    fun onToolingModelDependency(consumer: ProjectState, target: ProjectState) {
        if (host.modelAsProjectDependency) {
            onProjectDependency(consumer.identityPath, target.identityPath)
        }
    }

    private
    fun onProjectDependency(consumerPath: Path, targetPath: Path) {
        if (host.cacheIntermediateModels) {
            val dependency = ProjectSpecificFingerprint.ProjectDependency(consumerPath, targetPath)
            if (projectDependencies.add(dependency)) {
                writeProjectScoped(dependency)
            }
        }
    }

    fun flagRead(flag: FeatureFlag) {
        flag.systemPropertyName?.let { propertyName ->
            sink().systemPropertyRead(propertyName, System.getProperty(propertyName))
        }
    }

    fun append(fingerprint: ProjectSpecificFingerprint) {
        // TODO - should add to report as an input
        writeProjectScoped(fingerprint)
    }

    /**
     * A partial update copies the inputs of the reused projects after the inputs of this build, which also records
     * the build files and identities of all projects again, so without deduplication the fingerprint grows with every update.
     */
    private
    fun writeProjectScoped(fingerprint: ProjectSpecificFingerprint, trace: PropertyTrace? = null) {
        val key = when {
            !host.isIncrementalConfiguration -> null
            fingerprint is ProjectSpecificFingerprint.ProjectFingerprint -> deduplicationKeyOf(fingerprint.value)?.let { fingerprint.projectIdentityPath to it }
            else -> fingerprint
        }
        if (key == null || writtenProjectScopedInputs.add(key)) {
            projectScopedWriter.write(fingerprint, trace)
        }
    }

    /**
     * Writes an input of the previous entry that a partial update copies, after all inputs of this build.
     * A system property that this build changes keeps only the changes of this build, so the last value of this build is the one a hit sets.
     */
    fun appendBuildScoped(fingerprint: ConfigurationCacheFingerprint) {
        val systemPropertyKey = systemPropertyKeyOf(fingerprint)
        val filteredWorkInputsKey = filteredWorkInputsKeyOf(fingerprint)
        when {
            systemPropertyKey != null -> if (systemPropertyKey !in systemPropertiesChangedByThisBuild) buildScopedWriter.write(fingerprint, null)
            filteredWorkInputsKey != null -> if (!isCopyOfFilteredWorkInputsOfThisBuild(filteredWorkInputsKey)) buildScopedWriter.write(fingerprint, null)
            else -> writeBuildScoped(fingerprint, null)
        }
    }

    private
    fun writeBuildScoped(fingerprint: ConfigurationCacheFingerprint, trace: PropertyTrace?) {
        systemPropertyKeyOf(fingerprint)?.let {
            // The check of a change sets the property, so every change of this build is kept, in order
            systemPropertiesChangedByThisBuild.add(it)
            buildScopedWriter.write(fingerprint, trace)
            return
        }
        filteredWorkInputsKeyOf(fingerprint)?.let {
            filteredWorkInputsOfThisBuild.merge(it, 1, Int::plus)
        }
        val key = deduplicationKeyOf(fingerprint)
        if (key == null || writtenBuildScopedInputs.add(key)) {
            buildScopedWriter.write(fingerprint, trace)
        }
    }

    private
    val filteredWorkInputsOfThisBuild = ConcurrentHashMap<FilteredWorkInputsKey, Int>()

    private
    data class FilteredWorkInputsKey(val workDisplayName: String, val fingerprint: HashCode)

    /**
     * A tree filtered with a spec has no equality, so two such inputs of one build are never merged: they may select different files later.
     * The work of a filtered tree runs again in every partial update, such as the compile tasks of build logic.
     * So a copied input is dropped against one input of this build with the same work name and file fingerprint, one for one.
     */
    private
    fun filteredWorkInputsKeyOf(fingerprint: ConfigurationCacheFingerprint): FilteredWorkInputsKey? = when {
        !host.isIncrementalConfiguration || fingerprint !is ConfigurationCacheFingerprint.WorkInputs -> null
        structureOf(fingerprint.fileSystemInputs) != null -> null
        else -> FilteredWorkInputsKey(fingerprint.workDisplayName, fingerprint.fileSystemInputsFingerprint)
    }

    private
    fun isCopyOfFilteredWorkInputsOfThisBuild(key: FilteredWorkInputsKey): Boolean {
        var isCopy = false
        filteredWorkInputsOfThisBuild.computeIfPresent(key) { _, count ->
            isCopy = true
            if (count == 1) null else count - 1
        }
        return isCopy
    }

    private
    val systemPropertiesChangedByThisBuild = newConcurrentHashSet<Any>()

    private
    fun systemPropertyKeyOf(fingerprint: ConfigurationCacheFingerprint): Any? = when (fingerprint) {
        is ConfigurationCacheFingerprint.SystemPropertyChanged -> fingerprint.key
        is ConfigurationCacheFingerprint.SystemPropertyRemoved -> fingerprint.key
        else -> null
    }

    /**
     * A partial update copies the build-scoped inputs of the previous entry after the inputs of this build,
     * so an input that this build read again would be written twice, and checked twice on every hit.
     * Inputs with equal keys give the same check result, see [valueSourceKeyOf] for value sources.
     */
    private
    fun deduplicationKeyOf(fingerprint: ConfigurationCacheFingerprint): Any? = when {
        !host.isIncrementalConfiguration -> null
        isOrderIndependent(fingerprint) -> fingerprint
        else -> when (fingerprint) {
            is ConfigurationCacheFingerprint.GradleEnvironment, is ConfigurationCacheFingerprint.InitScripts,
            is ConfigurationCacheFingerprint.MissingBuildSrcDir, is ConfigurationCacheFingerprint.StartParameterProjectProperties,
            is ConfigurationCacheFingerprint.GradleProperty, is ConfigurationCacheFingerprint.GradlePropertiesPrefixedBy,
            is ConfigurationCacheFingerprint.SystemPropertiesPrefixedBy, is ConfigurationCacheFingerprint.EnvironmentVariablesPrefixedBy -> fingerprint

            // The check fingerprints the same files again, so inputs with the same files and the same fingerprint give the same check
            is ConfigurationCacheFingerprint.WorkInputs -> structureOf(fingerprint.fileSystemInputs)?.let {
                WorkInputsKey(fingerprint.workDisplayName, it, fingerprint.fileSystemInputsFingerprint)
            }
            is ValueSource -> valueSourceKeyOf(fingerprint.obtainedValue)
            else -> null
        }
    }

    /** Values that inherit `equals` from `Object` would never match the value of another read. */
    private
    fun hasValueEquality(value: Any?): Boolean =
        value == null || !value.javaClass.isArray && value.javaClass.getMethod("equals", Any::class.java).declaringClass != Any::class.java

    private
    val valueSourcesWithoutKey = ConcurrentHashMap<String, Int>()

    private
    data class WorkInputsKey(val workDisplayName: String, val structure: List<Any>, val fingerprint: HashCode)

    /** The files and file trees of [fileCollection], or `null` when a tree filters with a spec, which has no equality. */
    private
    fun structureOf(fileCollection: FileCollectionInternal): List<Any>? {
        val structure = mutableListOf<Any>()
        var hasSpecs = false
        fileCollection.visitStructure(object : FileCollectionStructureVisitor {
            override fun visitCollection(source: FileCollectionInternal.Source, contents: Iterable<File>) {
                structure.add(contents.toList())
            }

            override fun visitFileTree(root: File, patterns: PatternSet, fileTree: FileTreeInternal) {
                hasSpecs = hasSpecs || patterns.includeSpecs.isNotEmpty() || patterns.excludeSpecs.isNotEmpty()
                structure.add(listOf(root, patterns.includes.toSet(), patterns.excludes.toSet(), patterns.isCaseSensitive))
            }

            override fun visitFileTreeBackedByFile(file: File, fileTree: FileTreeInternal, sourceTree: FileSystemMirroringFileTree) {
                structure.add(file)
            }
        })
        return structure.takeUnless { hasSpecs }
    }

    /**
     * The checker creates the value source again from its type and parameters and compares the stored value with `equals`.
     * Two inputs with the same type, the same isolated parameters and equal stored values give the same check, so one of them is enough.
     */
    private
    fun valueSourceKeyOf(obtainedValue: ObtainedValue): Any? {
        val value = obtainedValue.value
        if (!value.isSuccessful) {
            return null
        }
        if (!hasValueEquality(value.get())) {
            valueSourcesWithoutKey.merge("${obtainedValue.valueSourceType.name} (value)", 1, Int::plus)
            return null
        }
        // Value sources without parameters have none at runtime
        val parameters: Any? = obtainedValue.valueSourceParameters
        val parametersHash = parameters?.let {
            host.hashCodeOfIsolated(it) ?: return null.also { valueSourcesWithoutKey.merge("${obtainedValue.valueSourceType.name} (parameters)", 1, Int::plus) }
        }
        return ValueSourceKey(obtainedValue.valueSourceType, obtainedValue.valueSourceParametersType, parametersHash, value.get())
    }

    private
    data class ValueSourceKey(val type: Class<*>, val parametersType: Class<*>?, val parametersHash: HashCode?, val value: Any?)

    private
    fun isOrderIndependent(fingerprint: ConfigurationCacheFingerprint) = when (fingerprint) {
        is InputFile, is ConfigurationCacheFingerprint.DirectoryChildren, is InputFileSystemEntry,
        is ConfigurationCacheFingerprint.UndeclaredSystemProperty, is ConfigurationCacheFingerprint.UndeclaredEnvironmentVariable,
        is ConfigurationCacheFingerprint.RemoteScript -> true

        else -> false
    }

    /**
     * With incremental configuration, an input of a project stays project-scoped only if no other project can observe it:
     * the project's build script, or a file inside the directory of a project without child projects.
     * Other projects can still observe a value through shared memory, for example a build service, so everything else is build-scoped.
     */
    private
    inner class PrivateInputs(project: ProjectIdentity) {
        private
        val descriptor = buildStateRegistry.getBuild(project.buildPath).projects.getProject(project.projectPath).descriptor

        private
        val directory = if (descriptor.children.isEmpty()) descriptor.projectDir.absoluteFile.toPath() else null

        fun isPrivate(value: ConfigurationCacheFingerprint): Boolean {
            val files = when (value) {
                is InputFile -> listOf(value.file)
                is ConfigurationCacheFingerprint.DirectoryChildren -> listOf(value.file)
                is InputFileSystemEntry -> listOf(value.file)
                is ConfigurationCacheFingerprint.WorkInputs -> rootsOf(value.fileSystemInputs)
                else -> emptyList()
            }
            val isPrivate = files.isNotEmpty() && files.all(::isPrivateFile)
            projectInputCounts.computeIfAbsent("${value.javaClass.simpleName} ${if (isPrivate) "private" else "build-scoped"}") {
                AtomicInteger()
            }.incrementAndGet()
            return isPrivate
        }

        private
        fun isPrivateFile(file: File): Boolean =
            file.absoluteFile == descriptor.buildFile.absoluteFile || directory?.let { file.absoluteFile.toPath().startsWith(it) } == true
    }

    private
    fun rootsOf(fileCollection: FileCollectionInternal): List<File> {
        val roots = mutableListOf<File>()
        fileCollection.visitStructure(object : FileCollectionStructureVisitor {
            override fun visitCollection(source: FileCollectionInternal.Source, contents: Iterable<File>) {
                roots.addAll(contents)
            }

            override fun visitFileTree(root: File, patterns: PatternSet, fileTree: FileTreeInternal) {
                roots.add(root)
            }

            override fun visitFileTreeBackedByFile(file: File, fileTree: FileTreeInternal, sourceTree: FileSystemMirroringFileTree) {
                roots.add(file)
            }
        })
        return roots
    }

    private
    fun privateInputsOf(project: ProjectIdentity): PrivateInputs? =
        if (host.isIncrementalConfiguration) PrivateInputs(project) else null

    private
    fun sink(): Sink = projectForThread.get() ?: buildScopedSink

    /**
     * Transform the collection into a sequence of files or directory trees and remove dynamic behaviour
     */
    private
    class SimplifyingFileCollectionStructureVisitor(
        private
        val directoryFileTreeFactory: DirectoryFileTreeFactory,
        private
        val fileCollectionFactory: FileCollectionFactory
    ) : FileCollectionStructureVisitor {
        private
        val elements = mutableListOf<Any>()

        override fun visitCollection(source: FileCollectionInternal.Source, contents: Iterable<File>) {
            elements.addAll(contents)
        }

        override fun visitFileTree(root: File, patterns: PatternSet, fileTree: FileTreeInternal) {
            elements.add(directoryFileTreeFactory.create(root, patterns))
        }

        override fun visitFileTreeBackedByFile(file: File, fileTree: FileTreeInternal, sourceTree: FileSystemMirroringFileTree) {
            elements.add(file)
        }

        fun simplify(): FileCollectionInternal = fileCollectionFactory.resolving(elements)
    }

    private
    fun reportUniqueValueSourceInput(trace: PropertyTrace, displayName: String?, typeName: String) {
        // We assume different types won't ever produce identical display names
        if (reportedValueSources.add(displayName ?: typeName)) {
            reportValueSourceInput(trace, displayName, typeName)
        }
    }

    private
    fun reportValueSourceInput(trace: PropertyTrace, displayName: String?, typeName: String) {
        reportInput("Value from custom source read", trace, documentationSection = null) {
            text("value from custom source ")
            reference(typeName)
            displayName?.let {
                text(", ")
                text(it)
            }
        }
    }

    private
    fun reportUniqueFileInput(file: File, consumer: String? = null) {
        if (reportedFiles.add(file)) {
            reportFileInput(file, consumer)
        }
    }

    private
    fun reportUniqueDirectoryChildrenInput(directory: File, consumer: String?) {
        if (reportedDirectories.add(directory)) {
            reportDirectoryContentInput(directory, consumer)
        }
    }

    private
    fun reportUniqueFileSystemEntryInput(file: File, consumer: String?) {
        if (reportedFileSystemEntries.add(file)) {
            reportFileSystemEntryInput(file, consumer)
        }
    }

    private
    fun reportFileInput(file: File, consumer: String?) {
        reportInput("File read", consumer, null) {
            text("file ")
            reference(host.displayNameOf(file))
        }
    }

    private
    fun reportDirectoryContentInput(directory: File, consumer: String?) {
        reportInput("Directory content read", consumer, null) {
            text("directory content ")
            reference(host.displayNameOf(directory))
        }
    }

    private
    fun reportFileSystemEntryInput(file: File, consumer: String?) {
        reportInput("File system entry checked", consumer, null) {
            text("file system entry ")
            reference(host.displayNameOf(file))
        }
    }

    private
    fun reportExternalProcessOutputRead(executable: String) {
        reportInput("External process output read", consumer = null, documentationSection = DocumentationSection.RequirementsExternalProcess) {
            text("output of external process ")
            reference(executable)
        }
    }

    private
    fun reportUniqueSystemPropertyInput(key: String, consumer: String?) {
        if (undeclaredSystemProperties.add(key)) {
            reportSystemPropertyInput(key, consumer)
        }
    }

    private
    fun reportSystemPropertyInput(key: String, consumer: String?) {
        reportInput("System property read", consumer, DocumentationSection.RequirementsSysPropEnvVarRead) {
            text("system property ")
            reference(key)
        }
    }

    private
    fun reportUniqueSystemPropertiesPrefixedByInput(prefix: String) {
        if (systemPropertiesPrefixedBy.add(prefix)) {
            reportSystemPropertiesPrefixedByInput(prefix)
        }
    }

    private
    fun reportSystemPropertiesPrefixedByInput(prefix: String) {
        reportInput("System properties read", null, DocumentationSection.RequirementsSysPropEnvVarRead) {
            if (prefix.isNotEmpty()) {
                text("system properties prefixed by ")
                reference(prefix)
            } else {
                text("system properties")
            }
        }
    }

    private
    fun reportUniqueEnvironmentVariableInput(key: String, consumer: String?) {
        if (undeclaredEnvironmentVariables.add(key)) {
            reportEnvironmentVariableInput(key, consumer)
        }
    }

    private
    fun reportEnvironmentVariableInput(key: String, consumer: String?) {
        reportInput("Environment variable read", consumer, DocumentationSection.RequirementsSysPropEnvVarRead) {
            text("environment variable ")
            reference(key)
        }
    }

    private
    fun reportUniqueEnvironmentVariablesPrefixedByInput(prefix: String) {
        if (environmentVariablesPrefixedBy.add(prefix)) {
            reportEnvironmentVariablesPrefixedByInput(prefix)
        }
    }

    private
    fun reportEnvironmentVariablesPrefixedByInput(prefix: String) {
        reportInput("Environment variables read", null, DocumentationSection.RequirementsSysPropEnvVarRead) {
            if (prefix.isNotEmpty()) {
                text("environment variables prefixed by ")
                reference(prefix)
            } else {
                text("environment variables")
            }
        }
    }

    private
    fun reportInput(
        name: String,
        consumer: String?,
        documentationSection: DocumentationSection?,
        messageBuilder: StructuredMessage.Builder.() -> Unit
    ) {
        reportInput(name, locationFor(consumer), documentationSection, messageBuilder)
    }

    private
    fun reportInput(
        name: String,
        trace: PropertyTrace,
        documentationSection: DocumentationSection?,
        messageBuilder: StructuredMessage.Builder.() -> Unit
    ) {
        host.reportInput(
            PropertyProblem(
                trace,
                name,
                StructuredMessage.build(messageBuilder),
                documentationSection = documentationSection
            )
        )
    }

    private
    fun locationFor(consumer: String?) = host.location(consumer)

    private
    abstract class Sink(
        private val host: Host
    ) {
        val capturedFiles: MutableSet<File> = newConcurrentHashSet()
        val capturedDirectories: MutableSet<File> = newConcurrentHashSet()
        val capturedFileSystemEntries: MutableSet<File> = newConcurrentHashSet()

        private
        val undeclaredSystemProperties = newConcurrentHashSet<String>()

        private
        val undeclaredEnvironmentVariables = newConcurrentHashSet<String>()

        private
        val remoteScriptsUris = newConcurrentHashSet<URI>()

        fun captureFile(file: File) {
            if (!capturedFiles.add(file)) {
                return
            }
            write(inputFile(file))
        }

        fun captureDirectoryChildren(file: File) {
            if (!capturedDirectories.add(file)) {
                return
            }
            write(ConfigurationCacheFingerprint.DirectoryChildren(file, host.hashCodeOfDirectoryChildrenNames(file)))
        }

        fun captureRemoteScript(uri: URI) {
            if (remoteScriptsUris.add(uri)) {
                write(ConfigurationCacheFingerprint.RemoteScript(uri))
            }
        }

        fun captureFileSystemEntry(file: File) {
            if (!capturedFileSystemEntries.add(file)) {
                return
            }
            write(inputFileSystemEntry(file))
        }

        fun systemPropertyRead(key: String, value: Any?) {
            if (undeclaredSystemProperties.add(key)) {
                write(ConfigurationCacheFingerprint.UndeclaredSystemProperty(key, value))
            }
        }

        fun systemPropertyChanged(key: Any, value: Any?, trace: PropertyTrace) {
            undeclaredSystemProperties.remove(key)
            write(ConfigurationCacheFingerprint.SystemPropertyChanged(key, value), trace)
        }

        fun systemPropertyRemoved(key: Any) {
            undeclaredSystemProperties.remove(key)
            write(ConfigurationCacheFingerprint.SystemPropertyRemoved(key))
        }

        fun systemPropertiesCleared() {
            undeclaredSystemProperties.clear()
            write(ConfigurationCacheFingerprint.SystemPropertiesCleared)
        }

        fun envVariableRead(key: String, value: String?) {
            if (undeclaredEnvironmentVariables.add(key)) {
                write(ConfigurationCacheFingerprint.UndeclaredEnvironmentVariable(key, value))
            }
        }

        abstract fun write(value: ConfigurationCacheFingerprint, trace: PropertyTrace? = null)

        fun inputFile(file: File) =
            InputFile(
                file,
                host.hashCodeOf(file)
            )

        fun inputFileSystemEntry(file: File) =
            InputFileSystemEntry(file, fileSystemEntryType(file))
    }

    private
    class BuildScopedSink(
        host: Host,
        private val writeBuildScoped: (ConfigurationCacheFingerprint, PropertyTrace?) -> Unit
    ) : Sink(host) {
        override fun write(value: ConfigurationCacheFingerprint, trace: PropertyTrace?) {
            writeBuildScoped(value, trace)
        }

        fun initScripts(initScripts: List<File>) {
            capturedFiles.addAll(initScripts)
            write(
                ConfigurationCacheFingerprint.InitScripts(
                    initScripts.map(::inputFile)
                )
            )
        }
    }

    private
    class ProjectScopedSink(
        private val projectHost: Host,
        project: ProjectIdentity,
        private val writer: (ProjectSpecificFingerprint, PropertyTrace?) -> Unit,
        private val privateInputs: PrivateInputs?,
        private val writeBuildScoped: (ConfigurationCacheFingerprint, PropertyTrace?) -> Unit
    ) : Sink(projectHost) {

        val projectIdentityPath = project.buildTreePath

        init {
            writer(
                ProjectSpecificFingerprint.ProjectIdentity(
                    project.buildTreePath,
                    project.buildPath,
                    project.projectPath
                ),
                null
            )
        }

        override fun write(value: ConfigurationCacheFingerprint, trace: PropertyTrace?) {
            if (privateInputs != null) {
                recordSystemPropertyChange(value)
            }
            if (privateInputs == null || privateInputs.isPrivate(value)) {
                writer(ProjectSpecificFingerprint.ProjectFingerprint(projectIdentityPath, value), trace)
            } else {
                writeBuildScoped(value, trace)
            }
        }

        private
        fun recordSystemPropertyChange(value: ConfigurationCacheFingerprint) {
            val changes = projectHost.systemPropertyChanges
            when (value) {
                is ConfigurationCacheFingerprint.SystemPropertyChanged -> changes.changed(projectIdentityPath, value.key, value.value)
                is ConfigurationCacheFingerprint.SystemPropertyRemoved -> changes.removed(projectIdentityPath, value.key)
                is ConfigurationCacheFingerprint.SystemPropertiesCleared -> changes.cleared(projectIdentityPath)
                else -> {}
            }
        }
    }

    fun onScriptFileResolved(scriptFile: File) {
        fileObserved(scriptFile)
    }

    fun onGradlePropertiesLoaded(
        propertyScope: GradlePropertyScope,
        propertiesDir: File
    ) {
        buildScopedSink.write(
            ConfigurationCacheFingerprint.GradlePropertiesLoaded(
                propertyScope,
                propertiesDir
            )
        )
    }

    fun onGradlePropertiesByPrefix(
        propertyScope: GradlePropertyScope,
        prefix: String,
        snapshot: Map<String, String>
    ) {
        if (propertyTracking.shouldTrackPropertiesByPrefix(propertyScope, prefix)) {
            // TODO:isolated consider tracking per project
            buildScopedSink.write(
                ConfigurationCacheFingerprint.GradlePropertiesPrefixedBy(
                    propertyScope,
                    prefix,
                    snapshot
                )
            )
            reportGradlePropertiesByPrefixInput(propertyScope, prefix)
        }
    }

    fun onGradlePropertyAccess(
        propertyScope: GradlePropertyScope,
        propertyName: String,
        propertyValue: Any?
    ) {
        if (!Workarounds.isIgnoredStartParameterProperty(propertyName)
            && propertyTracking.shouldTrackPropertyAccess(propertyScope, propertyName)
        ) {
            // TODO:isolated could tracking per project
            buildScopedSink.write(
                ConfigurationCacheFingerprint.GradleProperty(
                    propertyScope,
                    propertyName,
                    propertyValue
                )
            )
            reportGradlePropertyInput(propertyScope, propertyName)
        }
    }

    private
    fun reportGradlePropertyInput(
        propertyScope: GradlePropertyScope,
        propertyName: String,
        consumer: String? = null
    ) {
        if (propertyName.startsWith("org.gradle.")) {
            // Don't include builtin Gradle properties in the report
            return
        }
        val location = locationFor(consumer)
        if (location === PropertyTrace.Unknown || location === PropertyTrace.Gradle) {
            // Don't include property accesses coming from the Gradle runtime itself (e.g., version, group, buildDir, etc.)
            return
        }
        reportInput("Gradle property read", scopedLocation(propertyScope, location), null) {
            text("Gradle property ")
            reference(propertyName)
        }
    }

    private
    fun reportGradlePropertiesByPrefixInput(
        propertyScope: GradlePropertyScope,
        prefix: String,
        consumer: String? = null
    ) {
        val location = locationFor(consumer)
        if (location === PropertyTrace.Unknown || location === PropertyTrace.Gradle) {
            // Don't include property accesses coming from the Gradle runtime itself (e.g., systemProp.*)
            return
        }
        reportInput("Gradle property read", scopedLocation(propertyScope, location), null) {
            text("Gradle property ") // To avoid introducing a separate subtree in the report
            reference("$prefix*")
        }
    }

    private
    fun scopedLocation(
        propertyScope: GradlePropertyScope,
        location: PropertyTrace
    ) = PropertyTrace.Project(
        path = when (propertyScope) {
            is GradlePropertyScope.Project -> propertyScope.projectIdentity.buildTreePath.asString()
            is GradlePropertyScope.Build -> propertyScope.buildIdentity.buildPath.asString()
            else -> error("Unexpected property scope $propertyScope")
        },
        trace = location
    )
}


internal
fun jvmFingerprint() =
    listOf(
        System.getProperty("java.vm.name"),
        System.getProperty("java.vm.vendor"),
        System.getProperty("java.vm.version")
    ).joinToString(separator = "|")
