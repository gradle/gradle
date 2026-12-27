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

package gradlebuild.packaging.tasks

import gradlebuild.basics.util.ReproduciblePropertiesWriter
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.Properties


/**
 * Merges the companion modules files of the distribution's plugin modules (variant
 * `distributionCompanionModulesElements`, see `gradlebuild.xdl-builtin-ecosystem`) into the
 * `distribution-companion-modules.properties` of `gradle-runtime-api-info`: each plugin id mapped to
 * the comma-separated `group:name` coordinates that core plugin resolution adds to the script
 * classpath of a build that requests the plugin. Empty in a distribution whose plugins declare none.
 */
@CacheableTask
abstract class MergeDistributionCompanionModules : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val companionModulesFiles: ConfigurableFileCollection

    @get:OutputFile
    abstract val manifestFile: RegularFileProperty

    @TaskAction
    fun merge() {
        val merged = Properties()
        val origins = mutableMapOf<String, File>()
        for (file in companionModulesFiles.files.sortedBy { it.path }) {
            val properties = Properties().apply { file.inputStream().use { load(it) } }
            for (pluginId in properties.stringPropertyNames()) {
                origins.put(pluginId, file)?.let { previous ->
                    throw GradleException("Plugin '$pluginId' declares companion modules in both $previous and $file.")
                }
                val modules = properties.getProperty(pluginId)
                modules.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { module ->
                    require(module.split(':').let { it.size == 2 && it.all(String::isNotEmpty) }) {
                        "Invalid companion module '$module' of plugin '$pluginId' in $file; expected 'group:name'."
                    }
                }
                merged.setProperty(pluginId, modules)
            }
        }
        ReproduciblePropertiesWriter.store(merged, manifestFile.get().asFile)
    }
}
