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

package xdl.gradle.defaults

import org.gradle.api.xdl.PluginDefaults

/**
 * The defaults contribution of one applied plugin: the members of the [PluginDefaults] of its carrier, each as the
 * annotation holds it. A composition holds the same values as its plugin defaults ([xdl.gradle.UniverseComposer]).
 *
 * Deliberate: it holds text, and no type of `:xdl-defaults`. The modules that depend on this one map it to the
 * contributions of the plugin layer, so that this module does not depend on `:xdl-defaults`.
 */
data class PluginContribution(
    val pluginId: String,
    val defaults: String,
    val dependsOn: List<String>,
    val presets: String = "",
)

/**
 * The reader of the [PluginDefaults] of carrier classes. A caller passes the carriers of the applied plugins, which
 * limits the defaults to those plugins (see [PluginDefaults]).
 */
object PluginContributions {

    /**
     * The contributions of [carriers], in their order. A carrier with no [PluginDefaults], a plugin written by hand,
     * has none.
     */
    fun extract(carriers: Iterable<Class<*>>): List<PluginContribution> =
        carriers.mapNotNull { carrier ->
            carrier.getAnnotation(PluginDefaults::class.java)?.let {
                PluginContribution(it.pluginId, it.defaults, it.dependsOn.toList(), it.presets)
            }
        }
}
