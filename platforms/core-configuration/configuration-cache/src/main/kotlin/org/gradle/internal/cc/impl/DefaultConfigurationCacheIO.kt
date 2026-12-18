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

package org.gradle.internal.cc.impl

import org.gradle.api.internal.initialization.transform.ClassLoadTimeInstrumentationComposer
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.project.ProjectState
import org.gradle.api.logging.LogLevel
import org.gradle.cache.internal.streams.BlockAddress
import org.gradle.cache.internal.streams.BlockAddressSerializer
import org.gradle.execution.plan.Node
import org.gradle.initialization.ClassLoaderScopeRegistry
import org.gradle.internal.build.BuildState
import org.gradle.internal.build.BuildStateRegistry
import org.gradle.internal.buildtree.BuildTreeWorkGraph
import org.gradle.internal.cc.base.logger
import org.gradle.internal.cc.base.serialize.IsolateOwners
import org.gradle.internal.cc.base.serialize.withGradleIsolate
import org.gradle.internal.cc.impl.cacheentry.EntryDetails
import org.gradle.internal.cc.impl.cacheentry.ModelKey
import org.gradle.internal.cc.impl.fingerprint.ClassLoaderScopesFingerprintController
import org.gradle.internal.cc.impl.fingerprint.ConfigurationCacheFingerprintController
import org.gradle.internal.cc.impl.incremental.BuildServiceTable
import org.gradle.internal.cc.impl.incremental.EncodedBuildServices
import org.gradle.internal.cc.impl.incremental.FIRST_STRING_TABLE
import org.gradle.internal.cc.impl.incremental.IndexedWorkGraph
import org.gradle.internal.cc.impl.incremental.incrementalEntryFile
import org.gradle.internal.cc.impl.incremental.readIndexOfIncrementalEntry
import org.gradle.internal.cc.impl.initialization.ConfigurationCacheStartParameter
import org.gradle.internal.cc.impl.io.safeWrap
import org.gradle.internal.cc.impl.serialize.ChainedStringDecoder
import org.gradle.internal.cc.impl.serialize.ChainedStringEncoder
import org.gradle.internal.cc.impl.serialize.ConfigurationCacheCodecs
import org.gradle.internal.cc.impl.serialize.DefaultClassDecoder
import org.gradle.internal.cc.impl.serialize.DefaultClassEncoder
import org.gradle.internal.cc.impl.serialize.DefaultSharedObjectDecoder
import org.gradle.internal.cc.impl.serialize.DefaultSharedObjectEncoder
import org.gradle.internal.cc.impl.serialize.ParallelStringDecoder
import org.gradle.internal.cc.impl.serialize.ParallelStringEncoder
import org.gradle.internal.cc.impl.serialize.SharedClassLoaderScopes
import org.gradle.internal.cc.impl.serialize.openAll
import org.gradle.internal.configuration.problems.ProblemsListener
import org.gradle.internal.encryption.EncryptionService
import org.gradle.internal.hash.HashCode
import org.gradle.internal.instantiation.InstantiatorFactory
import org.gradle.internal.operations.BuildOperationProgressEventEmitter
import org.gradle.internal.scopeids.id.BuildInvocationScopeId
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.PositionAwareEncoder
import org.gradle.internal.serialize.codecs.core.IdForNode
import org.gradle.internal.serialize.codecs.core.IndexedNode
import org.gradle.internal.serialize.codecs.core.IsolateContextSource
import org.gradle.internal.serialize.graph.BeanStateReaderLookup
import org.gradle.internal.serialize.graph.BeanStateWriterLookup
import org.gradle.internal.serialize.graph.ClassDecoder
import org.gradle.internal.serialize.graph.ClassEncoder
import org.gradle.internal.serialize.graph.CloseableReadContext
import org.gradle.internal.serialize.graph.CloseableWriteContext
import org.gradle.internal.serialize.graph.DefaultReadContext
import org.gradle.internal.serialize.graph.DefaultWriteContext
import org.gradle.internal.serialize.graph.InlineSharedObjectDecoder
import org.gradle.internal.serialize.graph.InlineSharedObjectEncoder
import org.gradle.internal.serialize.graph.InlineStringDecoder
import org.gradle.internal.serialize.graph.InlineStringEncoder
import org.gradle.internal.serialize.graph.LoggingTracer
import org.gradle.internal.serialize.graph.MutableReadContext
import org.gradle.internal.serialize.graph.NullClassDecoder
import org.gradle.internal.serialize.graph.NullClassEncoder
import org.gradle.internal.serialize.graph.ReadContext
import org.gradle.internal.serialize.graph.SharedObjectDecoder
import org.gradle.internal.serialize.graph.SharedObjectEncoder
import org.gradle.internal.serialize.graph.SpecialDecoders
import org.gradle.internal.serialize.graph.SpecialEncoders
import org.gradle.internal.serialize.graph.StringDecoder
import org.gradle.internal.serialize.graph.StringEncoder
import org.gradle.internal.serialize.graph.Tracer
import org.gradle.internal.serialize.graph.WriteContext
import org.gradle.internal.serialize.graph.readCollection
import org.gradle.internal.serialize.graph.readFile
import org.gradle.internal.serialize.graph.readList
import org.gradle.internal.serialize.graph.readNonNull
import org.gradle.internal.serialize.graph.readStrings
import org.gradle.internal.serialize.graph.readWith
import org.gradle.internal.serialize.graph.runReadOperation
import org.gradle.internal.serialize.graph.runWriteOperation
import org.gradle.internal.serialize.graph.writeCollection
import org.gradle.internal.serialize.graph.writeFile
import org.gradle.internal.serialize.graph.writeStrings
import org.gradle.internal.serialize.graph.writeWith
import org.gradle.internal.serialize.kryo.KryoBackedDecoder
import org.gradle.internal.serialize.kryo.KryoBackedEncoder
import org.gradle.internal.serialize.kryo.StringDeduplicatingKryoBackedDecoder
import org.gradle.internal.serialize.kryo.StringDeduplicatingKryoBackedEncoder
import org.gradle.util.Path
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream


internal
class DefaultConfigurationCacheIO internal constructor(
    private val startParameter: ConfigurationCacheStartParameter,
    private val host: ConfigurationCacheHost,
    private val problems: ProblemsListener,
    private val beanStateReaderLookup: BeanStateReaderLookup,
    private val beanStateWriterLookup: BeanStateWriterLookup,
    private val eventEmitter: BuildOperationProgressEventEmitter,
    private val classLoaderScopeRegistryListener: ConfigurationCacheClassLoaderScopeRegistryListener,
    private val classLoaderScopeRegistry: ClassLoaderScopeRegistry,
    private val instantiatorFactory: InstantiatorFactory,
    private val classLoaderScopes: ClassLoaderScopesFingerprintController,
    private val codecs: ConfigurationCacheCodecs,
    private val encryptionService: EncryptionService,
    private val buildInvocationScopeId: BuildInvocationScopeId,
    private val instrumentationComposer: ClassLoadTimeInstrumentationComposer,
    private val encodedBuildServices: EncodedBuildServices,
) : ConfigurationCacheBuildTreeIO, ConfigurationCacheIncludedBuildIO {

    override fun writeCacheEntryDetailsTo(
        buildStateRegistry: BuildStateRegistry,
        intermediateModels: Map<ModelKey, BlockAddress>,
        projectMetadata: Map<Path, BlockAddress>,
        sideEffects: List<BlockAddress>,
        stateFile: ConfigurationCacheStateFile
    ) {
        val rootDirs = collectRootDirs(buildStateRegistry)
        withWriteContextFor(stateFile, { "entry details" }, customClassEncoder = NullClassEncoder) {
            writeString(buildInvocationScopeId.id.asString())
            writeCollection(rootDirs) { writeFile(it) }
            val addressSerializer = BlockAddressSerializer()
            writeCollection(intermediateModels.entries) { entry ->
                writeModelKey(entry.key)
                addressSerializer.write(this, entry.value)
            }
            writeCollection(projectMetadata.entries) { entry ->
                writeString(entry.key.asString())
                addressSerializer.write(this, entry.value)
            }
            writeCollection(sideEffects) {
                addressSerializer.write(this, it)
            }
        }
    }

    override fun readCacheEntryDetailsFrom(stateFile: ConfigurationCacheStateFile): EntryDetails? {
        if (!stateFile.exists) {
            return null
        }
        return withReadContextFor(stateFile, customClassDecoder = NullClassDecoder) {
            val buildInvocationScopeId = readString()
            val rootDirs = readList { readFile() }
            val addressSerializer = BlockAddressSerializer()
            val intermediateModels = mutableMapOf<ModelKey, BlockAddress>()
            readCollection {
                val modelKey = readModelKey()
                val address = addressSerializer.read(this)
                intermediateModels[modelKey] = address
            }
            val metadata = mutableMapOf<Path, BlockAddress>()
            readCollection {
                val path = Path.path(readString())
                val address = addressSerializer.read(this)
                metadata[path] = address
            }
            val sideEffects = readList {
                addressSerializer.read(this)
            }
            EntryDetails(buildInvocationScopeId, rootDirs, intermediateModels, metadata, sideEffects)
        }
    }

    private
    fun WriteContext.writeModelKey(key: ModelKey) {
        writeNullableString(key.identityPath?.asString())
        writeString(key.modelName)
        writeNullableString(key.parameterHash?.toString())
        writeBoolean(key.isResilient)
    }

    override fun writeCandidateEntries(stateFile: ConfigurationCacheStateFile, entries: List<CandidateEntry>) {
        withWriteContextFor(stateFile, { "candidates" }, customClassEncoder = NullClassEncoder) {
            writeStrings(entries.map { it.id })
        }
    }

    override fun readCandidateEntries(stateFile: ConfigurationCacheStateFile): List<CandidateEntry> = when {
        !stateFile.exists -> {
            emptyList()
        }

        else -> withReadContextFor(stateFile, customClassDecoder = NullClassDecoder) {
            readStrings().map { CandidateEntry(it) }
        }
    }

    private
    fun ReadContext.readModelKey(): ModelKey {
        val path = readNullableString()?.let { Path.path(it) }
        val modelName = readString()
        val parameterHash = readNullableString()?.let(HashCode::fromString)
        val isResilient = readBoolean()
        return ModelKey(path, modelName, parameterHash, isResilient)
    }

    private
    fun collectRootDirs(buildStateRegistry: BuildStateRegistry): MutableSet<File> {
        val rootDirs = mutableSetOf<File>()
        buildStateRegistry.visitBuilds { build ->
            rootDirs.add(build.buildRootDir)
        }
        return rootDirs
    }

    /**
     * See [ConfigurationCacheState.writeRootBuildState].
     */
    override fun writeRootBuildStateTo(rootBuild: BuildState, stateFile: ConfigurationCacheStateFile): IndexedWorkGraph? {
        val indexedWorkGraph = if (startParameter.isIncrementalConfiguration) IndexedWorkGraph(null) else null
        val write = {
            writeConfigurationCacheState(stateFile, indexedWorkGraph) { cacheState ->
                cacheState.run {
                    writeRootBuildState(rootBuild)
                }
            }
        }
        if (indexedWorkGraph == null) {
            write()
        } else {
            indexedWorkGraph.encodedBuildServices = encodedBuildServices.recording(write).second
        }
        return indexedWorkGraph
    }

    override fun readRootBuildStateFrom(
        stateFile: ConfigurationCacheStateFile,
        loadAfterStore: Boolean,
        graph: BuildTreeWorkGraph,
        graphBuilder: BuildTreeWorkGraphBuilder?
    ): Pair<String, BuildTreeWorkGraph.FinalizedGraph> {
        val indexedWorkGraph = if (startParameter.isIncrementalConfiguration) indexedWorkGraphToRead(stateFile) else null
        return readConfigurationCacheState(stateFile, indexedWorkGraph) { state ->
            state.run {
                readRootBuildState(graph, graphBuilder, loadAfterStore)
            }
        }
    }

    private
    fun indexedWorkGraphToRead(stateFile: ConfigurationCacheStateFile): IndexedWorkGraph {
        val indexFile = stateFile.incrementalEntryFile().takeIf { it.exists }
            ?: return IndexedWorkGraph(null)
        val (index, buildServiceFiles, stringTables) = decoderFor(indexFile.stateType, indexFile::inputStream).let { decoder ->
            (decoder as Closeable).use {
                decoder.readIndexOfIncrementalEntry()
            }
        }
        return IndexedWorkGraph(index) { gradle, owner ->
            buildServiceFiles[gradle.owner.buildIdentifier.buildPath]?.let { fileName ->
                BuildServiceTable.register(gradle, BuildServiceTable.read(this, stateFile.relatedStateFile(Path.path(fileName)), owner))
            }
        }.also { it.stringTablesToRead = stringTables }
    }

    /**
     * With incremental configuration, the inputs read while writing the nodes of a project are inputs of that project,
     * so that a change to them invalidates only that project.
     */
    private
    val projectNodesScope: (ProjectInternal, () -> Unit) -> Unit = { project, write ->
        if (startParameter.isIncrementalConfiguration) {
            project.services.get(ConfigurationCacheFingerprintController::class.java)
                .runCollectingFingerprintForProject(project.projectIdentity, keepAlive = true, write)
        } else {
            write()
        }
    }

    override fun writeNodesOfOwnersTo(
        stateFile: ConfigurationCacheStateFile,
        nodes: List<Node>,
        idForNode: IdForNode,
        generation: Int,
        stringEncoder: StringEncoder
    ): List<IndexedNode> {
        val fileOf = { ownerPath: Path -> Path.path("${ownerPath.asString()}@$generation") }
        val nodeFileSource = object : IsolateContextSource {
            val delegate = ChildContextSource(stateFile)
            override fun readContextFor(baseContext: ReadContext, path: Path) = delegate.readContextFor(baseContext, fileOf(path))
            override fun writeContextFor(baseContext: WriteContext, path: Path) = delegate.writeContextFor(baseContext, fileOf(path))
        }
        return withWriteContextFor(
            stateFile.stateFile.name,
            stateFile.stateType,
            OutputStream::nullOutputStream,
            { "partial work graph" },
            SpecialEncoders(stringEncoder),
            null
        ) { codecs ->
            ConfigurationCacheState(codecs, stateFile, nodeFileSource, eventEmitter, host, projectNodesScope = projectNodesScope).run {
                writeNodesOfOwners(host.currentBuild.mutableModel, nodes, idForNode)
            }
        }.map { it.withOwnerFile(fileOf(Path.path(it.ownerFile)).asString()) }
    }

    override fun WriteContext.writeIncludedBuildStateTo(stateFile: ConfigurationCacheStateFile, buildTreeState: StoredBuildTreeState, shouldStoreProject: (ProjectState) -> Boolean) =
        // we share the string encoder with the root build, but not the shared object encoder
        withSharedObjectEncoderFor(stateFile, currentStringEncoder) { sharedObjectEncoder ->
            writeConfigurationCacheStateWithSpecialEncoders(SpecialEncoders(currentStringEncoder, sharedObjectEncoder), stateFile) { cacheState ->
                cacheState.run {
                    writeBuildContent(host.currentBuild, buildTreeState, shouldStoreProject)
                }
            }
        }

    override fun ReadContext.readIncludedBuildStateFrom(stateFile: ConfigurationCacheStateFile, includedBuild: ConfigurationCacheBuild): CachedBuildState =
        withSharedObjectDecoderFor(stateFile, currentStringDecoder) { sharedObjectDecoder ->
            readConfigurationCacheStateWithSpecialDecoders(SpecialDecoders(currentStringDecoder, sharedObjectDecoder), stateFile) { state ->
                state.run {
                    readBuildContent(includedBuild)
                }
            }
        }

    private
    fun <T> readConfigurationCacheState(
        stateFile: ConfigurationCacheStateFile,
        indexedWorkGraph: IndexedWorkGraph? = null,
        action: suspend MutableReadContext.(ConfigurationCacheState) -> T
    ): T = withStringDecoderFor(stateFile, indexedWorkGraph) { stringDecoder ->
        withSharedObjectDecoderFor(stateFile, stringDecoder) { sharedObjectDecoder ->
            readConfigurationCacheStateWithSpecialDecoders(SpecialDecoders(stringDecoder, sharedObjectDecoder), stateFile, indexedWorkGraph, action)
        }
    }

    private
    fun <T> writeConfigurationCacheState(
        stateFile: ConfigurationCacheStateFile,
        indexedWorkGraph: IndexedWorkGraph? = null,
        action: suspend WriteContext.(ConfigurationCacheState) -> T
    ): T =
        withStringEncoderFor(stateFile) { stringEncoder ->
            if (stringEncoder is ChainedStringEncoder) {
                indexedWorkGraph?.writtenStrings = stringEncoder
            }
            withSharedObjectEncoderFor(stateFile, stringEncoder) { sharedObjectEncoder ->
                writeConfigurationCacheStateWithSpecialEncoders(SpecialEncoders(stringEncoder, sharedObjectEncoder), stateFile, indexedWorkGraph, action)
            }
        }

    private
    fun stringEncoderFor(stringsFile: ConfigurationCacheStateFile): StringEncoder =
        if (isUsingParallelStringDeduplicationStrategy(stringsFile))
            outputStreamFor(stringsFile.stateType, stringsFile::outputStream).let(::ParallelStringEncoder)
        else if (isUsingStringTables(stringsFile.stateType))
            ChainedStringEncoder.first { outputStreamFor(stringsFile.stateType, stringsFile::outputStream) }
        else
            InlineStringEncoder

    private
    fun stringDecoderFor(stateFile: ConfigurationCacheStateFile, stringsFile: ConfigurationCacheStateFile, indexedWorkGraph: IndexedWorkGraph?): StringDecoder =
        if (isUsingParallelStringDeduplicationStrategy(stringsFile))
            inputStreamFor(stringsFile.stateType, stringsFile::inputStream).let(::ParallelStringDecoder)
        else if (isUsingStringTables(stringsFile.stateType))
            // Without an index, no partial update wrote a table
            (indexedWorkGraph?.stringTablesToRead?.takeIf { it.isNotEmpty() } ?: listOf(FIRST_STRING_TABLE))
                .openAll { openStringTable(stateFile.relatedStateFile(Path.path(it))) }
                .let(::ChainedStringDecoder)
        else
            InlineStringDecoder

    override fun openStringTable(table: ConfigurationCacheStateFile): InputStream =
        inputStreamFor(table.stateType, table::inputStream)

    override fun stringTableAfter(strings: List<String>, table: ConfigurationCacheStateFile): ChainedStringEncoder =
        ChainedStringEncoder.after(strings) { outputStreamFor(table.stateType, table::outputStream) }

    override fun nextStringTable(previous: ChainedStringEncoder, table: ConfigurationCacheStateFile): ChainedStringEncoder =
        previous.next { outputStreamFor(table.stateType, table::outputStream) }

    private
    fun sharedObjectEncoderFor(baseFile: ConfigurationCacheStateFile, globalsFile: ConfigurationCacheStateFile, stringEncoder: StringEncoder): SharedObjectEncoder =
        isUsingObjectSharingStrategy(baseFile).let { deduplicate ->
            if (deduplicate) {
                val (globalContext, _) = writeContextFor(globalsFile, SpecialEncoders(stringEncoder)) { "global values" }
                globalContext.push(IsolateOwners.OwnerGradle(host.currentBuild.mutableModel))
                DefaultSharedObjectEncoder(globalContext)
            } else {
                InlineSharedObjectEncoder
            }
        }

    private
    fun sharedObjectDecoder(baseFile: ConfigurationCacheStateFile, globalsFile: ConfigurationCacheStateFile, stringDecoder: StringDecoder): SharedObjectDecoder =
        isUsingObjectSharingStrategy(baseFile).let { deduplicate ->
            if (deduplicate) {
                // Create a context that honors global value duplication
                // but uses an inline global value decoder
                val (globalContext, _) = readContextFor(globalsFile, SpecialDecoders(stringDecoder))
                globalContext.push(IsolateOwners.OwnerGradle(host.currentBuild.mutableModel))
                DefaultSharedObjectDecoder(globalContext)
            } else {
                InlineSharedObjectDecoder
            }
        }

    private
    fun <T> withStringEncoderFor(stateFile: ConfigurationCacheStateFile, action: (StringEncoder) -> T): T =
        stringsFileFor(stateFile).let { stringsFile ->
            stringEncoderFor(stringsFile).use(action)
        }

    private
    fun <T> withStringDecoderFor(stateFile: ConfigurationCacheStateFile, indexedWorkGraph: IndexedWorkGraph?, action: (StringDecoder) -> T): T =
        stringsFileFor(stateFile).let { stringsFile ->
            stringDecoderFor(stateFile, stringsFile, indexedWorkGraph).use(action)
        }

    private
    fun <T> withSharedObjectEncoderFor(baseFile: ConfigurationCacheStateFile, stringEncoder: StringEncoder, action: (SharedObjectEncoder) -> T): T =
        sharedObjectFileFor(baseFile).let { globalsFile ->
            sharedObjectEncoderFor(baseFile, globalsFile, stringEncoder).use(action)
        }

    private
    fun <T> withSharedObjectDecoderFor(baseFile: ConfigurationCacheStateFile, stringDecoder: StringDecoder, action: (SharedObjectDecoder) -> T): T =
        sharedObjectFileFor(baseFile).let { globalsFile ->
            sharedObjectDecoder(baseFile, globalsFile, stringDecoder).use(action)
        }

    private
    fun stringsFileFor(stateFile: ConfigurationCacheStateFile) =
        stateFile.relatedStateFile(Path.path(FIRST_STRING_TABLE))

    private
    fun sharedObjectFileFor(stateFile: ConfigurationCacheStateFile) =
        stateFile.stateFileForSharedObjects()

    private
    fun <T> readConfigurationCacheStateWithSpecialDecoders(
        specialDecoders: SpecialDecoders,
        stateFile: ConfigurationCacheStateFile,
        indexedWorkGraph: IndexedWorkGraph? = null,
        action: suspend MutableReadContext.(ConfigurationCacheState) -> T
    ) = withReadContextFor(stateFile, specialDecoders) { codecs ->
        ConfigurationCacheState(codecs, stateFile, ChildContextSource(stateFile), eventEmitter, host, indexedWorkGraph, projectNodesScope).run {
            action(this)
        }
    }

    private
    fun <T> writeConfigurationCacheStateWithSpecialEncoders(
        specialEncoders: SpecialEncoders,
        stateFile: ConfigurationCacheStateFile,
        indexedWorkGraph: IndexedWorkGraph? = null,
        action: suspend WriteContext.(ConfigurationCacheState) -> T
    ): T {
        val profile = {
            host.currentBuild.displayName.displayName + " state"
        }
        return withWriteContextFor(stateFile, profile, specialEncoders) { codecs ->
            action(ConfigurationCacheState(codecs, stateFile, ChildContextSource(stateFile), eventEmitter, host, indexedWorkGraph, projectNodesScope))
        }
    }

    override fun writeModelTo(model: Any, stateFile: ConfigurationCacheStateFile) {
        writeConfigurationCacheState(stateFile) {
            withGradleIsolate(host.currentBuild.mutableModel, codecs.userTypesCodec()) {
                write(model)
            }
        }
    }

    override fun readModelFrom(stateFile: ConfigurationCacheStateFile): Any {
        return readConfigurationCacheState(stateFile) {
            withGradleIsolate(host.currentBuild.mutableModel, codecs.userTypesCodec()) {
                readNonNull()
            }
        }
    }

    private
    fun writeContextFor(
        stateFile: ConfigurationCacheStateFile,
        specialEncoders: SpecialEncoders,
        profile: () -> String
    ) = writeContextFor(stateFile.stateFile.name, stateFile.stateType, stateFile::outputStream, profile, specialEncoders)

    /**
     * @param profile the unique name associated with the output stream for debugging space usage issues
     */
    override fun writeContextFor(
        name: String,
        stateType: StateType,
        outputStream: () -> OutputStream,
        profile: () -> String,
        specialEncoders: SpecialEncoders,
        customClassEncoder: ClassEncoder?
    ): Pair<CloseableWriteContext, ConfigurationCacheCodecs> =
        encoderFor(stateType, outputStream).let { encoder ->
            writeContextFor(
                name,
                encoder,
                loggingTracerFor(profile, encoder),
                codecs,
                specialEncoders,
                customClassEncoder
            ) to codecs
        }

    override fun encoderFor(stateType: StateType, outputStream: () -> OutputStream): PositionAwareEncoder =
        outputStreamFor(stateType, outputStream).let { stream ->
            if (isUsingSequentialStringDeduplicationStrategy(stateType)) StringDeduplicatingKryoBackedEncoder(stream)
            else KryoBackedEncoder(stream)
        }

    override fun decoderFor(stateType: StateType, inputStream: () -> InputStream): Decoder =
        inputStreamFor(stateType, inputStream).let { stream ->
            if (isUsingSequentialStringDeduplicationStrategy(stateType)) StringDeduplicatingKryoBackedDecoder(stream)
            else KryoBackedDecoder(stream)
        }

    private
    fun outputStreamFor(stateType: StateType, outputStream: () -> OutputStream) =
        maybeEncrypt(stateType, outputStream, encryptionService::outputStream)

    private
    fun inputStreamFor(stateType: StateType, inputStream: () -> InputStream) =
        maybeEncrypt(stateType, inputStream, encryptionService::inputStream)

    private
    fun <I : Closeable, O : I> maybeEncrypt(stateType: StateType, inner: () -> I, outer: (I) -> O): I =
        if (stateType.encryptable) safeWrap(inner, outer)
        else inner()

    /**
     * For the [work graph state][StateType.Work], we use the parallel string deduplication strategy since it spans multiple files,
     * for everything else we use the sequential, per encoder/decoder, deduplication strategy.
     * With incremental configuration, every work graph file uses the sequential strategy, so that each file can be replaced on its own.
     */
    private
    fun isUsingParallelStringDeduplicationStrategy(stateFile: ConfigurationCacheStateFile) =
        stateFile.stateType == StateType.Work && startParameter.isDeduplicatingStrings && !startParameter.isIncrementalConfiguration

    /**
     * With incremental configuration, the work graph state, its node files and the stored metadata share one logical string table,
     * which is split into files: each partial update writes the strings that are new to a table file of its own, see [IncrementalEntry.stringTables].
     */
    private
    fun isUsingStringTables(stateType: StateType) =
        stateType == StateType.Work && startParameter.isDeduplicatingStrings && startParameter.isIncrementalConfiguration

    private
    fun isUsingSequentialStringDeduplicationStrategy(stateType: StateType) =
        startParameter.isDeduplicatingStrings && (stateType != StateType.Work || startParameter.isIncrementalConfiguration)

    /**
     * For the [work graph state][StateType.Work], we use the parallel global value deduplication strategy since it spans multiple files,
     * for everything else we use the sequential, per encoder/decoder, deduplication strategy.
     */
    private
    fun isUsingObjectSharingStrategy(stateFile: ConfigurationCacheStateFile) =
        stateFile.stateType == StateType.Work && startParameter.isSharingObjects

    private
    fun loggingTracerFor(profile: () -> String, encoder: PositionAwareEncoder) =
        loggingTracerLogLevel()?.let { level ->
            LoggingTracer(profile(), encoder::getWritePosition, logger, level)
        }

    private
    fun loggingTracerLogLevel(): LogLevel? = when {
        startParameter.isDebug -> LogLevel.LIFECYCLE
        logger.isDebugEnabled -> LogLevel.DEBUG
        else -> null
    }

    override fun <T> runWriteOperation(encoder: Encoder, stringEncoder: StringEncoder, writeOperation: suspend WriteContext.(codecs: ConfigurationCacheCodecs) -> T): T {
        val context = writeContextFor("unnamed", encoder, null, codecs, SpecialEncoders(stringEncoder))
        return context.runWriteOperation { writeOperation(codecs) }
    }

    override fun <T> runReadOperation(
        decoder: Decoder,
        stringDecoder: StringDecoder,
        sharedScopes: SharedClassLoaderScopes?,
        readOperation: suspend ReadContext.(codecs: ConfigurationCacheCodecs) -> T
    ): T {
        val (context, codecs) = readContextFor("unnamed", decoder, SpecialDecoders(stringDecoder), sharedScopes?.let(::classDecoder))
        return context.runReadOperation { readOperation(codecs) }
    }

    override fun <T> runWriteOperation(encoder: Encoder, writeOperation: suspend WriteContext.(codecs: ConfigurationCacheCodecs) -> T): T {
        val (context, codecs) = writeContextFor(encoder)
        return context.runWriteOperation { writeOperation(codecs) }
    }

    private
    fun writeContextFor(encoder: Encoder): Pair<CloseableWriteContext, ConfigurationCacheCodecs> =
        writeContextFor(
            "unnamed",
            encoder,
            null,
            codecs
        ) to codecs

    override fun <R> withReadContextFor(
        stateFile: ConfigurationCacheStateFile,
        specialDecoders: SpecialDecoders,
        customClassDecoder: ClassDecoder?,
        readOperation: suspend MutableReadContext.(ConfigurationCacheCodecs) -> R
    ): R =
        readContextFor(stateFile, specialDecoders, customClassDecoder)
            .let { (context, codecs) ->
                context.readWith(codecs, readOperation)
            }

    override fun <R> withWriteContextFor(
        name: String,
        stateType: StateType,
        outputStream: () -> OutputStream,
        profile: () -> String,
        specialEncoders: SpecialEncoders,
        customClassEncoder: ClassEncoder?,
        writeOperation: suspend WriteContext.(ConfigurationCacheCodecs) -> R
    ): R =
        writeContextFor(name, stateType, outputStream, profile, specialEncoders, customClassEncoder)
            .let { (context, codecs) ->
                context.writeWith(codecs, writeOperation)
            }

    private
    fun readContextFor(
        stateFile: ConfigurationCacheStateFile,
        specialDecoders: SpecialDecoders = SpecialDecoders(),
        customClassDecoder: ClassDecoder? = null
    ) = readContextFor(
        stateFile.stateFile.name,
        stateFile.stateType,
        stateFile::inputStream,
        specialDecoders,
        customClassDecoder
    )

    private
    fun readContextFor(
        name: String,
        stateType: StateType,
        inputStream: () -> InputStream,
        specialDecoders: SpecialDecoders,
        customClassDecoder: ClassDecoder? = null
    ) = readContextFor(
        name,
        decoderFor(stateType, inputStream),
        specialDecoders,
        customClassDecoder
    )

    override fun <T> runReadOperation(decoder: Decoder, readOperation: suspend ReadContext.(codecs: ConfigurationCacheCodecs) -> T): T {
        val (context, codecs) = readContextFor("unnamed", decoder, SpecialDecoders())
        return context.runReadOperation { readOperation(codecs) }
    }

    override fun <T> runReadOperation(
        name: String,
        decoder: Decoder,
        readOperation: suspend ReadContext.(ConfigurationCacheCodecs) -> T
    ): T =
        readContextFor(name, decoder, SpecialDecoders())
            .let { (context, codecs) ->
                context.readWith(codecs, readOperation)
            }

    private
    fun readContextFor(
        name: String? = null,
        decoder: Decoder,
        specialDecoders: SpecialDecoders,
        customClassDecoder: ClassDecoder? = null
    ) = readContextFor(
        name,
        decoder,
        codecs,
        specialDecoders,
        customClassDecoder
    ) to codecs

    private
    fun writeContextFor(
        name: String? = null,
        encoder: Encoder,
        tracer: Tracer?,
        codecs: ConfigurationCacheCodecs,
        specialEncoders: SpecialEncoders = SpecialEncoders(),
        customClassEncoder: ClassEncoder? = null
    ): CloseableWriteContext = DefaultWriteContext(
        name,
        codecs.userTypesCodec(),
        encoder,
        beanStateWriterLookup,
        startParameter.isIntegrityCheckEnabled,
        logger,
        tracer,
        problems,
        customClassEncoder ?: classEncoder(),
        specialEncoders = specialEncoders
    )

    private
    fun readContextFor(
        name: String? = null,
        decoder: Decoder,
        codecs: ConfigurationCacheCodecs,
        specialDecoders: SpecialDecoders,
        customClassDecoder: ClassDecoder?
    ): CloseableReadContext = DefaultReadContext(
        name,
        codecs.userTypesCodec(),
        decoder,
        beanStateReaderLookup,
        startParameter.isIntegrityCheckEnabled,
        logger,
        problems,
        customClassDecoder ?: classDecoder(),
        specialDecoders
    )

    private
    fun classEncoder() =
        DefaultClassEncoder(
            classLoaderScopeRegistryListener,
            classLoaderScopes.encoder()
        )

    private
    fun classDecoder(sharedScopes: SharedClassLoaderScopes? = null) =
        DefaultClassDecoder(
            classLoaderScopeRegistry.coreAndPluginsScope,
            instantiatorFactory.decorateScheme().deserializationInstantiator(),
            instrumentationComposer,
            scopeSpecDecoder = classLoaderScopes.decoder(),
            sharedScopes = sharedScopes
        )

    /**
     * Provides R/W isolate contexts based on some other context.
     */
    inner class ChildContextSource(private val baseFile: ConfigurationCacheStateFile) : IsolateContextSource {
        override fun readContextFor(baseContext: ReadContext, path: Path): CloseableReadContext =
            baseFile.relatedStateFile(path).let {
                readContextFor(it, SpecialDecoders(baseContext.currentStringDecoder, baseContext.currentSharedObjectDecoder)).also { (subContext, subCodecs) ->
                    subContext.push(baseContext.isolate.owner, subCodecs.internalTypesCodec())
                }.first
            }

        override fun writeContextFor(baseContext: WriteContext, path: Path): CloseableWriteContext =
            baseFile.relatedStateFile(path).let {
                writeContextFor(it, SpecialEncoders(baseContext.currentStringEncoder, baseContext.currentSharedObjectEncoder)) { "child '$path' state" }.also { (subContext, subCodecs) ->
                    subContext.push(baseContext.isolate.owner, subCodecs.internalTypesCodec())
                }.first
            }
    }

    private
    val WriteContext.currentStringEncoder: StringEncoder
        get() {
            require(this is DefaultWriteContext)
            return this.stringEncoder
        }

    private
    val ReadContext.currentStringDecoder: StringDecoder
        get() {
            require(this is DefaultReadContext)
            return this.stringDecoder
        }

    private
    val WriteContext.currentSharedObjectEncoder: SharedObjectEncoder
        get() {
            require(this is DefaultWriteContext)
            return this.sharedObjectEncoder
        }

    private
    val ReadContext.currentSharedObjectDecoder: SharedObjectDecoder
        get() {
            require(this is DefaultReadContext)
            return this.sharedObjectDecoder
        }
}
