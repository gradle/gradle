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
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.services.internal.BuildServiceDetails
import org.gradle.api.services.internal.BuildServiceRegistryInternal
import org.gradle.internal.build.BuildIdentity
import org.gradle.internal.cc.impl.ConfigurationCacheBuildTreeIO
import org.gradle.internal.cc.impl.ConfigurationCacheStateFile
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.internal.extensions.stdlib.uncheckedCast
import org.gradle.internal.serialize.graph.IsolateOwner
import org.gradle.internal.serialize.graph.readList
import org.gradle.internal.serialize.graph.readNonNull
import org.gradle.internal.serialize.graph.withIsolate
import org.gradle.internal.serialize.graph.writeCollection
import org.gradle.internal.service.scopes.Scope
import org.gradle.internal.service.scopes.ServiceScope
import org.gradle.util.Path
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap


/**
 * Collects the shared build services whose registration a store encodes as resolved.
 */
@ServiceScope(Scope.BuildTree::class)
internal
class EncodedBuildServices {

    @Volatile
    private
    var isRecording = false

    private
    val services = ConcurrentHashMap<Pair<Path, String>, BuildServiceDetails<*, *>>()

    fun record(details: BuildServiceDetails<*, *>) {
        if (isRecording) {
            services.putIfAbsent(details.buildIdentity.buildPath to details.name, details)
        }
    }

    fun <T> recording(action: () -> T): Pair<T, List<BuildServiceDetails<*, *>>> {
        services.clear()
        isRecording = true
        try {
            val result = action()
            return result to services.values.toList()
        } finally {
            isRecording = false
            services.clear()
        }
    }
}


/**
 * The registrations of the shared build services that the stored work uses, one state file per build.
 *
 * Loading registers them before any node or root state decodes a service, so the copies inlined in node files register nothing.
 * Without the table the first node file decoded would decide the registration, and node files of reused projects still have
 * what was registered when they were written.
 */
internal
object BuildServiceTable {

    fun write(cacheIO: ConfigurationCacheBuildTreeIO, file: ConfigurationCacheStateFile, owner: IsolateOwner, services: Collection<BuildServiceDetails<*, *>>) {
        val encoder = cacheIO.encoderFor(file.stateType, file::outputStream)
        (encoder as Closeable).use {
            cacheIO.runWriteOperation(encoder) { codecs ->
                withIsolate(owner, codecs.userTypesCodec()) {
                    writeCollection(services) { details ->
                        write(details.buildIdentity)
                        writeString(details.name)
                        writeClass(details.implementationType)
                        write(details.parameters)
                        writeInt(details.maxUsages)
                    }
                }
            }
        }
    }

    fun read(cacheIO: ConfigurationCacheBuildTreeIO, file: ConfigurationCacheStateFile, owner: IsolateOwner): List<BuildServiceDetails<*, *>> {
        val decoder = cacheIO.decoderFor(file.stateType, file::inputStream)
        return (decoder as Closeable).use {
            cacheIO.runReadOperation(decoder) { codecs ->
                withIsolate(owner, codecs.userTypesCodec()) {
                    readList {
                        val buildIdentity = readNonNull<BuildIdentity>()
                        val name = readString()
                        val implementationType = readClass().uncheckedCast<Class<BuildService<BuildServiceParameters>>>()
                        val parameters = readNonNull<BuildServiceParameters>()
                        val maxUsages = readInt()
                        BuildServiceDetails(buildIdentity, name, implementationType, parameters, maxUsages.takeIf { it >= 0 })
                    }
                }
            }
        }
    }

    fun register(gradle: GradleInternal, services: List<BuildServiceDetails<*, *>>) {
        val registry = gradle.serviceOf<BuildServiceRegistryInternal>()
        for (details in services) {
            registry.registerIfAbsent(details.name, details.implementationType.uncheckedCast(), details.parameters, details.maxUsages)
        }
    }

    /**
     * Writes a table for each build that has [services], and returns the file names by build path.
     */
    fun writeTables(
        cacheIO: ConfigurationCacheBuildTreeIO,
        workFile: ConfigurationCacheStateFile,
        owner: IsolateOwner,
        services: Collection<BuildServiceDetails<*, *>>,
        generation: Int
    ): Map<String, String> =
        services.groupBy { it.buildIdentity.buildPath }.toSortedMap(compareBy { it.asString() }).entries.associate { (buildPath, servicesOfBuild) ->
            val fileName = fileName(buildPath, generation)
            write(cacheIO, workFile.relatedStateFile(Path.path(fileName)), owner, servicesOfBuild.sortedBy { it.name })
            buildPath.asString() to fileName
        }

    private
    fun fileName(buildPath: Path, generation: Int): String =
        ":@services$generation" + if (buildPath == Path.ROOT) "" else buildPath.asString()
}
