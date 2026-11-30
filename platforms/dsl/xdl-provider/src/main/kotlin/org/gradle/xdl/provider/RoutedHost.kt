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

import org.gradle.api.initialization.dsl.ScriptHandler
import org.gradle.api.internal.GeneratedSubclasses
import org.gradle.api.internal.SettingsInternal
import org.gradle.api.internal.initialization.ClassLoaderScope
import org.gradle.api.internal.initialization.ScriptHandlerInternal
import org.gradle.api.internal.plugins.PluginManagerInternal
import org.gradle.plugin.management.internal.PluginRequestInternal
import java.io.File

/**
 * The [XdlApply.SettingsHost] of a routed build ([XdlScriptPluginFactory]), in which the provider takes the place of
 * Gradle's processing of the settings script. The factory builds it with the script handler and the target scope that
 * Gradle passes to the factory. This host hands the state of the build to the [XdlSchemaRegistryHolder] service.
 */
internal class RoutedHost(
    private val holder: XdlSchemaRegistryHolder,
    private val scriptHandler: ScriptHandler,
    private val targetScope: ClassLoaderScope,
) : XdlApply.SettingsHost {

    /**
     * The environment of the script handler and the target scope of the settings script, for any [requests]. The chain
     * then exports to the settings scope and locks it also when no plugin is declared. Gradle's processing of a
     * settings script does the same (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.6).
     */
    override fun chainEnvironment(settings: SettingsInternal, requests: List<PluginRequestInternal>): XdlApply.ChainEnvironment =
        XdlApply.ChainEnvironment(scriptHandler as ScriptHandlerInternal, targetScope)

    override fun loadCarriers(settings: SettingsInternal, pluginJars: List<File>): XdlApply.CarrierSet? {
        // The classes that Gradle loaded for the applied plugins, with the export classloader of the target scope.
        // These classes and the provider resolve the SPI to the same classes, since `org.gradle.api.xdl` is in Gradle's
        // core classloader.
        val carriers = settings.services.get(PluginManagerInternal::class.java)
            .pluginContainer
            .map { GeneratedSubclasses.unpackType(it) }
        if (carriers.isEmpty()) return null
        return XdlApply.CarrierSet(carriers, targetScope.exportClassLoader)
    }

    override fun storeState(settings: SettingsInternal, state: XdlBuildState) = holder.freeze(state)
}
