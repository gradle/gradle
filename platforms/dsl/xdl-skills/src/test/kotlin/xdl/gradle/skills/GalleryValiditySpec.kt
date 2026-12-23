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

package xdl.gradle.skills

import io.kotest.assertions.fail
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.eval.EvalErrorFormatter
import xdl.eval.NamedSchema
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import xdl.eval.XdlsDocResolver
import xdl.gradle.BootstrapSchemas
import xdl.text.ParseError
import xdl.text.SourceMap
import xdl.text.locationPrefix
import java.io.File
import xdl.data.ParseResult as DataParseResult
import xdl.data.Parser as DataParser
import xdl.schema.ParseResult as SchemaParseResult
import xdl.schema.Parser as SchemaParser

/**
 * The validity of the XDL files under `src/main/skills/` and `src/evals/`, those of the Gradle skills and those of the
 * fixture builds of the behavior-eval harness:
 *
 * - every `.xdls` and `.xdl` file of [Galleries.all] parses;
 * - the schema of the plugin gallery, with the bootstrap schema, builds a registry with no error and resolves its doc
 *   references.
 *
 * A `.gradle.xdl` script and a plugin descriptor are only parsed here. Their evaluation takes the routing and the
 * bootstrap schema of a patched Gradle distribution. `GalleryEndToEndSpec` runs the scripts of the two galleries, and
 * the descriptor of the plugin gallery, in such a distribution. Nothing in this module evaluates the eval fixtures.
 */
class GalleryValiditySpec : FunSpec({

    context("enumeration guard") {
        test("every XDL file under src/main/skills/ and src/evals/ is covered by an enumerated gallery root") {
            val enumerated = Galleries.all.flatMap { Galleries.files(it, "xdls") + Galleries.files(it, "xdl") }.toSet()
            val escaped = (Galleries.allSkillFiles() - enumerated).map(Galleries::label)
            withClue(
                "these .xdls/.xdl files are outside every enumerated gallery root, so nothing validates " +
                    "them — add their directory to Galleries.galleryDirs (or move them under one): $escaped",
            ) {
                escaped shouldBe emptyList()
            }
        }
    }

    context("parse tier") {
        context("every gallery schema parses") {
            Galleries.all.flatMap { Galleries.files(it, "xdls") }.forEach { file ->
                test(Galleries.label(file)) {
                    when (val r = SchemaParser.parse(file.name, file.readText())) {
                        is SchemaParseResult.Valid -> {}
                        is SchemaParseResult.Invalid -> fail(r.errors.render(file.name, r.sourceMap))
                    }
                }
            }
        }

        context("every gallery config parses") {
            Galleries.all.flatMap { Galleries.files(it, "xdl") }.forEach { file ->
                test(Galleries.label(file)) {
                    when (val r = DataParser.parse(file.name, file.readText())) {
                        is DataParseResult.Valid -> {}
                        is DataParseResult.Invalid -> fail(r.errors.render(file.name, r.sourceMap))
                    }
                }
            }
        }
    }

    context("evaluate tier") {
        test("demo-plugin.xdls composes with the bootstrap Settings schema") {
            val schema = Galleries.pluginAuthoring.resolve("demo-plugin.xdls")
            val registry = buildRegistryOrFail(BootstrapSchemas.all() + NamedSchema(schema.name, schema.readText()))
            assertDocReferencesResolve(registry, schema)
        }
    }
})

private fun buildRegistryOrFail(schemas: List<NamedSchema>): SchemaRegistry =
    when (val r = SchemaRegistry.build(schemas)) {
        is RegistryBuildResult.Built -> r.registry
        is RegistryBuildResult.Errors ->
            fail("registry build failed:\n" + EvalErrorFormatter.formatSchemaErrors(r.errors, r.schemaSourceMaps))
    }

private fun assertDocReferencesResolve(registry: SchemaRegistry, file: File) {
    val source = file.readText()
    val parsed = SchemaParser.parse(file.name, source)
    require(parsed is SchemaParseResult.Valid) { "${file.name} failed to parse" }
    val warnings = XdlsDocResolver(registry).warningsFor(file.name, parsed.file, parsed.sourceMap)
        .map { "${locationPrefix(file.name, parsed.sourceMap.resolve(it.loc))}:${it.message}" }
    withClue("unresolved doc references in ${Galleries.label(file)}") { warnings shouldBe emptyList() }
}

/**
 * The parse errors on one line, each located by `locationPrefix`, which writes the prefix of `EvalErrorFormatter`'s
 * lines too. `:xdl-eval` has no formatter of parse errors.
 */
private fun List<ParseError>.render(name: String, sm: SourceMap): String =
    joinToString("; ") { e -> "${locationPrefix(name, sm.resolve(e.loc))}: ${e.message}" }
