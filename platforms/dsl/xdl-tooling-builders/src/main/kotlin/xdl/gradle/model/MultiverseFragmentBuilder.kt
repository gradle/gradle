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

package xdl.gradle.model

import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.initialization.ProjectDescriptor
import org.gradle.api.initialization.dsl.ScriptHandler
import org.gradle.api.internal.GeneratedSubclasses
import org.gradle.api.internal.GradleInternal
import org.gradle.api.xdl.internal.UniverseComposition
import org.gradle.api.xdl.internal.UniverseCompositionHolder
import org.gradle.tooling.provider.model.ToolingModelBuilder
import xdl.classpath.SchemaArtifacts
import xdl.gradle.UniverseComposer
import xdl.gradle.defaults.PluginContributions
import xdl.lsp.manifest.BUILD_FILE
import xdl.lsp.manifest.KIND_BUILD_SCRIPTS
import xdl.lsp.manifest.ROLE_CONFIG
import xdl.lsp.manifest.ROLE_DEFAULTS
import xdl.lsp.manifest.SELECTOR_CONFIG_SCRIPTS
import xdl.lsp.manifest.SETTINGS_FILE
import xdl.lsp.manifest.LAYER_PROJECT
import xdl.lsp.manifest.LAYER_SETTINGS
import java.io.File

/**
 * The model builder of the build-scripts universe of a build ([MultiverseFragment]), by the rules of
 * `docs/specs/multiverse-manifest.md` §4. It builds the model of the root project of the build, and reads only that
 * project and the settings of the build. The members, the applied builds and the plugin defaults of the universe come
 * from the composition that the settings evaluation froze ([UniverseCompositionHolder]). The composition holds the
 * inputs from which the build assembled its registry.
 *
 * When the build froze no composition, or the builder cannot read it, the builder composes one from the live
 * settings state ([fallbackComposition]). The two compositions then differ only in their inputs ([UniverseComposer]).
 * A build with Groovy or Kotlin settings freezes none. Neither does a `buildSrc` with no settings script, or a build of
 * a distribution without the provider.
 *
 * Deliberate: the builder uses a frozen composition that holds nothing beyond the bootstrap schemas, and does not
 * fall back; see [UniverseCompositionHolder.composition].
 */
class MultiverseFragmentBuilder : ToolingModelBuilder {
    override fun canBuild(modelName: String): Boolean =
        modelName == MultiverseFragment::class.java.name

    override fun buildAll(modelName: String, project: Project): Any {
        // `project` is the root project of its build, the project that `CollectMultiverse` requests. Its build-tree
        // path is the path of the build, and its directory the root directory of the build.
        val composition = frozenComposition(project) ?: fallbackComposition(project)
        val buildScripts = UniverseData(
            kind = KIND_BUILD_SCRIPTS,
            buildPath = project.buildTreePath,
            buildRootDir = project.projectDir,
            projectPath = null,
            // The `config` selector and the two `defaults` selectors (`docs/specs/multiverse-manifest.md` §4.2). The
            // builder writes a `defaults` selector also when no script of its glob exists or holds rules. The selector
            // then covers the scripts and the rules that an author writes later, with no new sync.
            //
            // Deliberate: the `defaults` selectors do not come from the composition. The build reads its layers of
            // defaults from its scripts as it evaluates them, and not from the composition.
            selectors = listOf(
                SelectorData(
                    SELECTOR_CONFIG_SCRIPTS, project.projectDir, listOf("**/*.gradle.xdl"), ROLE_CONFIG,
                    paths = configScriptPaths(project),
                ),
                SelectorData(SELECTOR_CONFIG_SCRIPTS, project.projectDir, listOf(SETTINGS_FILE), ROLE_DEFAULTS, layer = LAYER_SETTINGS),
                SelectorData(SELECTOR_CONFIG_SCRIPTS, project.projectDir, listOf(BUILD_FILE), ROLE_DEFAULTS, layer = LAYER_PROJECT),
            ),
            members = buildScriptsMembers(composition),
            appliedBuilds = composition.appliedBuilds.map { AppliedBuildData(it.buildPath, it.projectPath) },
            // The builder leaves out the presets of each plugin (`UniverseComposition.PluginDefaultEntry.getPresets`),
            // since the format has no field for them (`docs/specs/multiverse-manifest.md` §4.4).
            pluginDefaults = composition.pluginDefaults.map { PluginDefaultData(it.pluginId, it.defaults, it.dependsOn) },
        )
        return FragmentData(listOf(buildScripts))
    }

    /**
     * The composition that the settings evaluation of the build of [project] froze in its [UniverseCompositionHolder],
     * or null. It is null when the build has no such service, as under a distribution without the provider. It is null
     * when the service holds no composition, as for a build whose settings script is not a `settings.gradle.xdl`. It is
     * null too when a read fails, such as with a `LinkageError` of a version skew of the hand-off types.
     *
     * The lookup by type finds the service of the distribution (see [UniverseCompositionHolder]). The function copies
     * the composition with [UniverseComposer.materialize] inside [bestEffort], which then guards every read of it.
     *
     * Deliberate: it calls `find`, and not `get`, which throws when the service is absent. A distribution without the
     * provider has no such service.
     */
    private fun frozenComposition(project: Project): UniverseComposition? = bestEffort(project, "composition hand-off") {
        val holder = (project.gradle as GradleInternal).services
            .find(UniverseCompositionHolder::class.java) as? UniverseCompositionHolder
        val composition = holder?.composition()?.let(UniverseComposer::materialize)
        project.logger.info(
            "xdl: build-scripts universe for {} from {}",
            project.buildTreePath, if (composition != null) "the frozen composition" else "fallback composition (no routed settings apply)",
        )
        composition
    }

    /**
     * A composition of the build of [project] from its live settings state, with [UniverseComposer.compose]. An input
     * that cannot be read is empty, and the universe is then a best effort. The inputs are:
     *
     * - the schema roots of the settings plugin classpath. They require `SchemaExtractionTransform`, which the settings
     *   evaluation of `.gradle.xdl` scripts registers. The library of an applied built-in ecosystem is one of them, as
     *   in a frozen composition (see [UniverseComposition.getClasspathRoots]);
     * - the applied builds, from the same classpath;
     * - the plugin defaults of every plugin applied to the settings, implied plugins included. These plugins are those
     *   whose carriers `RoutedHost.loadCarriers` in `:xdl-provider` reads.
     */
    private fun fallbackComposition(project: Project): UniverseComposition {
        val classpath = settingsPluginClasspath(project)
        return UniverseComposer.compose(
            schemaRoots = classpath?.let { cp ->
                bestEffort(project, "settings plugin schema roots") { SchemaArtifacts.schemaRoots(cp) }
            }.orEmpty(),
            appliedBuilds = classpath?.let { cp ->
                bestEffort(project, "applied closure") { UniverseComposer.appliedBuildRefs(cp) }
            }.orEmpty(),
            pluginDefaults = bestEffort(project, "plugin defaults") {
                val settings = (project.gradle as GradleInternal).settings
                PluginContributions.extract(settings.plugins.map { GeneratedSubclasses.unpackType(it) })
            }.orEmpty(),
        )
    }

    /**
     * The `paths` of the `config` selector (`docs/specs/multiverse-manifest.md` §4.2): the settings script and the
     * build script of each project of the build, where the file exists. Empty when the settings cannot be read.
     *
     * Deliberate: it reads the project descriptors of the settings, and does not walk the directory of the build. The
     * descriptors configure no project, and hold no project of a nested build, whose scripts a walk would find.
     */
    private fun configScriptPaths(project: Project): List<File> = bestEffort(project, "config script paths") {
        val settings = (project.gradle as GradleInternal).settings
        val out = LinkedHashSet<File>()
        File(settings.settingsDir, SETTINGS_FILE).takeIf { it.isFile }?.let { out += it }
        fun visit(descriptor: ProjectDescriptor) {
            File(descriptor.projectDir, BUILD_FILE).takeIf { it.isFile }?.let { out += it }
            descriptor.children.forEach(::visit)
        }
        visit(settings.rootProject)
        out.toList()
    }.orEmpty()

    /**
     * The settings plugin classpath of the build of [project], the `classpath` configuration of the settings script
     * handler. The settings evaluation of `.gradle.xdl` scripts applies its plugins on it. Null when the settings or
     * the configuration cannot be read, and then the bootstrap schemas are the only members of the universe.
     */
    private fun settingsPluginClasspath(project: Project): Configuration? = bestEffort(project, "settings plugin classpath") {
        (project.gradle as GradleInternal).settings.buildscript.configurations
            .findByName(ScriptHandler.CLASSPATH_CONFIGURATION)
    }

    /**
     * The result of [read], or null when [read] throws an `Exception` or a `LinkageError`. Logs an info line that names
     * [what] in that case. The failures it catches include:
     *
     * - the `IllegalStateException` of `GradleInternal.getSettings` before Gradle loads the settings;
     * - the failure to resolve the schema roots of a classpath with no schema transform registered;
     * - the `LinkageError` of a version skew of the hand-off types.
     *
     * Deliberate: a failed input leaves the universe without it, and does not fail the model request. The build does
     * not evaluate anything against its universe.
     *
     * Deliberate: any other `Error`, such as an `OutOfMemoryError`, propagates, and fails the model request rather than
     * leaving the universe without an input.
     */
    private fun <T> bestEffort(project: Project, what: String, read: () -> T): T? = try {
        read()
    } catch (e: Exception) {
        project.logger.info("xdl: {} unavailable for {} ({})", what, project.buildTreePath, e.toString())
        null
    } catch (e: LinkageError) {
        project.logger.info("xdl: {} unavailable for {} (API version skew: {})", what, project.buildTreePath, e.toString())
        null
    }
}
