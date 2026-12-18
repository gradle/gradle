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

import org.gradle.api.internal.artifacts.ivyservice.projectmodule.BuildTreeLocalComponentProvider
import org.gradle.configuration.ProjectConfigurationDeferral
import org.gradle.internal.build.RootBuildState
import org.gradle.internal.cc.impl.ConfigurationCacheBuildTreeIO
import org.gradle.internal.cc.impl.ConfigurationCacheStateFile
import org.gradle.internal.cc.impl.serialize.SharedClassLoaderScopes
import org.gradle.internal.component.local.model.LocalComponentGraphResolveState
import org.gradle.internal.component.local.model.LocalComponentGraphResolveStateFactory
import org.gradle.internal.extensions.core.serviceOf
import org.gradle.internal.serialize.graph.IsolateOwner
import org.gradle.internal.serialize.graph.StringDecoder
import org.gradle.internal.serialize.graph.StringEncoder
import org.gradle.util.Path
import java.io.Closeable


/**
 * The component metadata of root build projects, stored in a state file per project so that a reused project need not be configured.
 */
internal
class StoredMetadata(
    private val rootBuild: RootBuildState,
    private val cacheIO: ConfigurationCacheBuildTreeIO,
    private val isolateOwner: () -> IsolateOwner
) {

    class Written(val files: Map<String, String>, val unrestorable: Map<String, String>)

    /**
     * Writes the metadata of [projectPaths] to state files of [generation].
     */
    fun write(projectPaths: Collection<String>, generation: Int, workFile: ConfigurationCacheStateFile, stringEncoder: StringEncoder): Written {
        val componentProvider = rootBuild.mutableModel.serviceOf<BuildTreeLocalComponentProvider>()
        val files = sortedMapOf<String, String>()
        val unrestorable = sortedMapOf<String, String>()
        for (projectPath in projectPaths) {
            val project = rootBuild.projects.getProject(Path.path(projectPath))
            val component = componentProvider.getComponent(project.identity, project.owner.identityPath)
            val reason = project.fromMutableState { ProducerMetadataCodec.unsupportedReasonOf(component) }
            if (reason != null) {
                unrestorable[projectPath] = reason
                continue
            }
            val fileName = fileName(projectPath, generation)
            val file = workFile.relatedStateFile(Path.path(fileName))
            val encoder = cacheIO.encoderFor(file.stateType, file::outputStream)
            (encoder as Closeable).use {
                project.applyToMutableState { codec.write(encoder, component, stringEncoder) }
            }
            files[projectPath] = fileName
        }
        return Written(files, unrestorable)
    }

    fun read(file: ConfigurationCacheStateFile, stringDecoder: StringDecoder, sharedScopes: SharedClassLoaderScopes): LocalComponentGraphResolveState {
        val decoder = cacheIO.decoderFor(file.stateType, file::inputStream)
        return (decoder as Closeable).use {
            codec.read(decoder, stringDecoder, sharedScopes)
        }
    }

    private
    fun fileName(projectPath: String, generation: Int): String =
        // Node files are named after projects, and a project name rarely starts with '@'
        ":@metadata$generation" + if (projectPath == ":") "" else projectPath

    private
    val codec by lazy {
        ProducerMetadataCodec(isolateOwner(), cacheIO, rootBuild.mutableModel.serviceOf<LocalComponentGraphResolveStateFactory>(), ::taskOrPlaceholderFor)
    }

    private
    fun taskOrPlaceholderFor(taskPath: String): Any {
        val path = Path.path(taskPath)
        rootBuild.mutableModel.serviceOf<ProjectConfigurationDeferral>().placeholderFor(path)?.let {
            return it
        }
        val project = rootBuild.projects.getProject(path.parent!!)
        project.ensureConfigured()
        return project.mutableModel.tasks.getByName(path.name!!)
    }
}
