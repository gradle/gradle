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

// The members of a universe that a builder reads from the jars of a classpath: the schemas and the plugin descriptors
// of external components. Each carries its text.

import org.gradle.api.xdl.internal.UniverseComposition
import xdl.classpath.ClasspathSchemaLoader
import xdl.classpath.PluginDescriptorDoc
import xdl.classpath.SchemaRoot
import xdl.eval.NamedSchema
import xdl.gradle.toSchemaRoot
import xdl.lsp.manifest.BOOTSTRAP_OWNER
import xdl.lsp.manifest.MEMBER_KIND_DESCRIPTOR
import xdl.lsp.manifest.ROLE_LIBRARY
import java.io.File

/**
 * The members of the schemas of [roots], the schema roots of external components.
 *
 * The document name of a member is the document name that [ClasspathSchemaLoader] gives its schema. When several
 * members have one document name, each gets `@<owner>` appended, or `@?` when it has no owner. The appended owner
 * distinguishes the names of two owners, since a registry keys its source maps by document name.
 *
 * Deliberate: a member carries the text of its schema, and not its path under the root. Cache cleanup can remove the
 * root after the build (see [UniverseComposition.ClasspathRootEntry.getDirectory]).
 *
 * TODO: Give each member a document name of its own, as `docs/specs/multiverse-manifest.md` §4.3 says. Today the
 * function loads each root in a call of its own, and only the owner disambiguates two of them. Two roots with one jar
 * name, and one owner or none, keep one document name for each entry path they share.
 *
 * TODO: Keep `.xdls` at the end of the document name of a member that gets its owner appended, as §4.3 says. Today the
 * owner follows the entry path, as in `p.jar!META-INF/xdl/s.xdls@p.jar`, and `Materializer` in [MultiverseAssembler]
 * puts its hash inside the owner.
 */
internal fun derivedMembers(roots: List<SchemaRoot>): List<MemberData> {
    val members = roots.flatMap { root ->
        ClasspathSchemaLoader.loadDirectories(listOf(root)).map { libraryMember(it, root.owner) }
    }
    val counts = members.groupingBy { it.documentName }.eachCount()
    return members.map { m ->
        if (counts.getValue(m.documentName) == 1) m else m.copy(documentName = "${m.documentName}@${m.owner ?: "?"}")
    }
}

/**
 * The members of a build-scripts universe, from [composition]: its bootstrap schemas, then the schemas of its external
 * classpath roots ([derivedMembers], whose TODOs apply here). They are the schemas from which the settings evaluation
 * assembles its registry ([xdl.gradle.SettingsRegistryAssembler.assemble]), in that order, except those of the
 * project-owned roots. [MultiverseAssembler] folds the source directory of the project of such a root into the
 * universe instead, when the project has a plugin-sources universe.
 *
 * The bootstrap schemas are the distribution's when the build froze [composition] (see
 * [UniverseComposition.getBootstrapSchemas]). The library of an applied built-in ecosystem is an external root (see
 * [UniverseComposition.getClasspathRoots]).
 */
internal fun buildScriptsMembers(composition: UniverseComposition): List<MemberData> =
    composition.bootstrapSchemas.map { libraryMember(NamedSchema(it.documentName, it.source), BOOTSTRAP_OWNER) } +
        derivedMembers(composition.classpathRoots.filter { it.owningBuildPath == null }.map { it.toSchemaRoot() })

/**
 * The plugin descriptors [docs] of external components as read-only [MEMBER_KIND_DESCRIPTOR] members, which carry
 * their text. A reader resolves from them the presets of the plugins that a project depends on
 * (`docs/specs/multiverse-manifest.md` §4.3). A member has no owner, since a [PluginDescriptorDoc] names no component.
 *
 * The document names of the members are distinct when [docs] come from one call of
 * [ClasspathSchemaLoader.descriptorDocsFromJars] (see [ClasspathSchemaLoader]).
 */
internal fun descriptorMembers(docs: List<PluginDescriptorDoc>): List<MemberData> = docs.map { doc ->
    MemberData(
        documentName = doc.documentName,
        role = ROLE_LIBRARY,
        readOnly = true,
        owner = null,
        sourceFile = null,
        sourceText = doc.source,
        owningBuildPath = null,
        owningProjectPath = null,
        kind = MEMBER_KIND_DESCRIPTOR,
        pluginId = doc.pluginId,
    )
}
