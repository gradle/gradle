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

import org.gradle.api.xdl.internal.UniverseComposition
import xdl.classpath.ClasspathSchemaLoader
import xdl.eval.EvalError
import xdl.eval.EvalErrorFormatter
import xdl.eval.NamedSchema
import xdl.eval.ParsedNamedSchema
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry

/**
 * The assembler of the registry of a settings evaluation from a [UniverseComposition]. The registry holds the
 * bootstrap schemas of the composition and the schemas under its classpath roots, the directories of
 * [xdl.classpath.SchemaExtractionTransform]. This object only reads the schemas that the composition names, and builds
 * the registry.
 */
object SettingsRegistryAssembler {

    /**
     * The registry of [composition], or the errors of its build.
     *
     * TODO: Keep an error in the schemas of one plugin from failing the schemas of the other plugins. Today an error of
     * the registry build fails the assembly, which then gives no registry ([SchemaRegistry.build]), and the build
     * fails. Examples of such an error are a schema that does not parse, and two declarations of one name.
     */
    fun assemble(composition: UniverseComposition): AssemblyResult {
        // The sort by document name makes the order of the extensions of a scope independent of the order of the
        // classpath resolution. So is the order of their reactions (`docs/specs/reaction-dispatch-order.md` §5).
        val classpathSchemas = ClasspathSchemaLoader.loadDirectories(composition.classpathRoots.map { it.toSchemaRoot() })
            .sortedBy { it.documentName }
        val schemas = composition.bootstrapSchemas.map { NamedSchema(it.documentName, it.source) } + classpathSchemas
        return when (val built = buildParallel(schemas)) {
            // Deliberate: the assembly reports no warning of the registry, which keeps them. The warnings are a
            // duplicate import, a block name that two extensions of one scope share, and a block name that several
            // roots share. The evaluator reports the last two where a configuration uses the name, as a located error.
            is RegistryBuildResult.Built -> AssemblyResult.Assembled(built.registry)
            is RegistryBuildResult.Errors -> AssemblyResult.Failed(
                errors = built.errors,
                schemaSourceMaps = built.schemaSourceMaps,
                diagnostics = EvalErrorFormatter.formatSchemaErrors(built.errors, built.schemaSourceMaps),
            )
        }
    }

    /**
     * The registry build of [schemas], which parses the schemas in parallel, on the common pool of a parallel stream.
     * The result is that of [SchemaRegistry.build] over [schemas]. The parse is most of the cost of the assembly
     * (measurement not recorded), and the registry build after it is serial.
     *
     * Deliberate: on a parse failure, it runs [SchemaRegistry.build] over [schemas], and does not report the failures
     * of the parallel parse. [SchemaRegistry.build] then reports the first failure in document order, with the source
     * maps of the schemas it read. A schema that does not parse fails the assembly anyway.
     */
    private fun buildParallel(schemas: List<NamedSchema>): RegistryBuildResult {
        val parsed = schemas.parallelStream().map { ParsedNamedSchema.parse(it) }.toArray().filterIsInstance<ParsedNamedSchema>()
        val anyParseFailed = parsed.size != schemas.size
        if (anyParseFailed) return SchemaRegistry.build(schemas)
        return SchemaRegistry.buildFromParsed(parsed)
    }
}

/** The result of [SettingsRegistryAssembler.assemble]. */
sealed interface AssemblyResult {

    data class Assembled(val registry: SchemaRegistry) : AssemblyResult

    data class Failed(
        /** The errors of the registry build, for a caller that reports each error. */
        val errors: List<EvalError>,
        /** The source map of each schema, by document name, which locates each of [errors]. */
        val schemaSourceMaps: Map<String, xdl.text.SourceMap>,
        /** The text of [errors] ([EvalErrorFormatter]). */
        val diagnostics: String,
    ) : AssemblyResult
}
