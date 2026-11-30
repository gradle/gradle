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

import xdl.lsp.manifest.BOOTSTRAP_OWNER
import xdl.lsp.manifest.KIND_BUILD_SCRIPTS
import xdl.lsp.manifest.KIND_PLUGIN_SOURCES
import xdl.lsp.manifest.ManifestLayout
import xdl.lsp.manifest.Member
import xdl.lsp.manifest.PluginDefault
import xdl.lsp.manifest.ROLE_LIBRARY
import xdl.lsp.manifest.ROLE_SOURCE
import xdl.lsp.manifest.Selector
import xdl.lsp.manifest.Universe
import xdl.lsp.manifest.sha256Hex
import java.io.File

/**
 * The mapping of the universe models of one build tree to the [Universe]s of the format, which
 * [xdl.lsp.manifest.UniverseFiles] writes. The assembler writes the text of each text-carried member ([Member]) to a
 * file under the `.gradle/xdl/` of [buildDir]. It composes the universes of the builds with each other.
 */
internal class MultiverseAssembler(buildDir: File) {
    private val xdlDir = ManifestLayout.xdlDir(buildDir)
    private val materializer = Materializer(xdlDir)

    /**
     * The [Universe]s of [universes], the universes of the builds of one build tree, composed with each other. Writes
     * the text of each text-carried member to a file ([Materializer]).
     *
     * TODO: Write each text of one document name to a file of its own, as `docs/specs/multiverse-manifest.md` §1 says.
     * Today the name of a second file takes a hash of the document name, and not of the text. A third member of that
     * document name with another text then overwrites the file of the second.
     *
     * TODO: Give every document name a file name that is valid on every platform, as §1 says. Today [Materializer]
     * replaces only `/` and `!`. On Windows, the write fails for a name with the `:` of an owner, such as
     * `@group:name:version`. It fails too for a name with the `@C:\…` of the jar path of a descriptor
     * ([xdl.classpath.ClasspathSchemaLoader.descriptorDocsFromJars]). Both appear only when two jars of one classpath
     * have one file name.
     *
     * TODO: Make the schemas of a project dependency reach the universe when its owner has no plugin-sources universe,
     * as §4.2 says. Today its `library` selector keeps the extracted directory ([resolveLibrarySelectors]), whose
     * schemas are under `META-INF/xdl/`, and the glob of the selector matches only the files directly in the root.
     */
    fun assemble(universes: List<UniverseModel>): List<Universe> {
        // The applied builds and the project dependencies, which a `Universe` of the format does not carry.
        val closureByBuild: Map<String, Set<ProjectIdentity>> = universes
            .filter { it.kind == KIND_BUILD_SCRIPTS }
            .associate { u -> u.buildPath to u.appliedBuilds.map { it.identity }.toSet() }
        val projectDepsByUniverse: Map<ProjectIdentity, Set<ProjectIdentity>> = universes
            .filter { it.kind == KIND_PLUGIN_SOURCES }
            .associate { u -> u.identity to u.projectDependencies.map { it.identity }.toSet() }
        val resolved = universes.map { u ->
            Universe(
                kind = u.kind,
                buildPath = u.buildPath,
                buildRootDir = u.buildRootDir,
                projectPath = u.projectPath,
                selectors = u.selectors.map { it.toContract() },
                members = u.members.map(::resolveMember),
                pluginDefaults = u.pluginDefaults.map { it.toContract() },
            )
        }
        val withLibrarySelectors = resolveLibrarySelectors(fillBuildRootDirs(resolved))
        val withSiblingLibraries = composeSiblingLibraries(withLibrarySelectors, projectDepsByUniverse)
        return composeFolds(withSiblingLibraries, closureByBuild)
    }

    // region Wire to contract mappings
    // Each function maps the fields one by one. A maintainer who adds a field to a model or to the format maps it here
    // too.

    private fun SelectorModel.toContract(): Selector = Selector(
        kind = kind,
        root = root,
        glob = glob,
        role = role,
        owningBuildPath = owningBuildPath,
        owningProjectPath = owningProjectPath,
        layer = layer,
        paths = paths,
    )

    private fun PluginDefaultModel.toContract(): PluginDefault = PluginDefault(pluginId, defaults, dependsOn)

    private fun resolveMember(m: MemberModel): Member =
        Member(
            documentName = m.documentName,
            path = m.sourceFile ?: materializer.materialize(m),
            role = m.role,
            readOnly = m.readOnly,
            owner = m.owner,
            owningBuildPath = m.owningBuildPath,
            owningProjectPath = m.owningProjectPath,
            kind = m.kind,
            pluginId = m.pluginId,
        )
    // endregion

    /**
     * [resolved] with the `buildRootDir` of each plugin-sources universe taken from the build-scripts universe of its
     * build, when there is one. The builder of a plugin-sources universe sets the directory of the project there.
     */
    private fun fillBuildRootDirs(resolved: List<Universe>): List<Universe> {
        val buildRootByPath = resolved
            .filter { it.kind == KIND_BUILD_SCRIPTS }
            .associate { it.buildPath to it.buildRootDir }
        return resolved.map { u ->
            if (u.kind == KIND_PLUGIN_SOURCES) {
                buildRootByPath[u.buildPath]?.let { u.copy(buildRootDir = it) } ?: u
            } else {
                u
            }
        }
    }

    /**
     * [resolved] with the root of each `library` selector set to the `source` directory of its owner's plugin-sources
     * universe, found by [ProjectIdentity]. A selector whose owner has no plugin-sources universe keeps the extracted
     * directory that the builder gave it; see the `TODO` at [assemble].
     */
    private fun resolveLibrarySelectors(resolved: List<Universe>): List<Universe> {
        val sourceRootByOwner = HashMap<ProjectIdentity, File>()
        resolved.filter { it.kind == KIND_PLUGIN_SOURCES }.forEach { u ->
            u.selectors.firstOrNull { it.role == ROLE_SOURCE }?.let { sourceRootByOwner[u.identity] = it.root }
        }
        return resolved.map { u ->
            u.copy(selectors = u.selectors.map { s ->
                if (s.role == ROLE_LIBRARY) {
                    sourceRootByOwner[s.owningProject]?.let { s.copy(root = it) } ?: s
                } else {
                    s
                }
            })
        }
    }

    /**
     * [resolved] with a `library` selector added to a plugin-sources universe for each project dependency
     * ([projectDepsByUniverse]) that owns none of its `library` selectors. The added selector is a copy of the `source`
     * selector of the dependency's plugin-sources universe. Such a dependency has no schema root (see
     * [UniverseModel.projectDependencies]). A dependency with no plugin-sources universe, such as a Java project, adds
     * nothing.
     */
    private fun composeSiblingLibraries(
        resolved: List<Universe>,
        projectDepsByUniverse: Map<ProjectIdentity, Set<ProjectIdentity>>,
    ): List<Universe> {
        val sourcesByIdentity = resolved
            .filter { it.kind == KIND_PLUGIN_SOURCES }
            .associateBy { it.identity }
        return resolved.map { universe ->
            if (universe.kind != KIND_PLUGIN_SOURCES) return@map universe
            val deps = projectDepsByUniverse[universe.identity].orEmpty()
            if (deps.isEmpty()) return@map universe
            val covered = universe.selectors
                .filter { it.role == ROLE_LIBRARY }
                .mapNotNullTo(HashSet()) { it.owningProject }
            val folds = (deps - covered).mapNotNull { identity ->
                sourcesByIdentity[identity]?.selectors?.firstOrNull { it.role == ROLE_SOURCE }?.asLibraryOf(identity)
            }
            if (folds.isEmpty()) universe else universe.copy(selectors = universe.selectors + folds)
        }
    }

    /**
     * [resolved] with each build-scripts universe given, as `library` selectors, the `source` selectors of the
     * plugin-sources universes of its applied builds ([closureByBuild]). That holds for an included build as for the
     * root build. An applied build can be a dependency of an applied plugin. A build adds nothing when no project
     * of it is on the settings plugin classpath. An example is `buildSrc`, which is on the classpath of the build
     * scripts. The plugin-sources universes of the same build add nothing, since their projects are not applied
     * plugins.
     *
     * Deliberate: the fold adds selectors, and not the schemas as members. A schema added to the directory of a
     * selector then changes no universe file (`docs/specs/multiverse-manifest.md` §3).
     */
    private fun composeFolds(
        resolved: List<Universe>,
        closureByBuild: Map<String, Set<ProjectIdentity>>,
    ): List<Universe> {
        val sources = resolved.filter { it.kind == KIND_PLUGIN_SOURCES }
        return resolved.map { universe ->
            if (universe.kind != KIND_BUILD_SCRIPTS) return@map universe
            val closure = closureByBuild[universe.buildPath].orEmpty()
            if (closure.isEmpty()) return@map universe
            val folds = sources
                .filter { it.buildPath != universe.buildPath && it.identity in closure }
                .flatMap { src -> src.selectors.filter { it.role == ROLE_SOURCE }.map { it.asLibraryOf(src.identity) } }
            if (folds.isEmpty()) universe else universe.copy(selectors = universe.selectors + folds)
        }
    }

    /**
     * The writer of the text-carried members of one assembly, into [ManifestLayout.bootstrapDir] or
     * [ManifestLayout.derivedDir] by their owner (see [BOOTSTRAP_OWNER]). It keeps the text that it wrote to each file,
     * and does not write that text again. Several builds can resolve one jar, whose schemas it then writes once. Its
     * defects are the TODOs at [assemble].
     */
    private class Materializer(private val xdlDir: File) {
        private val written = HashMap<File, String>()

        /**
         * The file of [m], whose name is the document name of [m] with each `/` and `!` replaced by `_`. When the
         * materializer wrote another text to that file already, the name takes a short hash of the document name
         * before its extension. Writes the text of [m] to the file, unless it wrote that text there already.
         */
        fun materialize(m: MemberModel): File {
            val dir = if (m.owner == BOOTSTRAP_OWNER) {
                ManifestLayout.bootstrapDir(xdlDir)
            } else {
                ManifestLayout.derivedDir(xdlDir)
            }
            val text = m.sourceText ?: ""
            val safeName = m.documentName.replace('/', '_').replace('!', '_')
            dir.mkdirs()
            var target = File(dir, safeName)
            if (written[target]?.let { it != text } == true) {
                val hash = sha256Hex(m.documentName.toByteArray()).take(8)
                target = File(dir, insertBeforeExtension(safeName, ".$hash"))
            }
            if (written[target] != text) {
                target.writeText(text)
                written[target] = text
            }
            return target
        }

        private fun insertBeforeExtension(name: String, infix: String): String {
            val dot = name.lastIndexOf('.')
            return if (dot < 0) name + infix else name.substring(0, dot) + infix + name.substring(dot)
        }
    }
}

/**
 * A project, by the path of its build and its path in that build. By it, the assembler finds the plugin-sources
 * universe of the project that a `library` selector, a project dependency or an applied build names. [projectPath] is
 * null for a build-scripts universe.
 */
private data class ProjectIdentity(val buildPath: String, val projectPath: String?)

private val UniverseModel.identity: ProjectIdentity get() = ProjectIdentity(buildPath, projectPath)

private val Universe.identity: ProjectIdentity get() = ProjectIdentity(buildPath, projectPath)

private val AppliedBuild.identity: ProjectIdentity get() = ProjectIdentity(buildPath, projectPath)

/** The project that owns the schemas of a `library` selector, or null when the selector names no owning build. */
private val Selector.owningProject: ProjectIdentity?
    get() = owningBuildPath?.let { ProjectIdentity(it, owningProjectPath) }

/**
 * This `source` selector of [owner]'s plugin-sources universe as a `library` selector, for a fold into another
 * universe.
 */
private fun Selector.asLibraryOf(owner: ProjectIdentity): Selector =
    copy(role = ROLE_LIBRARY, owningBuildPath = owner.buildPath, owningProjectPath = owner.projectPath)
