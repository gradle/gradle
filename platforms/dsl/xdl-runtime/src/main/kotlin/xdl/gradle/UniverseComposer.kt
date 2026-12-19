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

package xdl.gradle

import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.xdl.internal.UniverseComposition
import xdl.classpath.ProjectOwner
import xdl.classpath.SchemaRoot
import xdl.gradle.defaults.PluginContribution
import java.io.File

/**
 * The composer of a build's schema universe, a [UniverseComposition]. The modules that depend on this one compose a
 * universe with [compose] at settings time. They compose one from the live settings state too, when the settings
 * evaluation froze none. The two compositions then differ only in their inputs.
 *
 * The design is `platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md`,
 * "The universe composition and the sync/LSP hand-off".
 */
object UniverseComposer {

    /**
     * The composition of [schemaRoots], [appliedBuilds] and [pluginDefaults], with the bootstrap schemas of
     * [BootstrapSchemas] as text ([UniverseComposition.getBootstrapSchemas]).
     */
    fun compose(
        schemaRoots: List<SchemaRoot> = emptyList(),
        appliedBuilds: List<AppliedBuildRef> = emptyList(),
        pluginDefaults: List<PluginContribution> = emptyList(),
    ): UniverseCompositionData = UniverseCompositionData(
        bootstrapSchemas = BootstrapSchemas.all().map { BootstrapSchemaData(it.documentName, it.source) },
        classpathRoots = schemaRoots.map { root ->
            ClasspathRootData(
                directory = root.directory,
                owner = root.owner,
                owningBuildPath = root.project?.buildPath,
                owningProjectPath = root.project?.projectPath,
            )
        },
        appliedBuilds = appliedBuilds.toList(),
        pluginDefaults = pluginDefaults.map { it.toEntry() },
    )

    /**
     * The project components of the settings plugin classpath [classpath], transitively, from its resolution result;
     * see [UniverseComposition.getAppliedBuilds].
     */
    fun appliedBuildRefs(classpath: Configuration): List<AppliedBuildRef> =
        classpath.incoming.resolutionResult.allComponents
            .mapNotNull { component ->
                (component.id as? ProjectComponentIdentifier)?.let { AppliedBuildRef(it.build.buildPath, it.projectPath) }
            }
            .distinct()

    /**
     * A copy of [composition] in the classes of this module's classloader. The call reads every member of [composition]
     * and of its entries. A caller that guards it against the `LinkageError` of a version skew then guards every read
     * of the composition.
     */
    fun materialize(composition: UniverseComposition): UniverseCompositionData = UniverseCompositionData(
        bootstrapSchemas = composition.bootstrapSchemas.map { BootstrapSchemaData(it.documentName, it.source) },
        classpathRoots = composition.classpathRoots.map {
            ClasspathRootData(it.directory, it.owner, it.owningBuildPath, it.owningProjectPath)
        },
        appliedBuilds = composition.appliedBuilds.map { AppliedBuildRef(it.buildPath, it.projectPath) },
        pluginDefaults = composition.pluginDefaults.map {
            PluginDefaultEntryData(it.pluginId, it.defaults, it.presets, it.dependsOn)
        },
    )
}

/**
 * The [UniverseComposition] of [UniverseComposer]. Its classes are in an `xdl.*` package, and on the other side of the
 * hand-off a class of such a package is another `Class`. A consumer there reads it only through the interfaces of
 * [UniverseComposition] (see there).
 */
data class UniverseCompositionData(
    private val bootstrapSchemas: List<UniverseComposition.BootstrapSchema>,
    private val classpathRoots: List<UniverseComposition.ClasspathRootEntry>,
    private val appliedBuilds: List<UniverseComposition.AppliedBuildEntry>,
    private val pluginDefaults: List<UniverseComposition.PluginDefaultEntry>,
) : UniverseComposition {

    override fun getBootstrapSchemas() = bootstrapSchemas
    override fun getClasspathRoots() = classpathRoots
    override fun getAppliedBuilds() = appliedBuilds
    override fun getPluginDefaults() = pluginDefaults

    /**
     * This composition with [contributions] as its plugin defaults. The settings evaluation composes the other members
     * first, and reads the contributions from the carriers when they have loaded ([UniverseComposer]).
     */
    fun withPluginDefaults(contributions: List<PluginContribution>): UniverseCompositionData =
        copy(pluginDefaults = contributions.map { it.toEntry() })
}

data class BootstrapSchemaData(
    private val documentName: String,
    private val source: String,
) : UniverseComposition.BootstrapSchema {
    override fun getDocumentName() = documentName
    override fun getSource() = source
}

data class ClasspathRootData(
    private val directory: File,
    private val owner: String?,
    private val owningBuildPath: String?,
    private val owningProjectPath: String?,
) : UniverseComposition.ClasspathRootEntry {
    override fun getDirectory() = directory
    override fun getOwner() = owner
    override fun getOwningBuildPath() = owningBuildPath
    override fun getOwningProjectPath() = owningProjectPath
}

data class AppliedBuildRef(
    private val buildPath: String,
    private val projectPath: String,
) : UniverseComposition.AppliedBuildEntry {
    override fun getBuildPath() = buildPath
    override fun getProjectPath() = projectPath
}

data class PluginDefaultEntryData(
    private val pluginId: String,
    private val defaults: String,
    private val presets: String,
    private val dependsOn: List<String>,
) : UniverseComposition.PluginDefaultEntry {
    override fun getPluginId() = pluginId
    override fun getDefaults() = defaults
    override fun getPresets() = presets
    override fun getDependsOn() = dependsOn
}

private fun PluginContribution.toEntry(): PluginDefaultEntryData =
    PluginDefaultEntryData(pluginId = pluginId, defaults = defaults, presets = presets, dependsOn = dependsOn)

/**
 * The [SchemaRoot] of this entry, in the classes of this module's classloader.
 *
 * @throws IllegalStateException when the entry has an owning build path and no owning project path.
 */
fun UniverseComposition.ClasspathRootEntry.toSchemaRoot(): SchemaRoot = SchemaRoot(
    directory = directory,
    owner = owner,
    project = owningBuildPath?.let { ProjectOwner(it, checkNotNull(owningProjectPath)) },
)
