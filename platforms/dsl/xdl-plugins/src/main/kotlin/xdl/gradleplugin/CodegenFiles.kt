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

package xdl.gradleplugin

import xdl.classpath.ClasspathSchemaLoader
import xdl.classpath.PACKED_ROOT
import xdl.classpath.SchemaRoot
import xdl.eval.NamedSchema
import xdl.gradle.BootstrapSchemas
import java.io.File
import java.nio.file.Files

/**
 * The code generation of a plugin's build over files. [generate] reads from files the texts that [Codegen.generate]
 * takes, and writes its output into files.
 *
 * Deliberate: the parameters of [generate] and the properties of [Result] are JDK types, and not those of Gradle or of
 * this repository. A caller that loads this module in an isolated classloader calls [generate] reflectively, as a
 * static method. It compiles against no class of this repository
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §8).
 */
object CodegenFiles {

    /**
     * What a run of [generate] gives its caller to report. [warnings] are the warnings of the generation
     * ([CodegenOutput.warnings]). [summary] is one line that says what the run wrote and packed, or that it had nothing
     * to generate.
     */
    data class Result(val warnings: List<String>, val summary: String)

    /**
     * The [Result] of a run over the schemas, the `.xdls` files, and the plugin descriptors, the `<plugin-id>.xdl`
     * files, directly under [schemasDir]. Generates their Java under the `java` subdirectory of [outputDir], and packs
     * them under its `resources/META-INF/xdl/`. It deletes both subdirectories, and no other file of [outputDir],
     * before it writes them.
     *
     * The schemas resolve against a library set, from which [Codegen.generate] generates nothing. Its first schema is
     * the bootstrap schema of the Gradle integration. A schema can then import `xdl.gradle.bootstrap` and extend its
     * `Settings` root, as it can in the registry of a build at settings time. The schemas of [importedSchemaRoots]
     * follow, then the `.xdls` files directly under [importedSchemasDir].
     *
     * An element of [importedSchemaRoots] is a directory that [xdl.classpath.SchemaExtractionTransform] writes, or a
     * jar. This function extracts the schemas of a jar as the transform does, into a temporary directory that it
     * deletes before it returns or throws. It skips an element that is neither a directory nor a file.
     *
     * It checks the schemas, and each plugin descriptor against them and against the plugins that the jars of
     * [dependencyClasspath] declare, before it writes into [outputDir]. A malformed descriptor then fails the build of
     * the plugin, and not a build that applies the plugin. It also generates and packs a descriptor when [schemasDir]
     * holds no schema, as when the schema types of a plugin all come from a dependency.
     *
     * With no schema and no descriptor under [schemasDir], or with no [schemasDir], it writes nothing and keeps the
     * previous output. The [Result.summary] then says that the run had nothing to generate.
     *
     * TODO: Delete the previous output also on a run that finds no schema and no plugin descriptor. Today that output
     * still compiles into a jar and ships in it, when a build adds it to a source set.
     *
     * @throws RuntimeException when a schema or a plugin descriptor has an error, with the message of its
     *   [CodegenException] and that exception as its cause.
     * @throws IllegalStateException when two plugin descriptors under [schemasDir] have ids that map to one carrier
     *   class.
     * @throws java.io.IOException when a file cannot be read or written, such as a file of [importedSchemaRoots] or of
     *   [dependencyClasspath] that is not a readable jar.
     */
    @JvmStatic
    fun generate(
        schemasDir: File,
        importedSchemasDir: File?,
        importedSchemaRoots: List<File>,
        dependencyClasspath: List<File>,
        outputDir: File,
    ): Result {
        val schemas = readSchemasFrom(schemasDir)
        val configs = readConfigsFrom(schemasDir)
        if (schemas.isEmpty() && configs.isEmpty()) {
            return Result(
                warnings = emptyList(),
                summary = "No .xdls schemas or .xdl configs found under $schemasDir; nothing to generate.",
            )
        }

        val importedSchemas = BootstrapSchemas.all() +
            dependencySchemas(importedSchemaRoots) +
            (importedSchemasDir?.let { readSchemasFrom(it) } ?: emptyList())

        val classpathPluginIds = ClasspathSchemaLoader.allPluginIdsFromJars(dependencyClasspath)
        val dependencyDescriptorDocs = ClasspathSchemaLoader.descriptorDocsFromJars(dependencyClasspath)

        val output = try {
            Codegen.generate(schemas, importedSchemas, configs, classpathPluginIds, dependencyDescriptorDocs)
        } catch (e: CodegenException) {
            // The message of a `CodegenException` starts with the location of its error.
            throw RuntimeException(e.message, e)
        }

        outputDir.mkdirs()
        val javaDir = File(outputDir, GENERATED_JAVA_DIR).also { it.deleteRecursively() }
        val resourcesDir = File(outputDir, GENERATED_RESOURCES_DIR).also { it.deleteRecursively() }
        val packedDir = File(resourcesDir, PACKED_ROOT)
        writeAll(javaDir, output.javaFiles)
        // This function packs the schemas and the plugin descriptors where the loader of `:xdl-runtime` reads them; see
        // `PACKED_ROOT`.
        writeAll(packedDir, schemas.associate { it.documentName to it.source })
        writeAll(packedDir, configs)

        // The summary gives the packed count, since a run with a plugin descriptor and no schema writes no facade and
        // still packs the descriptor.
        return Result(
            warnings = output.warnings,
            summary = "xdlCodegen: wrote ${count(output.javaFiles.size, "Java file")} " +
                "(${count(output.facadeCount, "facade")}); packed ${count(schemas.size + configs.size, "file")}",
        )
    }

    private fun count(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"

    private fun writeAll(root: File, files: Map<String, String>) {
        for ((relPath, content) in files) {
            val target = File(root, relPath)
            target.parentFile.mkdirs()
            target.writeText(content, GENERATED_CHARSET)
        }
    }

    /**
     * The schemas of [roots], in their order. [generate] states what a root can be.
     *
     * Deliberate: this function extracts a jar with [ClasspathSchemaLoader.extract], the extraction of the artifact
     * transform. It does not leave the extraction to a caller that runs no transform. Such a caller would repeat the
     * extraction and its guard against a `..` segment.
     *
     * The directory of a jar has the name of the jar, as the directory that the transform writes does. Its schemas then
     * take the same document names. Its parent, named after the index of the jar in [roots], keeps two jars of one name
     * apart.
     *
     * The roots carry no owning component. Two jars of one name then take root names by their paths, which differ (see
     * [ClasspathSchemaLoader]).
     */
    private fun dependencySchemas(roots: List<File>): List<NamedSchema> {
        val scratch = lazy { Files.createTempDirectory("xdl-codegen").toFile() }
        try {
            val directories = roots.mapIndexedNotNull { index, root ->
                when {
                    root.isDirectory -> root
                    root.isFile -> File(scratch.value, "$index/${root.name}")
                        .takeIf { directory -> ClasspathSchemaLoader.extract(root) { directory } > 0 }
                    else -> null
                }
            }
            return ClasspathSchemaLoader.loadDirectories(directories.map { SchemaRoot(it, owner = null) })
        } finally {
            if (scratch.isInitialized()) scratch.value.deleteRecursively()
        }
    }

    private fun readSchemasFrom(root: File): List<NamedSchema> =
        filesDirectlyUnder(root, ".xdls").map { NamedSchema(documentName = it.name, source = it.readText()) }

    /** The text of each plugin descriptor directly under [root], keyed by its file name, its document name. */
    private fun readConfigsFrom(root: File): Map<String, String> =
        filesDirectlyUnder(root, ".xdl").associate { it.name to it.readText() }

    private fun filesDirectlyUnder(dir: File, suffix: String): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(suffix) }?.sortedBy { it.name }.orEmpty()
}
