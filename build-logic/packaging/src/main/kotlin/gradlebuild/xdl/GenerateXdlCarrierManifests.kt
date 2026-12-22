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

package gradlebuild.xdl

import gradlebuild.basics.PublicApi
import gradlebuild.basics.util.ReproduciblePropertiesWriter
import gradlebuild.packaging.NO_KOTLIN_DSL_EXTENSIONS_MARKER
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.util.Properties
import javax.lang.model.SourceVersion

/**
 * Writes the manifest resources for every plugin carrier in the module. A plugin carrier is an
 * `.xdl` under `src/main/xdl/` that declares a top-level `plugin { }` block; its id is the file
 * name (the same convention `xdl-gradle-plugin` uses to register the plugin), so a module can
 * carry several ecosystem plugins without listing any id. For each carrier this emits:
 *
 * - `META-INF/gradle-plugins/<id>.properties` — the standard Gradle plugin descriptor binding the
 *   id to its implementation class. Distribution ecosystem modules don't apply `java-gradle-plugin`
 *   (that is the external plugin-development plugin, unused for bundled plugins), so the descriptor
 *   `java-gradle-plugin` would otherwise synthesize from the `gradlePlugin {}` extension is written
 *   here instead, matching how every other Gradle bundled plugin ships a hand-authored descriptor.
 * - the [NO_KOTLIN_DSL_EXTENSIONS_MARKER] opt-out (once per module): the carrier's plugin ids must
 *   not become generated Kotlin DSL accessors; distribution-BUILD metadata the runtime never reads.
 *
 * Outside the jar, it also writes [companionModulesFile]: each carrier's plugin id mapped to the
 * published schema library coordinates that core plugin resolution injects into the settings
 * classpath when the plugin is requested (resolved at the distribution version from the
 * image-embedded Maven repository). The distribution build merges these files into the
 * `distribution-companion-modules.properties` of `gradle-runtime-api-info`, which a daemon reads
 * once, so core plugin resolution never consults the descriptors for them.
 *
 * The implementation class mirrors `xdl-gradle-plugin`'s own resolution
 * (`xdl.gradleplugin.internal.PluginRegistrationReader` / `CarrierNaming`): the `implementationClass`
 * symbol declared in the `plugin { }` block if present, else the deterministically-named generated
 * carrier. The two must stay identical so the `java-gradle-plugin` path (external authors) and this
 * distribution path can never disagree on a carrier's entry point. [carrierFqn] re-implements
 * `CarrierNaming`'s rule, since build-logic cannot depend on `:xdl-plugins`; the
 * `DeclarativePluginsDistributionIntegrationTest` pins the FQN end-to-end so the two cannot drift.
 */
@DisableCachingByDefault(because = "Not worth caching")
abstract class GenerateXdlCarrierManifests : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val carrierFiles: ConfigurableFileCollection

    @get:Input
    abstract val schemaModules: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:OutputFile
    abstract val companionModulesFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val root = outputDir.get().asFile
        root.deleteRecursively()
        val descriptorsDir = root.resolve("META-INF/gradle-plugins")
        descriptorsDir.mkdirs()

        val companionModules = schemaModules.get().joinToString(",") { "org.gradle:$it" }
        val carriers = carrierFiles.files
            .filter { it.name.endsWith(".xdl") }
            .map { it to it.readText() }
            .filter { (_, text) -> PLUGIN_BLOCK.containsMatchIn(text) }
        val companions = Properties()
        carriers.forEach { (carrier, text) ->
            val pluginId = carrier.name.removeSuffix(".xdl")

            // The carrier is always generated at its derived package, whatever the descriptor's
            // implementationClass. A built-in plugin ships in the distribution, so a carrier in a public Gradle API
            // package would surface in the public-API javadoc and be checked as public API — which it is not. Fail
            // the build of the ecosystem so its author picks an id whose carrier package is not public API.
            val carrierPackage = carrierFqn(pluginId).substringBeforeLast('.')
            if (PublicApi.isPublicApiPackage(carrierPackage)) {
                throw GradleException(
                    "The built-in plugin id '$pluginId' derives a carrier in package '$carrierPackage', which is a " +
                        "public Gradle API package. Pick an id whose carrier package is not public API — e.g. not " +
                        "under org.gradle.api.*, org.gradle.jvm.*, org.gradle.plugins.*, etc."
                )
            }

            val implementationClass = IMPLEMENTATION_CLASS.find(text)?.groupValues?.get(1) ?: carrierFqn(pluginId)
            val descriptor = Properties().apply {
                setProperty("implementation-class", implementationClass)
            }
            ReproduciblePropertiesWriter.store(descriptor, descriptorsDir.resolve("$pluginId.properties"))
            companions.setProperty(pluginId, companionModules)
        }
        ReproduciblePropertiesWriter.store(companions, companionModulesFile.get().asFile)
        if (carriers.isNotEmpty()) {
            root.resolve(NO_KOTLIN_DSL_EXTENSIONS_MARKER).apply {
                parentFile.mkdirs()
                writeText("")
            }
        }
    }

    internal companion object {
        val PLUGIN_BLOCK = Regex("""(?m)^\s*plugin\s*\{""")

        /** A `plugin { implementationClass :some.Fqn }` override; the value is an XDL symbol (`:Fqn`). */
        val IMPLEMENTATION_CLASS = Regex("""(?m)^\s*implementationClass\s+:\s*([\w.]+)""")

        /**
         * The generated carrier FQN for a plugin id, re-implementing `xdl.gradleplugin.internal.CarrierNaming`: a
         * package of the id's `.`-segments each escaped to a legal Java identifier plus an `xdl` marker, and a class
         * named after the id's last segment. So `org.gradle.declarative-plugins` gives
         * `org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin`. Build-logic cannot depend on `:xdl-plugins`,
         * so this copy must stay in step with `CarrierNaming` (the distribution integ test pins it).
         */
        fun carrierFqn(pluginId: String): String {
            val pkg = pluginId.split('.').filter { it.isNotEmpty() }
                .joinToString(separator = ".", postfix = ".xdl") { escapeSegment(it) }
            val pascal = pluginId.substringAfterLast('.').split('-', '_').filter { it.isNotEmpty() }
                .joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
            val simpleName = (pascal + "Plugin").let { if (it.first().isDigit()) "_$it" else it }
            return "$pkg.$simpleName"
        }

        /** A plugin-id segment escaped to a legal Java package identifier; see `CarrierNaming.escapeSegment`. */
        private fun escapeSegment(segment: String): String {
            val prefix = when {
                SourceVersion.isKeyword(segment, SourceVersion.RELEASE_17) -> "\$k\$"
                segment.firstOrNull()?.isDigit() == true -> "\$n\$"
                else -> ""
            }
            return prefix + segment.replace("-", "\$h\$")
        }
    }
}
