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

package xdl.gradleplugin.internal

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import xdl.data.ParseResult
import xdl.data.Parser
import java.io.File

/**
 * The `gradlePlugin` registrations of the descriptors directly in [Params.schemasDir], in the order of their file
 * names, read at the configuration of the plugin's build.
 *
 * Deliberate: it is a [ValueSource], and the plugin does not read the files itself. The configuration cache tracks the
 * value of a value source, and not the files that it reads. An edit of a descriptor that changes no registration then
 * keeps the cached configuration.
 */
abstract class PluginRegistrationsSource : ValueSource<List<PluginRegistration>, PluginRegistrationsSource.Params> {

    interface Params : ValueSourceParameters {
        val schemasDir: DirectoryProperty
    }

    override fun obtain(): List<PluginRegistration> {
        val dir = parameters.schemasDir.orNull?.asFile ?: return emptyList()
        return readRegistrations(dir)
    }

    private fun readRegistrations(schemasDir: File): List<PluginRegistration> =
        schemasDir.listFiles { f -> f.isFile && f.name.endsWith(PluginDescriptor.FILE_SUFFIX) }
            ?.sortedBy { it.name }
            ?.mapNotNull { readFile(it) }
            ?: emptyList()

    private fun readFile(file: File): PluginRegistration? {
        val pluginId = PluginDescriptor.pluginIdOf(file.name)
        // Deliberate: a descriptor that does not parse, or has no body, gives no registration, and does not fail the
        // configuration. The codegen task reports it, located.
        val parsed = Parser.parse(file.name, file.readText())
        if (parsed !is ParseResult.Valid) return null
        val body = PluginDescriptor.body(parsed.file) ?: return null
        return PluginRegistration(
            pluginId = pluginId,
            // See `PluginRegistration.implementationClass`.
            implementationClass = PluginDescriptor.implementationClassRef(body)?.value
                ?: CarrierNaming.carrierFqn(pluginId),
            displayName = PluginDescriptor.displayName(body),
            description = PluginDescriptor.description(body),
            tags = PluginDescriptor.tags(body),
        )
    }
}
