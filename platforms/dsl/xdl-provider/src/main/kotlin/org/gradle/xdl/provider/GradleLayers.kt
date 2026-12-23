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

package org.gradle.xdl.provider

import xdl.defaults.AuthorityOrder
import xdl.defaults.ContributorId
import xdl.defaults.Layers
import xdl.defaults.LayerId

/**
 * The layers of the defaults composition in a Gradle build, with the authority order of the plugin layer
 * (`docs/specs/composable-defaults-spec.md` §2). `:xdl-defaults` composes over any labels of layers, and [XdlApply]
 * passes these to [xdl.defaults.DefaultsComposer.resolve].
 *
 * Of the ladder of §2, only the four layers that rules contribute to are here. Below them, a `schema` default is the
 * default that a property declares, which `:xdl-eval` applies. Above them, a `config` value is one written in the
 * configuration.
 */
internal object GradleLayers {
    // TODO: Fold the defaults of the init scripts at this layer (`docs/specs/composable-defaults-spec.md` §11). Today
    // no source contributes to it.
    val INIT = LayerId("init")
    val PROJECT = LayerId("project")
    val SETTINGS = LayerId("settings")
    val PLUGIN = LayerId("plugin")

    val LADDER: Layers = Layers.of(lowestToHighest = listOf(PLUGIN, SETTINGS, PROJECT, INIT))

    /** The contributor to [layer] when one document contributes to it, as the settings file does to [SETTINGS]. */
    fun soleAuthor(layer: LayerId): ContributorId = ContributorId(layer.label)

    /**
     * The contributor to the [PLUGIN] layer of the applied plugin whose [org.gradle.api.xdl.PluginDefaults] declares
     * [pluginId]. It is also the plugin's node in the order of [pluginAuthority].
     */
    fun pluginAuthor(pluginId: String): ContributorId = ContributorId(pluginId)

    /**
     * The authority order of the plugin layer (`docs/specs/composable-defaults-spec.md` §2) over [dependencyGraph], the
     * [org.gradle.api.xdl.PluginDefaults.dependsOn] of each applied plugin by its id. It relates only the plugins of
     * [dependencyGraph].
     */
    fun pluginAuthority(dependencyGraph: Map<String, Set<String>>): AuthorityOrder =
        AuthorityOrder.reachability(authorityGraph(dependencyGraph))

    /**
     * A dependency cycle among the plugins of [dependencyGraph], in ids as [AuthorityOrder.findCycle] gives it, or null
     * when there is none. The plugins of a cycle are peers in [pluginAuthority], with no override order between their
     * defaults.
     */
    fun pluginCycle(dependencyGraph: Map<String, Set<String>>): List<String>? =
        AuthorityOrder.findCycle(authorityGraph(dependencyGraph))?.map { it.id }

    private fun authorityGraph(dependencyGraph: Map<String, Set<String>>): Map<ContributorId, Set<ContributorId>> =
        dependencyGraph.entries.associate { (from, tos) ->
            ContributorId(from) to tos.mapTo(LinkedHashSet()) { ContributorId(it) }
        }
}
