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

import org.gradle.api.GradleException
import org.gradle.api.initialization.dsl.ScriptHandler
import org.gradle.api.internal.SettingsInternal
import org.gradle.api.internal.initialization.ClassLoaderScope
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.problems.Problems
import org.gradle.configuration.ScriptPlugin
import org.gradle.configuration.ScriptPluginFactory
import org.gradle.groovy.scripts.ScriptSource
import javax.inject.Inject

/**
 * The provider of the `.gradle.xdl` scripts in a routed build, a build of a Gradle distribution that routes these
 * scripts to this class. Gradle creates it by its name, and injects its parameters from the services of the build. It
 * evaluates a settings script by [XdlApply.applySettings] with a [RoutedHost], and a project script by
 * [XdlApply.applyProject] (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.5 and §7).
 */
@Suppress("unused") // Only a string in Gradle's `ScriptingLanguages` names this class.
internal class XdlScriptPluginFactory @Inject constructor(
    private val holder: XdlSchemaRegistryHolder,
    private val problems: Problems,
) : ScriptPluginFactory {

    override fun create(
        scriptSource: ScriptSource,
        scriptHandler: ScriptHandler,
        targetScope: ClassLoaderScope,
        baseScope: ClassLoaderScope,
        topLevelScript: Boolean,
    ): ScriptPlugin = object : ScriptPlugin {

        override fun getSource(): ScriptSource = scriptSource

        override fun apply(target: Any) {
            val apply = XdlApply(XdlProblems(problems))
            when (target) {
                is SettingsInternal -> {
                    // The settings scope stays open into the apply, until the plugin chain exports the plugin
                    // classpath to it and locks it. The lock after the apply has no effect, since the chain runs
                    // with or without a declared plugin (see `RoutedHost`).
                    apply.applySettings(
                        target,
                        scriptSource.fileName ?: XdlApply.SETTINGS_FILE,
                        scriptSource.resource.text,
                        RoutedHost(holder, scriptHandler, targetScope),
                    )
                    targetScope.lock()
                }
                is ProjectInternal -> {
                    // A project script adds nothing to its scope, since it has no `buildscript` block and may
                    // declare no plugin (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §7). The factory
                    // locks the scope before the reactions run, as Gradle's `PluginRequestApplicator` locks the
                    // scope of a build script before its body runs. A plugin id that the plugin registry does not find
                    // then fails with `UnknownPluginException`.
                    //
                    // Deliberate: the reactions do not run with the scope open. Under Gradle's strict checks of scopes
                    // (`org.gradle.classloaderscope.strict`), such a plugin id would fail instead with
                    // "Attempt to define scope class loader before scope is locked".
                    targetScope.lock()
                    val documentName = scriptSource.fileName ?: XdlApply.BUILD_FILE
                    val state = XdlApply.requireState(holder.frozen(), documentName)
                    apply.applyProject(
                        target,
                        state,
                        state.projectConfiguration(target.path),
                        documentName,
                        scriptSource.resource.text,
                    )
                }
                else -> throw GradleException(
                    "${scriptSource.fileName}: xdl scripts are not supported for ${target::class.java.name} targets"
                )
            }
        }
    }
}
