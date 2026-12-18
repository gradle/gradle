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

import org.gradle.api.internal.GradleInternal
import org.gradle.api.services.internal.BuildServiceDetails
import org.gradle.internal.cc.impl.ConfigurationCacheStateFile
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.codecs.core.WorkGraphIndex
import org.gradle.internal.serialize.codecs.core.WorkGraphIndexSerializer.readWorkGraphIndex
import org.gradle.internal.serialize.codecs.core.WorkGraphIndexSerializer.writeWorkGraphIndex
import org.gradle.internal.serialize.graph.IsolateOwner
import org.gradle.util.Path


/**
 * Collects the [WorkGraphIndex] of the root build while the work graph is stored, and provides it while the work graph is loaded.
 */
internal
class IndexedWorkGraph(
    val toRead: WorkGraphIndex?,
    /** Registers the stored table of shared build services of a build, see [BuildServiceTable]. */
    val registerBuildServices: (GradleInternal, IsolateOwner) -> Unit = { _, _ -> }
) {
    var written: WorkGraphIndex? = null
    var isOnlyRootBuildWithWork: Boolean = false

    /** The shared build services that the store encoded as resolved. */
    var encodedBuildServices: List<BuildServiceDetails<*, *>> = emptyList()
}


/**
 * What a partial update needs to know about a stored entry, besides the state files.
 * The [index] comes first in the file, so loading can read it without the rest.
 */
internal
data class IncrementalEntry(
    val index: WorkGraphIndex,
    /** The state file of the [BuildServiceTable] of each build, by build path. */
    val buildServiceFiles: Map<String, String>,
    val isOnlyRootBuildWithWork: Boolean,
    /** Fingerprints of what each project that other projects observed publishes, by project identity path. */
    val facts: Map<String, String>,
    /** The state of each project with work that the root state stream stores, by project identity path. */
    val projectRecords: Map<String, String>,
    /** Build-scoped registrations the root state stream stores, see [BuildScopedRecord]. */
    val buildScopedRecord: BuildScopedRecord,
    /** Fingerprints of what the class loader scope of each project with child projects exports to them. */
    val classLoaderExports: Map<String, String>,
    /** What publishing in other projects can see of each project, see [ProjectPublications]. */
    val publications: Map<String, String>,
    /** The group and version of each project. A partial update keeps them, as a change of [publications] makes it fall back. */
    val moduleIds: Map<String, List<String>>,
    /** The task names of each project with work. */
    val taskNames: Map<String, List<String>>,
    /** The task names that scheduled tasks look up in other projects, as `buildNeeded` does. */
    val lookedUpTaskNames: List<String>,
    /** The implementation type of each shared build service of the root build, by name. */
    val buildServices: Map<String, String>,
    /** The state file with the stored metadata of each observed project, see [ProducerMetadataCodec]. */
    val metadataFiles: Map<String, String>,
    /** Why the metadata of an observed project was not stored. */
    val unrestorableMetadata: Map<String, String>,
    /** The projects that each project observed, as a consumer of their metadata. */
    val observations: Map<String, List<String>>,
    /** The projects that the build observed without a consuming project; their facts must not change in a partial update. */
    val buildObservedProjects: List<String>,
    /** The system property changes of each project, see [SystemPropertyChanges]. */
    val systemPropertyChanges: Map<String, List<String>>
)


internal
class BuildScopedRecord(
    val buildEventListeners: List<String>,
    val flowActions: List<String>
)


internal
fun ConfigurationCacheStateFile.incrementalEntryFile(): ConfigurationCacheStateFile =
    relatedStateFile(Path.path("index"))


internal
fun Encoder.writeIncrementalEntry(entry: IncrementalEntry) {
    writeWorkGraphIndex(entry.index)
    writeStringMap(entry.buildServiceFiles)
    writeBoolean(entry.isOnlyRootBuildWithWork)
    writeStringMap(entry.facts)
    writeStringMap(entry.projectRecords)
    writeStringList(entry.buildScopedRecord.buildEventListeners)
    writeStringList(entry.buildScopedRecord.flowActions)
    writeStringMap(entry.classLoaderExports)
    writeStringMap(entry.publications)
    writeStringListMap(entry.moduleIds)
    writeStringListMap(entry.taskNames)
    writeStringList(entry.lookedUpTaskNames)
    writeStringMap(entry.buildServices)
    writeStringMap(entry.metadataFiles)
    writeStringMap(entry.unrestorableMetadata)
    writeStringListMap(entry.observations)
    writeStringList(entry.buildObservedProjects)
    writeStringListMap(entry.systemPropertyChanges)
}


internal
fun Decoder.readIncrementalEntry(): IncrementalEntry {
    val index = readWorkGraphIndex()
    return IncrementalEntry(
        index,
        readStringMap(),
        readBoolean(),
        readStringMap(),
        readStringMap(),
        BuildScopedRecord(readStringList(), readStringList()),
        readStringMap(),
        readStringMap(),
        readStringListMap(),
        readStringListMap(),
        readStringList(),
        readStringMap(),
        readStringMap(),
        readStringMap(),
        readStringListMap(),
        readStringList(),
        readStringListMap()
    )
}


/**
 * Reads what loading needs: the index and the files of the build service tables.
 */
internal
fun Decoder.readIndexOfIncrementalEntry(): Pair<WorkGraphIndex, Map<String, String>> =
    readWorkGraphIndex() to readStringMap()


private
fun Encoder.writeStringMap(map: Map<String, String>) {
    writeSmallInt(map.size)
    for ((key, value) in map) {
        writeString(key)
        writeString(value)
    }
}


private
fun Decoder.readStringMap(): Map<String, String> =
    LinkedHashMap<String, String>().apply {
        repeat(readSmallInt()) {
            put(readString(), readString())
        }
    }


private
fun Encoder.writeStringListMap(map: Map<String, List<String>>) {
    writeSmallInt(map.size)
    for ((key, value) in map) {
        writeString(key)
        writeStringList(value)
    }
}


private
fun Decoder.readStringListMap(): Map<String, List<String>> =
    LinkedHashMap<String, List<String>>().apply {
        repeat(readSmallInt()) {
            put(readString(), readStringList())
        }
    }


private
fun Encoder.writeStringList(list: List<String>) {
    writeSmallInt(list.size)
    list.forEach(::writeString)
}


private
fun Decoder.readStringList(): List<String> =
    List(readSmallInt()) { readString() }
