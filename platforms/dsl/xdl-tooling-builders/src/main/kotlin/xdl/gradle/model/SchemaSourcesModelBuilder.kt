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
import org.gradle.api.Task
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.tooling.provider.model.ToolingModelBuilder
import xdl.classpath.ClasspathSchemaLoader
import xdl.classpath.PACKED_ROOT
import xdl.classpath.SchemaArtifacts
import xdl.lsp.manifest.KIND_PLUGIN_SOURCES
import xdl.lsp.manifest.MEMBER_KIND_DESCRIPTOR
import xdl.lsp.manifest.ROLE_GENERATED
import xdl.lsp.manifest.ROLE_LIBRARY
import xdl.lsp.manifest.ROLE_SOURCE
import xdl.lsp.manifest.SELECTOR_PLUGIN_SOURCES
import java.io.File

/**
 * The model builder of the plugin-sources universe of a project ([SchemaSourcesFragment]), by the rules of
 * `docs/specs/multiverse-manifest.md` §4. It builds one for a project with an `xdlCodegen` task and a schema
 * directory. It reads nothing but its project, its `xdlCodegen` task and its `runtimeClasspath`, as isolated projects
 * require.
 */
class SchemaSourcesModelBuilder : ToolingModelBuilder {
    override fun canBuild(modelName: String): Boolean =
        modelName == SchemaSourcesFragment::class.java.name

    override fun buildAll(modelName: String, project: Project): Any {
        val codegen = project.tasks.findByName(CODEGEN_TASK) ?: return FragmentData(emptyList())
        // The task's `schemasDir`, which a build can set to another directory than the convention.
        val schemaDir = schemasDirOf(codegen) ?: File(project.projectDir, SCHEMAS_DIR_CONVENTION)
        if (!schemaDir.isDirectory) return FragmentData(emptyList())

        // A `generated` selector over each directory of the packed copies of the schemas and the descriptors
        // (`docs/specs/multiverse-manifest.md` §4.2). The builder writes it also when the directory does not exist
        // yet. The selector then covers the copies that a later build writes, with no new sync.
        val generatedSelectors = listOfNotNull(
            outputDirOf(codegen)?.let { File(it, "$GENERATED_RESOURCES_DIR/$PACKED_ROOT") },
            resourcesOutputDirOf(project)?.let { File(it, PACKED_ROOT) },
        ).map { SelectorData(SELECTOR_PLUGIN_SOURCES, it, GENERATED_GLOB, ROLE_GENERATED) }

        val ownBuildPath = buildPathOf(project.buildTreePath, project.path)
        val (librarySelectors, derivedMembers) = importedDeps(project)
        val universe = UniverseData(
            kind = KIND_PLUGIN_SOURCES,
            buildPath = ownBuildPath,
            // The directory of the project, which `MultiverseAssembler` replaces with the root directory of the build.
            buildRootDir = project.projectDir,
            projectPath = project.path,
            selectors = listOf(SelectorData(SELECTOR_PLUGIN_SOURCES, schemaDir, SCHEMA_GLOB, ROLE_SOURCE)) +
                generatedSelectors + librarySelectors,
            members = bootstrapMembers() + derivedMembers,
            projectDependencies = projectDependencies(project, ownBuildPath),
        )
        return FragmentData(listOf(universe))
    }

    /**
     * The directory of the `DirectoryProperty` that the getter named [getter] of [task] returns. Null when the call
     * fails, as on a task with no such getter.
     *
     * Deliberate: it calls the getter by its name, and does not cast [task] to the class of the task. This module does
     * not depend on `xdl-plugins`, which declares the task.
     */
    private fun dirProperty(task: Task, getter: String): File? = runCatching {
        (task.javaClass.getMethod(getter).invoke(task) as DirectoryProperty).get().asFile
    }.getOrNull()

    private fun schemasDirOf(task: Task): File? = dirProperty(task, "getSchemasDir")

    private fun outputDirOf(task: Task): File? = dirProperty(task, "getOutputDir")

    /**
     * The resources output directory of the `main` source set of [project], into which `processResources` copies the
     * packed schemas and descriptors. Null when [project] has no `main` source set.
     */
    private fun resourcesOutputDirOf(project: Project): File? =
        project.extensions.findByType(SourceSetContainer::class.java)
            ?.findByName("main")?.output?.resourcesDir

    /**
     * The `runtimeClasspath` of [project], or null when it has none. The schema roots and the project dependencies of
     * the universe both come from it.
     */
    private fun runtimeClasspathOf(project: Project): Configuration? =
        project.configurations.findByName("runtimeClasspath")

    /**
     * The `library` selectors and the members that the `runtimeClasspath` of [project] gives its universe. None when
     * [project] has no `runtimeClasspath`, and none after a warning when it does not resolve. A project component with
     * a schema root gives a `library` selector, with the component as its owner. An external component gives the
     * members of its schemas ([derivedMembers], whose TODOs apply here), and the [MEMBER_KIND_DESCRIPTOR] members of
     * its plugin descriptors ([descriptorMembers]).
     *
     * Deliberate: the builder gives a `library` selector the extracted directory of the schema root, and not the
     * source directory of its owner, which [MultiverseAssembler] sets. `IncludedBuild` gives only the root directory
     * of a build that this build includes, and not the directory of a subproject or of a nested build.
     */
    private fun importedDeps(project: Project): Pair<List<SelectorData>, List<MemberData>> {
        val runtime = runtimeClasspathOf(project) ?: return emptyList<SelectorData>() to emptyList()
        val (roots, externalJars) = runCatching {
            SchemaArtifacts.schemaRoots(runtime) to SchemaArtifacts.externalJars(runtime)
        }.getOrElse { e ->
            project.logger.warn("xdl: could not resolve schema dependencies for ${project.path}", e)
            return emptyList<SelectorData>() to emptyList()
        }
        val (projectRoots, externalRoots) = roots.partition { it.project != null }
        val librarySelectors = projectRoots
            .map { root ->
                val owner = root.project!!
                SelectorData(SELECTOR_PLUGIN_SOURCES, root.directory, SCHEMA_GLOB, ROLE_LIBRARY, owner.buildPath, owner.projectPath)
            }
            .distinctBy { it.owningBuildPath to it.owningProjectPath }
        val descriptorDocs = ClasspathSchemaLoader.descriptorDocsFromJars(externalJars)
        return librarySelectors to (derivedMembers(externalRoots) + descriptorMembers(descriptorDocs))
    }

    /**
     * The [UniverseModel.projectDependencies] of the universe of [project]. None when [project] has no
     * `runtimeClasspath`, or when it does not resolve. It reads the resolution result as
     * [xdl.gradle.UniverseComposer.appliedBuildRefs] does. The root of the result is [project], which the function
     * leaves out. An artifact view, such as that of [SchemaArtifacts.schemaRoots], does not hold its root.
     */
    private fun projectDependencies(project: Project, ownBuildPath: String): List<AppliedBuildData> {
        val runtime = runtimeClasspathOf(project) ?: return emptyList()
        return runCatching {
            runtime.incoming.resolutionResult.allComponents
                .mapNotNull { component ->
                    (component.id as? ProjectComponentIdentifier)?.let { AppliedBuildData(it.build.buildPath, it.projectPath) }
                }
                .filterNot { it.buildPath == ownBuildPath && it.projectPath == project.path }
                .distinct()
        }.getOrElse { emptyList() }
    }

    companion object {
        /** The name of the task that `XdlGradlePlugin.apply` in `:xdl-plugins` registers. */
        private const val CODEGEN_TASK = "xdlCodegen"

        /** The convention of the task's `schemasDir`, which `XdlGradlePlugin.apply` in `:xdl-plugins` sets. */
        private const val SCHEMAS_DIR_CONVENTION = "src/main/xdl"

        /**
         * The subdirectory of the task's `outputDir` into which the task packs the schemas and the plugin
         * descriptors. It must equal `GENERATED_RESOURCES_DIR` in `XdlCodegenTask.kt` of `:xdl-plugins`.
         */
        private const val GENERATED_RESOURCES_DIR = "resources"

        /**
         * The glob of the `source` and the `library` selectors: the `.xdls` schemas and the `<plugin-id>.xdl`
         * descriptors directly in a schema directory. The task reads only those files.
         */
        private val SCHEMA_GLOB = listOf("*.xdls", "*.xdl")

        /**
         * The glob of the `generated` selectors. It matches at any depth, though the task packs each file directly in
         * the directory of a selector, under the file name of its source.
         */
        private val GENERATED_GLOB = listOf("**/*.xdls", "**/*.xdl")
    }
}
