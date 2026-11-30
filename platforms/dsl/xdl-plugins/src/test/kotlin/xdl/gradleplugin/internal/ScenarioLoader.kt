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

package xdl.gradleplugin.internal

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import xdl.eval.NamedSchema
import xdl.classpath.PACKED_ROOT
import xdl.classpath.PluginDescriptorDoc
import xdl.gradle.BootstrapSchemas
import java.io.InputStream

/**
 * The loader of the golden scenarios of codegen, under the resource directory `codegen-scenarios`, one directory per
 * tier.
 *
 * A scenario of the `mapping`, `docs` or `errors` tier is an entry of the list that a YAML file of its tier holds. Its
 * keys:
 *
 * - `name`;
 * - `schema`, the text of the only schema, `schema.xdls`, or `schemas`, a map of document names to texts;
 * - `java`, the expected Java files, a map of paths to texts, or `errors`, the expected message of the
 *   [xdl.gradleplugin.CodegenException], and not both;
 * - optionally, `warnings`, the list of the expected warnings ([Scenario.expectedWarnings]);
 * - optionally, `importedSchemas`, the library set of [xdl.gradleplugin.Codegen.generate], a map of document names to
 *   texts;
 * - optionally, `bootstrap: true` ([Scenario.bootstrap]);
 * - optionally, `configs`, the descriptors of the plugin, a map of document names to texts;
 * - optionally, `dependencyDescriptors`, the packed descriptors of the dependency classpath, a map of plugin ids to
 *   texts;
 * - optionally, `prebuiltImports: true` ([Scenario.prebuiltImports]).
 *
 * A scenario of the `realistic` tier is a directory. Its `scenario.yaml` holds `name`, `schemaFiles`, the paths of its
 * schemas in the directory, and `expectedJavaDir`, the directory of the expected Java files under their paths.
 */
internal object ScenarioLoader {
    private const val SCENARIOS_ROOT = "/codegen-scenarios"

    const val REALISTIC_TIER = "realistic"

    /**
     * Whether the system property `xdl.regen` turns on the regeneration mode of [xdl.gradleplugin.CodegenGoldenSpec].
     * A scenario may then leave out its expectation.
     */
    val regen: Boolean = System.getProperty("xdl.regen")?.toBooleanStrictOrNull() == true

    fun loadAll(): List<Scenario> {
        val tiers = listOf("mapping", "docs", "errors")
        val inlineScenarios = tiers.flatMap { tier ->
            listResourceFiles("$SCENARIOS_ROOT/$tier/").flatMap { fileName ->
                val stream = ScenarioLoader::class.java.getResourceAsStream("$SCENARIOS_ROOT/$tier/$fileName")
                    ?: error("scenario file $tier/$fileName not found")
                stream.use { loadInlineFile(tier, fileName, it) }
            }
        }
        val realisticScenarios = listResourceDirectories("$SCENARIOS_ROOT/$REALISTIC_TIER/").map { dir ->
            loadRealisticScenario(REALISTIC_TIER, dir)
        }
        return inlineScenarios + realisticScenarios
    }

    private fun loadInlineFile(tier: String, fileName: String, input: InputStream): List<Scenario> {
        val raw = parseYaml(input) ?: return emptyList()
        require(raw is List<*>) { "$tier/$fileName: top-level must be a YAML list of scenarios" }
        return raw.mapIndexed { idx, entry ->
            require(entry is Map<*, *>) { "$tier/$fileName[$idx]: scenario must be a map" }
            val name = entry["name"] as? String ?: error("$tier/$fileName[$idx]: missing 'name'")
            val schemaSources: List<NamedSource> = run {
                val single = entry["schema"] as? String
                val multi = entry["schemas"] as? Map<*, *>
                require((single != null) xor (multi != null)) {
                    "$tier/$fileName: '$name': must specify exactly one of 'schema' / 'schemas'"
                }
                if (single != null) listOf(NamedSource("schema.xdls", single))
                else multi!!.entries.map { (k, v) ->
                    require(k is String && v is String) {
                        "$tier/$fileName: '$name': schemas entries must be string→string"
                    }
                    NamedSource(k, v)
                }
            }
            val importedSchemas: List<NamedSource> = (entry["importedSchemas"] as? Map<*, *>)?.entries?.map { (k, v) ->
                require(k is String && v is String) {
                    "$tier/$fileName: '$name': importedSchemas entries must be string→string"
                }
                NamedSource(k, v)
            } ?: emptyList()
            val bootstrap = when (val raw = entry["bootstrap"]) {
                null -> false
                is Boolean -> raw
                else -> error("$tier/$fileName: '$name': bootstrap must be a boolean")
            }
            val configs = parseStringMap(entry["configs"], "$tier/$fileName: '$name': configs").orEmpty()
            val dependencyDescriptors =
                parseStringMap(entry["dependencyDescriptors"], "$tier/$fileName: '$name': dependencyDescriptors").orEmpty()
            val prebuiltImports = when (val raw = entry["prebuiltImports"]) {
                null -> false
                is Boolean -> raw
                else -> error("$tier/$fileName: '$name': prebuiltImports must be a boolean")
            }
            val expectedJava = parseStringMap(entry["java"], "$tier/$fileName: '$name': java")
            val expectedErrors = entry["errors"] as? String
            val expectedWarnings = (entry["warnings"] as? List<*>)?.map {
                it as? String ?: error("$tier/$fileName: '$name': warnings entries must be strings")
            }
            require(regen || (expectedJava != null) || (expectedErrors != null)) {
                "$tier/$fileName: '$name': must specify at least one of 'java' or 'errors'"
            }
            require(expectedErrors == null || expectedJava == null) {
                "$tier/$fileName: '$name': 'errors' is exclusive with 'java' (errors abort before file emission)"
            }
            Scenario(
                tier = tier,
                file = fileName,
                name = name,
                schemas = schemaSources,
                importedSchemas = importedSchemas,
                bootstrap = bootstrap,
                configs = configs,
                dependencyDescriptors = dependencyDescriptors,
                prebuiltImports = prebuiltImports,
                expectedJava = expectedJava,
                expectedErrors = expectedErrors,
                expectedWarnings = expectedWarnings,
            )
        }
    }

    private fun loadRealisticScenario(tier: String, dirName: String): Scenario {
        val baseRel = "$SCENARIOS_ROOT/$tier/$dirName"
        val yamlStream = ScenarioLoader::class.java.getResourceAsStream("$baseRel/scenario.yaml")
            ?: error("$tier/$dirName/scenario.yaml not found")
        val raw = yamlStream.use { parseYaml(it) }
            ?: error("$tier/$dirName/scenario.yaml is empty")
        require(raw is Map<*, *>) { "$tier/$dirName/scenario.yaml: top-level must be a map" }
        val name = raw["name"] as? String ?: error("$tier/$dirName/scenario.yaml: missing 'name'")
        val schemaFiles = (raw["schemaFiles"] as? List<*>)?.map { it as String }
            ?: error("$tier/$dirName/scenario.yaml: missing 'schemaFiles'")
        val expectedJavaDir = raw["expectedJavaDir"] as? String
            ?: error("$tier/$dirName/scenario.yaml: missing 'expectedJavaDir'")

        val schemas = schemaFiles.map { rel ->
            val source = readResource("$baseRel/$rel")
                ?: error("$tier/$dirName: schema file '$rel' not found")
            NamedSource(rel.substringAfterLast('/'), source)
        }
        val expectedJava = readResourceTree("$baseRel/$expectedJavaDir")

        return Scenario(
            tier = tier,
            file = dirName,
            name = name,
            schemas = schemas,
            importedSchemas = emptyList(),
            expectedJava = expectedJava,
            expectedErrors = null,
            expectedWarnings = null,
        )
    }

    private fun parseStringMap(raw: Any?, contextLabel: String): Map<String, String>? {
        if (raw == null) return null
        require(raw is Map<*, *>) { "$contextLabel: expected a map" }
        return raw.entries.associate { (k, v) ->
            require(k is String && v is String) { "$contextLabel: entries must be string→string" }
            k to v
        }
    }

    private fun parseYaml(input: InputStream): Any? {
        val options = LoaderOptions().apply { isAllowDuplicateKeys = false }
        val yaml = Yaml(SafeConstructor(options),
            org.yaml.snakeyaml.representer.Representer(org.yaml.snakeyaml.DumperOptions()),
            org.yaml.snakeyaml.DumperOptions(),
            options)
        return yaml.load(input)
    }

    private fun listResourceFiles(resourceRoot: String): List<String> {
        val url = ScenarioLoader::class.java.getResource(resourceRoot) ?: return emptyList()
        return when (url.protocol) {
            "file" -> java.io.File(url.toURI()).listFiles()
                ?.filter { it.isFile && it.name.endsWith(".yaml") }
                ?.map { it.name }
                ?.sorted().orEmpty()
            "jar" -> {
                val prefix = resourceRoot.removePrefix("/").removeSuffix("/") + "/"
                val jarConn = url.openConnection() as java.net.JarURLConnection
                jarConn.jarFile.use { jar ->
                    jar.entries().asSequence()
                        .map { it.name }
                        .filter { it.startsWith(prefix) && it.endsWith(".yaml") && !it.removePrefix(prefix).contains('/') }
                        .map { it.removePrefix(prefix) }
                        .sorted()
                        .toList()
                }
            }
            else -> error("Unsupported scenarios URL protocol: ${url.protocol}")
        }
    }

    private fun listResourceDirectories(resourceRoot: String): List<String> {
        val url = ScenarioLoader::class.java.getResource(resourceRoot) ?: return emptyList()
        return when (url.protocol) {
            "file" -> java.io.File(url.toURI()).listFiles()
                ?.filter { it.isDirectory }
                ?.map { it.name }
                ?.sorted().orEmpty()
            "jar" -> {
                val prefix = resourceRoot.removePrefix("/").removeSuffix("/") + "/"
                val jarConn = url.openConnection() as java.net.JarURLConnection
                jarConn.jarFile.use { jar ->
                    jar.entries().asSequence()
                        .map { it.name }
                        .filter { it.startsWith(prefix) && it.endsWith("/") }
                        .map { it.removePrefix(prefix).removeSuffix("/") }
                        .filter { it.isNotEmpty() && !it.contains('/') }
                        .sorted()
                        .toList()
                }
            }
            else -> error("Unsupported scenarios URL protocol: ${url.protocol}")
        }
    }

    private fun readResource(resourcePath: String): String? {
        val stream = ScenarioLoader::class.java.getResourceAsStream(resourcePath) ?: return null
        return stream.use { it.bufferedReader(Charsets.UTF_8).readText() }
    }

    private fun readResourceTree(resourceRootPath: String): Map<String, String> {
        val url = ScenarioLoader::class.java.getResource(resourceRootPath) ?: return emptyMap()
        return when (url.protocol) {
            "file" -> {
                val root = java.io.File(url.toURI())
                root.walkTopDown()
                    .filter { it.isFile }
                    .associate { file ->
                        val rel = file.relativeTo(root).path.replace(java.io.File.separatorChar, '/')
                        rel to file.readText()
                    }.toSortedMap()
            }
            "jar" -> {
                val prefix = resourceRootPath.removePrefix("/").removeSuffix("/") + "/"
                val jarConn = url.openConnection() as java.net.JarURLConnection
                jarConn.jarFile.use { jar ->
                    jar.entries().asSequence()
                        .filter { it.name.startsWith(prefix) && !it.isDirectory }
                        .map { entry ->
                            val rel = entry.name.removePrefix(prefix)
                            rel to jar.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                        }.toMap().toSortedMap()
                }
            }
            else -> error("Unsupported tree URL protocol: ${url.protocol}")
        }
    }
}

/** A scenario of either shape of [ScenarioLoader]. */
internal data class Scenario(
    val tier: String,
    val file: String,
    val name: String,
    val schemas: List<NamedSource>,
    /** The library set (`Codegen.generate`'s `importedSchemas`). */
    val importedSchemas: List<NamedSource>,
    /**
     * Whether the bootstrap joins the library set, as `CodegenFiles` adds it to every run. A scenario sets it, and
     * does not copy the text of the bootstrap.
     */
    val bootstrap: Boolean = false,
    /** The descriptors of the plugin, by document name (`Codegen.generate`'s `configs`). */
    val configs: Map<String, String> = emptyMap(),
    /**
     * The packed descriptors of the dependency classpath, by plugin id (`Codegen.generate`'s
     * `dependencyDescriptorDocs`, with the ids as its `classpathPluginIds`).
     */
    val dependencyDescriptors: Map<String, String> = emptyMap(),
    /**
     * Whether the library set stands for a jar built elsewhere, which may hold what this codegen refuses. An example is
     * a root with a block name of the bootstrap.
     */
    val prebuiltImports: Boolean = false,
    /** The expected Java files by path; null for a scenario that asserts none. */
    val expectedJava: Map<String, String>?,
    /** The expected message of the [xdl.gradleplugin.CodegenException]; null for a scenario that succeeds. */
    val expectedErrors: String?,
    /**
     * The expected warnings, in their order ([xdl.gradleplugin.CodegenOutput.warnings]). Null asserts nothing, and an
     * empty list asserts that there is none.
     */
    val expectedWarnings: List<String>?,
) {
    val displayId: String get() = "$tier/$file: $name"

    /** The bootstrap when [bootstrap] is set. A caller puts it first in the library set, as `CodegenFiles` does. */
    val bootstrapSchemas: List<NamedSchema> get() = if (bootstrap) BootstrapSchemas.all() else emptyList()

    /** [dependencyDescriptors] as the descriptors of jars, with the document names of jar entries. */
    val dependencyDescriptorDocs: List<PluginDescriptorDoc> get() = dependencyDescriptors.map { (id, source) ->
        PluginDescriptorDoc(id, "$id.jar!$PACKED_ROOT/$id.xdl", source)
    }
}

internal data class NamedSource(val documentName: String, val source: String)
