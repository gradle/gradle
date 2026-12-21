/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.internal.serialize.codecs.core

import org.gradle.api.DefaultTask
import org.gradle.api.Task
import org.gradle.api.file.FileCollection
import org.gradle.api.internal.GeneratedSubclasses
import org.gradle.api.internal.TaskInputsInternal
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.TaskOutputsInternal
import org.gradle.api.internal.file.FileCollectionFactory
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.provider.PropertyFactory
import org.gradle.api.internal.provider.Providers
import org.gradle.api.internal.tasks.TaskDestroyablesInternal
import org.gradle.api.internal.tasks.TaskInputFilePropertyBuilderInternal
import org.gradle.api.internal.tasks.TaskLocalStateInternal
import org.gradle.api.internal.tasks.TaskViews
import org.gradle.api.internal.tasks.properties.FileParameterUtils
import org.gradle.api.logging.StandardOutputListener
import org.gradle.api.provider.HasConfigurableValue
import org.gradle.api.provider.Provider
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.TaskLifecycleListener
import org.gradle.api.tasks.TaskProvider
import org.gradle.execution.plan.LocalTaskNode
import org.gradle.execution.plan.TaskNodeFactory
import org.gradle.internal.cc.base.serialize.IsolateOwners
import org.gradle.internal.cc.base.serialize.readProjectRef
import org.gradle.internal.cc.base.serialize.writeProjectRef
import org.gradle.internal.code.UserCodeSource
import org.gradle.internal.configuration.problems.PropertyKind
import org.gradle.internal.configuration.problems.PropertyTrace
import org.gradle.internal.execution.model.InputNormalizer
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.fingerprint.DirectorySensitivity
import org.gradle.internal.fingerprint.FileNormalizer
import org.gradle.internal.fingerprint.LineEndingSensitivity
import org.gradle.internal.logging.LoggingManagerInternal
import org.gradle.internal.properties.InputBehavior
import org.gradle.internal.properties.InputFilePropertyType
import org.gradle.internal.properties.OutputFilePropertyType
import org.gradle.internal.properties.PropertyValue
import org.gradle.internal.properties.PropertyVisitor
import org.gradle.internal.serialize.graph.Codec
import org.gradle.internal.serialize.graph.IsolateContext
import org.gradle.internal.serialize.graph.MutableIsolateContext
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.readClassOf
import org.gradle.internal.serialize.graph.readCollection
import org.gradle.internal.serialize.graph.readCollectionInto
import org.gradle.internal.serialize.graph.readEnum
import org.gradle.internal.serialize.graph.readList
import org.gradle.internal.serialize.graph.readNonNull
import org.gradle.internal.serialize.graph.readPropertyValue
import org.gradle.internal.serialize.graph.readStringsSet
import org.gradle.internal.serialize.graph.serviceOf
import org.gradle.internal.serialize.graph.withDebugFrame
import org.gradle.internal.serialize.graph.withIsolate
import org.gradle.internal.serialize.graph.withPropertyTrace
import org.gradle.internal.serialize.graph.writeCollection
import org.gradle.internal.serialize.graph.writeEnum
import org.gradle.internal.serialize.graph.writePropertyValue
import org.gradle.internal.serialize.graph.writeStrings
import org.gradle.util.internal.DeferredUtil


class TaskNodeCodec(
    private val userTypesCodec: Codec<Any?>,
    private val serializeTaskLoggingListeners: Boolean
) : Codec<LocalTaskNode> {

    override suspend fun WriteContext.encode(value: LocalTaskNode) {
        val task = value.task
        writeTask(task)
    }

    override suspend fun ReadContext.decode(): LocalTaskNode {
        val task = readTask()
        val taskNodeFactory = isolate.owner.serviceOf<TaskNodeFactory>()
        val node = taskNodeFactory.getOrCreateNode(task) as LocalTaskNode
        node.isolated()
        return node
    }

    private
    suspend fun WriteContext.writeTask(task: TaskInternal) {
        withDebugFrame({ task.path }) {
            val taskType = GeneratedSubclasses.unpackType(task)
            val taskName = task.name
            writeClass(taskType)
            writeProjectRef(task.project)
            writeString(taskName)
            writeLong(task.taskIdentity.id)
            writeUserCodeSource(task.taskIdentity.userCodeSource)
            writeNullableString(task.reasonTaskIsIncompatibleWithConfigurationCache.orElse(null))
            writeBoolean((task as? DefaultTask)?.shouldGiveOutView() == true)

            // Interesting fact: changing the order in which stuff is written may break builds,
            // if writing something triggers a side effect that modifies stuff written later.
            // For example, serializing a file collection may trigger dependency resolution callbacks.
            // At least one dependency management test was relying on the callback modifying a list referenced by the task action.
            withDebugFrame({ taskType.name }) {
                withTaskOf(taskType, task, userTypesCodec) {
                    writeStateHoldingViewOf(task)
                    write((task as? DefaultTask)?.sharedStateForSerialization())
                    writeUpToDateSpec(task)
                    writeCacheabilitySpecs(task)
                    writeReasonNotToTrackState(task)
                    writeOnlyIfSpec(task)
                    beanStateWriterFor(task.javaClass).run {
                        writeStateOf(task)
                        writeRegisteredPropertiesOf(task)
                    }
                    writeTaskActions(task)
                    writeLifecycleListeners(task)
                    writeDestroyablesOf(task)
                    writeLocalStateOf(task)
                    writeRequiredServices(task)
                    writeTaskLoggingListeners(task)
                }
            }
        }
    }

    /**
     * The state of a task with eager properties is in its lazy view.
     */
    private
    suspend fun WriteContext.writeStateHoldingViewOf(task: TaskInternal) {
        val view = stateHoldingViewOf(task)
        writeBoolean(view != null)
        if (view != null) {
            beanStateWriterFor(view.javaClass).run {
                writeStateOf(view)
            }
        }
    }

    private
    fun stateHoldingViewOf(task: TaskInternal): Task? =
        (task as? DefaultTask)
            ?.takeIf { it.hasCounterpartView() && TaskViews.isStateHolder(TaskViews.viewTypeOf(it.javaClass)!!) }
            ?.counterpartView()

    private
    suspend fun ReadContext.readStateHoldingViewOf(task: Task) {
        if (readBoolean()) {
            val view = (task as DefaultTask).counterpartViewForRestore()
            beanStateReaderFor(view.javaClass).run {
                readStateOf(view)
            }
        }
    }

    private
    suspend fun WriteContext.writeUserCodeSource(source: UserCodeSource?) {
        if (source == null) {
            writeBoolean(false)
        } else {
            writeBoolean(true)
            UserCodeSourceCodec.run { encode(source) }
        }
    }

    private
    suspend fun ReadContext.readTask(): Task {
        val taskType = readClassOf<Task>()
        val project = readProjectRef()
        val taskName = readString()
        val uniqueId = readLong()
        val userCodeSource = readUserCodeSource()
        val incompatibleReason = readNullableString()
        val shouldGiveOutView = readBoolean()

        val task = createTask(project, taskName, taskType, uniqueId, incompatibleReason, userCodeSource)
        if (shouldGiveOutView) {
            (task as DefaultTask).setRegisteredAsView(true)
        }

        withTaskOf(taskType, task, userTypesCodec) {
            readStateHoldingViewOf(task)
            (task as? DefaultTask)?.restoreSharedState(read()?.uncheckedCast())
            readUpToDateSpec(task)
            readCacheabilitySpecs(task)
            readReasonNotToTrackState(task)
            readOnlyIfSpec(task)
            beanStateReaderFor(task.javaClass).run {
                readStateOf(task)
            }
            readRegisteredPropertiesOf(task)
            readTaskActions(task)
            readLifecycleListeners(task)
            readDestroyablesOf(task)
            readLocalStateOf(task)
            readRequiredServices(task)
            readTaskLoggingListeners(task)
        }

        return task
    }

    private
    suspend fun ReadContext.readUserCodeSource(): UserCodeSource? = when (readBoolean()) {
        false -> null
        true -> UserCodeSourceCodec.run { decode() }
    }

    private
    suspend fun WriteContext.writeUpToDateSpec(task: TaskInternal) {
        // TODO - should just write this as a bean field of the outputs object, and also do this for the registered properties above
        if (task.outputs.upToDateSpec.isEmpty) {
            writeBoolean(false)
        } else {
            writeBoolean(true)
            withVirtualPropertyTrace(TaskVirtualProperty.UP_TO_DATE) {
                write(task.outputs.upToDateSpec)
            }
        }
    }

    private
    suspend fun ReadContext.readUpToDateSpec(task: TaskInternal) {
        if (readBoolean()) {
            withVirtualPropertyTrace(TaskVirtualProperty.UP_TO_DATE) {
                task.outputs.upToDateWhen(readNonNull<Spec<Task>>())
            }
        }
    }

    private suspend fun WriteContext.writeCacheabilitySpecs(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.CACHE_IF) {
            writeCollection(task.outputs.cacheIfSpecs)
        }
        withVirtualPropertyTrace(TaskVirtualProperty.DO_NOT_CACHE_IF) {
            writeCollection(task.outputs.doNotCacheIfSpecs)
        }
    }

    private
    suspend fun ReadContext.readCacheabilitySpecs(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.CACHE_IF) {
            readCollectionInto { task.outputs.cacheIfSpecs.uncheckedCast() }
        }
        withVirtualPropertyTrace(TaskVirtualProperty.DO_NOT_CACHE_IF) {
            readCollectionInto { task.outputs.doNotCacheIfSpecs.uncheckedCast() }
        }
    }

    private
    fun WriteContext.writeReasonNotToTrackState(task: TaskInternal) {
        writeStrings(task.reasonsNotToTrackState)
    }

    private
    fun ReadContext.readReasonNotToTrackState(task: TaskInternal) {
        val reasonsNotToTrackState = readStringsSet()
        reasonsNotToTrackState.forEach { reason -> task.doNotTrackState(reason) }
    }

    private
    suspend fun WriteContext.writeOnlyIfSpec(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.ONLY_IF) {
            write(task.onlyIf)
        }
    }

    private
    suspend fun ReadContext.readOnlyIfSpec(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.ONLY_IF) {
            task.restoreOnlyIf(readNonNull())
        }
    }

    private
    suspend fun WriteContext.writeTaskActions(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.ACTIONS) {
            writeCollection(task.taskActions)
        }
    }

    private
    suspend fun ReadContext.readTaskActions(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.ACTIONS) {
            task.restoreTaskActions(readCollectionInto(::ArrayList) { readNonNull() })
        }
    }

    private
    fun WriteContext.writeLifecycleListeners(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.LIFECYCLE_LISTENERS) {
            writeCollection(task.lifecycleListeners) { writeClass(it) }
        }
    }

    private
    fun ReadContext.readLifecycleListeners(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.LIFECYCLE_LISTENERS) {
            task.restoreLifecycleListeners(readList { readClassOf<TaskLifecycleListener<*>>() })
        }
    }

    private
    suspend fun WriteContext.writeRequiredServices(task: TaskInternal) {
        writeCollection(task.requiredServices.searchServices())
    }

    private
    suspend fun ReadContext.readRequiredServices(task: TaskInternal) {
        readCollection {
            task.usesService(readNonNull())
        }
    }

    private
    suspend fun WriteContext.writeDestroyablesOf(task: TaskInternal) {
        val destroyables = (task.destroyables as TaskDestroyablesInternal).registeredFiles
        if (destroyables.isEmpty) {
            writeBoolean(false)
        } else {
            writeBoolean(true)
            write(destroyables)
        }
    }

    private
    suspend fun ReadContext.readDestroyablesOf(task: TaskInternal) {
        if (readBoolean()) {
            task.destroyables.register(readNonNull<FileCollection>())
        }
    }

    private
    suspend fun WriteContext.writeLocalStateOf(task: TaskInternal) {
        val localState = (task.localState as TaskLocalStateInternal).registeredFiles
        if (localState.isEmpty) {
            writeBoolean(false)
        } else {
            writeBoolean(true)
            write(localState)
        }
    }

    private
    suspend fun ReadContext.readLocalStateOf(task: TaskInternal) {
        if (readBoolean()) {
            task.localState.register(readNonNull<FileCollection>())
        }
    }

    private
    suspend fun WriteContext.writeTaskLoggingListeners(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.LOGGING_LISTENERS) {
            val loggingManager = task.loggingManager
            if (loggingManager != null && serializeTaskLoggingListeners) {
                writeCollection(loggingManager.standardOutputListeners)
                writeCollection(loggingManager.standardErrorListeners)
            } else {
                writeCollection(emptyList<StandardOutputListener>())
                writeCollection(emptyList<StandardOutputListener>())
            }
        }
    }

    private
    suspend fun ReadContext.readTaskLoggingListeners(task: TaskInternal) {
        withVirtualPropertyTrace(TaskVirtualProperty.LOGGING_LISTENERS) {
            val stdoutListeners = readList { readNonNull<StandardOutputListener>() }
            val stderrListeners = readList { readNonNull<StandardOutputListener>() }
            if (stdoutListeners.isNotEmpty() || stderrListeners.isNotEmpty()) {
                val loggingManager = task.logging as LoggingManagerInternal
                stdoutListeners.forEach { loggingManager.addStandardOutputListener(it) }
                stderrListeners.forEach { loggingManager.addStandardErrorListener(it) }
            }
        }
    }
}


private
suspend fun <T> T.withTaskOf(
    taskType: Class<*>,
    task: TaskInternal,
    codec: Codec<Any?>,
    action: suspend () -> Unit
) where T : IsolateContext, T : MutableIsolateContext {
    withIsolate(IsolateOwners.OwnerTask(task), codec) {
        withPropertyTrace(PropertyTrace.Task(taskType, task.identityPath.asString())) {
            if (task.isCompatibleWithConfigurationCache) {
                action()
            } else {
                forIncompatibleTask(trace, task.reasonTaskIsIncompatibleWithConfigurationCache.get(), action)
            }
        }
    }
}


private
enum class TaskVirtualProperty(val traceName: String) {
    ACTIONS("actions"),
    CACHE_IF("cacheIf specs"),
    DO_NOT_CACHE_IF("doNotCacheIf specs"),
    LIFECYCLE_LISTENERS("lifecycle listeners"),
    LOGGING_LISTENERS("logging listeners"),
    ONLY_IF("onlyIf specs"),
    UP_TO_DATE("upToDate specs"),
}


private
inline fun <T : MutableIsolateContext> T.withVirtualPropertyTrace(virtualProperty: TaskVirtualProperty, block: T.() -> Unit) {
    withPropertyTrace(PropertyTrace.VirtualProperty(virtualProperty.traceName, trace), block)
}


private
sealed class RegisteredProperty {

    data class Input(
        val propertyName: String,
        val propertyValue: PropertyValue,
        val optional: Boolean
    ) : RegisteredProperty()

    data class InputFile(
        val propertyName: String,
        val propertyValue: PropertyValue,
        val optional: Boolean,
        val filePropertyType: InputFilePropertyType,
        val behavior: InputBehavior,
        val normalizer: FileNormalizer?,
        val directorySensitivity: DirectorySensitivity,
        val lineEndingSensitivity: LineEndingSensitivity
    ) : RegisteredProperty()

    data class OutputFile(
        val propertyName: String,
        val propertyValue: PropertyValue,
        val optional: Boolean,
        val filePropertyType: OutputFilePropertyType
    ) : RegisteredProperty()
}


private
suspend fun WriteContext.writeRegisteredPropertiesOf(task: Task) {

    suspend fun writeProperty(propertyName: String, propertyValue: Any?, kind: PropertyKind) {
        writeString(propertyName)
        writePropertyValue(kind, propertyName, propertyValue)
    }

    suspend fun writeInputProperty(propertyName: String, propertyValue: Any?, nestedProviders: List<Provider<*>>) {
        writeString(propertyName)
        write(nestedProviders)
        writePropertyValue(PropertyKind.InputProperty, propertyName, propertyValue)
    }

    suspend fun writeOutputProperty(propertyName: String, propertyValue: Any?) =
        writeProperty(propertyName, propertyValue, PropertyKind.OutputProperty)

    val inputProperties = collectRegisteredInputsOf(task)
    writeCollection(inputProperties) { property ->
        property.run {
            when (this) {
                is RegisteredProperty.InputFile -> {
                    val value = DeferredUtil.unpackNestableDeferred(propertyValue)
                    val finalValue = adaptInputFileValueForSerialization(value, filePropertyType)
                    // Keep nested provider presence available after the file value is serialized as a FileCollection.
                    val nestedProviders =
                        if (filePropertyType == InputFilePropertyType.FILES && !optional) {
                            FileParameterUtils.findNestedProviders(value)
                        } else {
                            emptyList()
                        }
                    writeInputProperty(propertyName, finalValue, nestedProviders)
                    writeBoolean(optional)
                    writeBoolean(true)
                    writeEnum(filePropertyType)
                    writeEnum(behavior)
                    writeEnum(normalizer!! as InputNormalizer)
                    writeEnum(directorySensitivity)
                    writeEnum(lineEndingSensitivity)
                }

                is RegisteredProperty.Input -> {
                    val finalValue = DeferredUtil.unpackNestableDeferred(propertyValue)
                    writeInputProperty(propertyName, finalValue, emptyList())
                    writeBoolean(optional)
                    writeBoolean(false)
                }

                else -> error("Unexpected registered property: ${this.javaClass.name}")
            }
        }
    }

    val outputProperties = collectRegisteredOutputsOf(task)
    writeCollection(outputProperties) { property ->
        property.run {
            val finalValue = adaptOutputFileValueForSerialization(DeferredUtil.unpackNestableDeferred(propertyValue), filePropertyType)
            writeOutputProperty(propertyName, finalValue)
            writeBoolean(optional)
            writeEnum(filePropertyType)
        }
    }
}

/**
 * Adapts an `inputs.files(...)` property value into a form that can be safely serialized by the configuration cache.
 *
 * The raw value registered with `TaskInputs.files(...)` can be anything `FileCollectionFactory.resolvingLeniently(...)`
 * accepts. Wrapping the value in a resolving [FileCollection] up-front routes serialization through [FileCollectionCodec],
 * which only serializes the resolved set of files and the task dependencies — never the source collection's
 * mutable internals. This is semantically equivalent to what consumers of `TaskInputs` do at execution time
 * via `FileParameterUtils.resolveInputFileValue`.
 *
 * Direct [Provider] values retain their shape because validation handles their presence specially. For required
 * `inputs.files(...)`, nested providers are serialized separately so their presence can be checked again after restore
 * without serializing the surrounding collection shape. [TaskProvider] values are omitted from that validation state
 * and remain wrapped; they are always present and cannot be serialized directly.
 *
 * Only applied to [InputFilePropertyType.FILES] — [InputFilePropertyType.FILE] and [InputFilePropertyType.DIRECTORY]
 * expect a single path-like value on read, so wrapping in a [FileCollection] would break `inputs.file(...)` /
 * `inputs.dir(...)`.
 */
private
fun WriteContext.adaptInputFileValueForSerialization(value: Any?, filePropertyType: InputFilePropertyType): Any? {
    if (value == null || filePropertyType != InputFilePropertyType.FILES || !needsFileCollectionWrapper(value)) {
        return value
    }
    return isolate.owner.serviceOf<FileCollectionFactory>().resolvingLeniently(value)
}


/**
 * Same as [adaptInputFileValueForSerialization] but for `outputs.files(...)` / `outputs.dirs(...)` property values.
 *
 * Only applied to the multi-valued [OutputFilePropertyType.FILES] and [OutputFilePropertyType.DIRECTORIES] —
 * [OutputFilePropertyType.FILE] and [OutputFilePropertyType.DIRECTORY] expect a single path-like value on read,
 * so wrapping in a [FileCollection] would break `outputs.file(...)` / `outputs.dir(...)`.
 */
private
fun WriteContext.adaptOutputFileValueForSerialization(value: Any?, filePropertyType: OutputFilePropertyType): Any? {
    if (value == null || filePropertyType == OutputFilePropertyType.FILE || filePropertyType == OutputFilePropertyType.DIRECTORY || !needsFileCollectionWrapper(value)) {
        return value
    }
    return isolate.owner.serviceOf<FileCollectionFactory>().resolvingLeniently(value)
}


/**
 * Checks if the input value needs to be wrapped in a file collection to properly serialize.
 *
 * [FileCollection]s aren't wrapped as it is pointless.
 * [Provider]s except [TaskProvider] aren't wrapped because input validation has special handling for them.
 * [TaskProvider]s must be wrapped because they cannot be serialized directly, and `inputs.files(taskProvider)` is idiomatic.
 */
private
fun needsFileCollectionWrapper(value: Any): Boolean {
    return value !is FileCollection && (value !is Provider<*> || value is TaskProvider<*>)
}


private
fun collectRegisteredOutputsOf(task: Task): List<RegisteredProperty.OutputFile> {

    val properties = mutableListOf<RegisteredProperty.OutputFile>()

    (task.outputs as TaskOutputsInternal).visitRegisteredProperties(object : PropertyVisitor {

        override fun visitOutputFileProperty(
            propertyName: String,
            optional: Boolean,
            value: PropertyValue,
            filePropertyType: OutputFilePropertyType
        ) {
            properties.add(
                RegisteredProperty.OutputFile(
                    propertyName,
                    value,
                    optional,
                    filePropertyType
                )
            )
        }
    })
    return properties
}


private
fun collectRegisteredInputsOf(task: Task): List<RegisteredProperty> {

    val properties = mutableListOf<RegisteredProperty>()

    (task.inputs as TaskInputsInternal).visitRegisteredProperties(object : PropertyVisitor {

        override fun visitInputFileProperty(
            propertyName: String,
            optional: Boolean,
            behavior: InputBehavior,
            directorySensitivity: DirectorySensitivity,
            lineEndingSensitivity: LineEndingSensitivity,
            normalizer: FileNormalizer?,
            propertyValue: PropertyValue,
            filePropertyType: InputFilePropertyType
        ) {
            properties.add(
                RegisteredProperty.InputFile(
                    propertyName,
                    propertyValue,
                    optional,
                    filePropertyType,
                    behavior,
                    normalizer,
                    directorySensitivity,
                    lineEndingSensitivity
                )
            )
        }

        override fun visitInputProperty(
            propertyName: String,
            propertyValue: PropertyValue,
            optional: Boolean
        ) {
            properties.add(
                RegisteredProperty.Input(
                    propertyName,
                    propertyValue,
                    optional
                )
            )
        }
    })
    return properties
}


private
suspend fun ReadContext.readRegisteredPropertiesOf(task: Task) {
    readInputPropertiesOf(task)
    readOutputPropertiesOf(task)
}


private
suspend fun ReadContext.readInputPropertiesOf(task: Task) =
    readCollection {
        val propertyName = readString()
        val nestedProviders = readNonNull<List<Provider<*>>>()
        readPropertyValue(PropertyKind.InputProperty, propertyName) { propertyValue ->
            val optional = readBoolean()
            val isFileInputProperty = readBoolean()
            when {
                isFileInputProperty -> {
                    val filePropertyType = readEnum<InputFilePropertyType>()
                    val inputBehavior = readEnum<InputBehavior>()
                    val normalizer = readEnum<InputNormalizer>()
                    val directorySensitivity = readEnum<DirectorySensitivity>()
                    val lineEndingNormalization = readEnum<LineEndingSensitivity>()
                    ((task as TaskInternal).inputs.run {
                        when (filePropertyType) {
                            InputFilePropertyType.FILE -> file(pack(propertyValue))
                            InputFilePropertyType.DIRECTORY -> dir(pack(propertyValue))
                            InputFilePropertyType.FILES -> {
                                val value = pack(propertyValue)
                                if (nestedProviders.isEmpty()) {
                                    files(value)
                                } else {
                                    val presenceProviders = nestedProviders.toPresenceOnlyProviders(isolate.owner.serviceOf<PropertyFactory>())
                                    files(value, presenceProviders)
                                }
                            }
                        }
                    } as TaskInputFilePropertyBuilderInternal).run {
                        withPropertyName(propertyName)
                        optional(optional)
                        skipWhenEmpty(inputBehavior.shouldSkipWhenEmpty())
                        withInternalNormalizer(normalizer)
                        ignoreEmptyDirectories(directorySensitivity == DirectorySensitivity.IGNORE_DIRECTORIES)
                        normalizeLineEndings(lineEndingNormalization == LineEndingSensitivity.NORMALIZE_LINE_ENDINGS)
                    }
                }

                else -> {
                    task.inputs
                        .property(propertyName, propertyValue)
                        .optional(optional)
                }
            }
        }
    }


private
fun List<Provider<*>>.toPresenceOnlyProviders(propertyFactory: PropertyFactory): List<Provider<*>> =
    map { provider ->
        // Keep only the presence of each provider, so it contributes no files, and whether it is a configurable property,
        // so validation reports the same solution as it does without the configuration cache.
        val presence = Providers.memoizing(Providers.internal(provider.map { emptyList<Any>() }))
        if (provider is HasConfigurableValue) {
            propertyFactory.property(Any::class.java).apply { set(presence) }
        } else {
            presence
        }
    }


private
fun pack(value: Any?) = value ?: Providers.notDefined<Any>()


private
suspend fun ReadContext.readOutputPropertiesOf(task: Task) =
    readCollection {
        val propertyName = readString()
        readPropertyValue(PropertyKind.OutputProperty, propertyName) { propertyValue ->
            val optional = readBoolean()
            val filePropertyType = readEnum<OutputFilePropertyType>()
            task.outputs.run {
                when (filePropertyType) {
                    OutputFilePropertyType.DIRECTORY -> dir(pack(propertyValue))
                    OutputFilePropertyType.DIRECTORIES -> dirs(pack(propertyValue))
                    OutputFilePropertyType.FILE -> file(pack(propertyValue))
                    OutputFilePropertyType.FILES -> files(pack(propertyValue))
                }
            }.run {
                withPropertyName(propertyName)
                optional(optional)
            }
        }
    }


private
fun createTask(project: ProjectInternal, taskName: String, taskClass: Class<out Task>, uniqueId: Long, incompatibleReason: String?, userCodeSource: UserCodeSource?): TaskInternal {
    val task = project.tasks.createWithoutConstructor(taskName, taskClass, uniqueId, userCodeSource) as TaskInternal
    if (incompatibleReason != null) {
        task.notCompatibleWithConfigurationCache(incompatibleReason)
    }
    return task
}
