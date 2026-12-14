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

package xdl.classpath

import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarFile
import xdl.eval.NamedSchema

/**
 * The path, in a jar or a resources directory, under which [ClasspathSchemaLoader] reads the packed schemas and
 * plugin descriptors.
 *
 * Deliberate: the constant is in this module, and not in `:xdl-conventions`. The other modules that use the path
 * depend on this one (`docs/specs/conventions-charter.md` §4).
 */
const val PACKED_ROOT: String = "META-INF/xdl"

/**
 * The project component that owns a classpath root: the path of its build, such as `:build-logic`, and the project's
 * path in that build. The path of a root project is `:`.
 */
data class ProjectOwner(val buildPath: String, val projectPath: String)

/** One schema root of a plugin classpath: the extracted schemas of one jar, and the component that owns the jar. */
data class SchemaRoot(
    /** The directory that [ClasspathSchemaLoader.extract] writes for the jar, named after the jar. */
    val directory: File,
    /**
     * The display name of the owning component, such as `com.example:plugin:1.0` or `project ':build-logic'`, or null
     * when unknown. It keeps distinct the document names of two jars of one name ([ClasspathSchemaLoader]).
     */
    val owner: String?,
    /**
     * The owning project, when the owner is a project component. It is null for another component, such as an external
     * module, and for a root that comes from no resolution. A consumer maps a root to its build with it, and does not
     * parse [owner].
     */
    val project: ProjectOwner? = null,
)

/**
 * A packed plugin descriptor of a jar, as [ClasspathSchemaLoader.descriptorDocsFromJars] reads it. [pluginId] is the
 * file name of the entry without `.xdl`. [documentName] has the form of the document name of a schema
 * ([ClasspathSchemaLoader]), and [source] is the text of the entry.
 */
data class PluginDescriptorDoc(val pluginId: String, val documentName: String, val source: String)

/**
 * The loader of what a plugin jar packs under [PACKED_ROOT], at any depth: its schemas, the `.xdls` entries, and its
 * plugin descriptors, the `.xdl` entries. It ignores any other entry under [PACKED_ROOT]. It reads the schemas of a
 * classpath from the directories of [SchemaExtractionTransform] ([loadDirectories]; see [SchemaArtifacts]), which
 * [extract] writes.
 *
 * The document name of an entry is `<root-name>!<entry-path>`, where the root name is the jar's file name, which the
 * extracted directory has too. The roots of one call that have one name take distinct root names, since a registry
 * build keys its source maps by document name. The root name of each such root is:
 *
 * - `<jar-name>@<owner>`, when no other root of that name has its owner;
 * - `<jar-name>@<absolute-path>`, when it has no owner or shares it, which is unique, since two roots are two files.
 */
object ClasspathSchemaLoader {

    private const val PACKED_PREFIX = "$PACKED_ROOT/"
    private const val SCHEMA_SUFFIX = ".xdls"
    private const val DESCRIPTOR_SUFFIX = ".xdl"
    private const val GRADLE_PLUGINS_PREFIX = "META-INF/gradle-plugins/"
    private const val PROPERTIES_SUFFIX = ".properties"

    /**
     * The plugin ids that [jars] declare, in either form of descriptor: a packed plugin descriptor,
     * `META-INF/xdl/<plugin-id>.xdl`, or a Gradle plugin descriptor, `META-INF/gradle-plugins/<id>.properties`. A
     * plugin with no packed descriptor, such as one with reactions only, still has the Gradle one, by which Gradle
     * resolves its id. The `plugins` of a descriptor can name these ids (`docs/specs/presets-spec.md` §15.1).
     *
     * Deliberate: it reads the jars, and not the output of an artifact transform, since it reads only the names of
     * the entries.
     *
     * @throws java.io.IOException when a file of [jars] is not a readable jar.
     */
    fun allPluginIdsFromJars(jars: List<File>): Set<String> {
        val ids = LinkedHashSet<String>()
        for (jar in jars) {
            if (!jar.isFile) continue
            JarFile(jar).use { open ->
                for (entry in open.entries()) {
                    if (entry.isDirectory) continue
                    when {
                        isDescriptorEntry(entry.name) -> ids += pluginIdOf(entry.name, DESCRIPTOR_SUFFIX)
                        isGradlePluginDescriptor(entry.name) -> ids += pluginIdOf(entry.name, PROPERTIES_SUFFIX)
                    }
                }
            }
        }
        return ids
    }

    /**
     * The schemas under the extracted directories [roots], with the roots in their order. The entries of a root come in
     * path order, whatever order the file system lists them in.
     *
     * @throws java.io.IOException when a schema under [roots] cannot be read.
     */
    fun loadDirectories(roots: List<SchemaRoot>): List<NamedSchema> =
        toNamedSchemas(roots.map { directoryRoot(it) })

    /**
     * The packed plugin descriptors of [jars], with their text, which holds the defaults and the presets of their
     * plugins (`docs/specs/presets-spec.md` §15). The jars come in their order, and the entries of a jar in path order,
     * since a jar's central directory has no contractual order. Two jars that pack one plugin id give two descriptors,
     * and the caller chooses between them.
     *
     * Deliberate: it reads the jars, and not through [SchemaExtractionTransform], which extracts only schemas.
     * Descriptors would take a wider output of that transform, or a second transform. A task that reads them has the
     * jars as its input already, which keys its cache.
     *
     * @throws java.io.IOException when a file of [jars] is not a readable jar.
     */
    fun descriptorDocsFromJars(jars: List<File>): List<PluginDescriptorDoc> {
        val roots = jars.filter { it.isFile }.map { jarRoot(it, ::isDescriptorEntry) }
        val rootNames = disambiguatedNames(roots)
        return roots.flatMapIndexed { index, root ->
            root.entries.map { (path, source) ->
                PluginDescriptorDoc(
                    pluginId = pluginIdOf(path, DESCRIPTOR_SUFFIX),
                    documentName = documentName(rootNames[index], path),
                    source = source,
                )
            }
        }
    }

    /**
     * The number of schema entries of [jar] that this function copies, each at its entry path, under the directory
     * that [into] gives. It calls [into] at the first schema entry, and never for a jar with no schema.
     * [SchemaExtractionTransform] registers its output in [into], so that a jar with no schema has no output.
     *
     * TODO: Keep every entry that this function writes inside the directory, also one whose name has a `..` segment
     * between `\` separators. Today, on Windows, it writes an entry such as `META-INF/xdl/..\..\..\x.xdls` outside the
     * directory, since [hasParentSegment] splits a name only on `/`.
     *
     * @throws java.io.IOException when [jar] is not a readable jar, or an entry cannot be written.
     */
    fun extract(jar: File, into: () -> File): Int {
        var count = 0
        JarFile(jar).use { open ->
            val target by lazy(into)
            for (entry in schemaEntries(open)) {
                val file = File(target, entry.name)
                file.parentFile.mkdirs()
                open.getInputStream(entry).use { source ->
                    file.outputStream().use { source.copyTo(it) }
                }
                count++
            }
        }
        return count
    }

    // region Classpath roots
    /**
     * A classpath root, a jar or an extracted directory: its [name], and the `(path, text)` of its [entries] in path
     * order. Its [owner] and [path] make its root name distinct from that of another root of the same name
     * ([ClasspathSchemaLoader]).
     */
    private class Root(val name: String, val owner: String?, val path: String, val entries: List<Pair<String, String>>)

    /** The root of the jar [file], of the entries whose name passes [predicate], in path order. */
    private fun jarRoot(file: File, predicate: (String) -> Boolean): Root {
        val entries = ArrayList<Pair<String, String>>()
        JarFile(file).use { jar ->
            for (entry in entriesMatching(jar, predicate).sortedBy { it.name }) {
                val source = jar.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                entries += entry.name to source
            }
        }
        return Root(file.name, owner = null, path = file.absolutePath, entries = entries)
    }

    private fun directoryRoot(root: SchemaRoot): Root = Root(
        name = root.directory.name,
        owner = root.owner,
        path = root.directory.absolutePath,
        entries = root.directory.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(root.directory).invariantSeparatorsPath }
            .filter { isSchemaEntry(it) }
            .sorted()
            .map { it to root.directory.resolve(it).readText(Charsets.UTF_8) }
            .toList(),
    )

    private fun toNamedSchemas(roots: List<Root>): List<NamedSchema> {
        val rootNames = disambiguatedNames(roots)
        return roots.flatMapIndexed { index, root ->
            root.entries.map { (path, source) -> NamedSchema(documentName(rootNames[index], path), source) }
        }
    }

    private fun documentName(rootName: String, entryPath: String): String = "$rootName!$entryPath"

    /** The root name of each of [roots], in a document name ([ClasspathSchemaLoader]). */
    private fun disambiguatedNames(roots: List<Root>): List<String> {
        val byName = roots.groupingBy { it.name }.eachCount()
        val byOwner = roots.groupingBy { it.name to it.owner }.eachCount()
        return roots.map { root ->
            when {
                byName.getValue(root.name) == 1 -> root.name
                root.owner != null && byOwner.getValue(root.name to root.owner) == 1 -> "${root.name}@${root.owner}"
                else -> "${root.name}@${root.path}"
            }
        }
    }
    // endregion

    // region Entry names
    private fun schemaEntries(jar: JarFile): Sequence<JarEntry> = entriesMatching(jar, ::isSchemaEntry)

    private fun entriesMatching(jar: JarFile, predicate: (String) -> Boolean): Sequence<JarEntry> =
        jar.entries().asSequence().filter { !it.isDirectory && predicate(it.name) }

    private fun isSchemaEntry(name: String): Boolean = isEntry(name, SCHEMA_SUFFIX)

    private fun isDescriptorEntry(name: String): Boolean = isEntry(name, DESCRIPTOR_SUFFIX)

    private fun isEntry(name: String, suffix: String): Boolean =
        name.startsWith(PACKED_PREFIX) && name.endsWith(suffix) && !hasParentSegment(name)

    private fun isGradlePluginDescriptor(name: String): Boolean =
        name.startsWith(GRADLE_PLUGINS_PREFIX) && name.endsWith(PROPERTIES_SUFFIX) && !hasParentSegment(name)

    /**
     * Whether [name] has a `..` segment between `/` separators. An entry with one would escape the directory that
     * [extract] writes under.
     */
    private fun hasParentSegment(name: String): Boolean = name.splitToSequence('/').contains("..")

    private fun pluginIdOf(name: String, suffix: String): String = name.substringAfterLast('/').removeSuffix(suffix)
    // endregion
}
