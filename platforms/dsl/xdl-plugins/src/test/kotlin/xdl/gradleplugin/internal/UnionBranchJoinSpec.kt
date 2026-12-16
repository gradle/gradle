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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import xdl.eval.NamedSchema
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import xdl.gradleplugin.CodegenException
import xdl.gradleplugin.ParsedSchema
import xdl.schema.ParseResult
import xdl.schema.Parser

/**
 * The internal error of [JavaGenerator] when the spelled branches of a union do not join with the registry's. No schema
 * causes it (see `leavesOf` and `registryDisagreement` in `JavaGenerator.kt`). A test parses the universe from one
 * schema. It builds the registry from another, which declares the union with other branches or declares no such union.
 */
class UnionBranchJoinSpec : FunSpec({

    fun parse(source: String): ParsedSchema =
        when (val result = Parser.parse("schema.xdls", source)) {
            is ParseResult.Valid -> ParsedSchema("schema.xdls", result.file, result.sourceMap)
            is ParseResult.Invalid -> error("schema did not parse: ${result.errors.first().message}")
        }

    fun registryOf(source: String): SchemaRegistry =
        when (val built = SchemaRegistry.build(listOf(NamedSchema("other.xdls", source)))) {
            is RegistryBuildResult.Built -> built.registry
            is RegistryBuildResult.Errors -> error("registry build failed: ${built.errors.map { it.message }}")
        }

    /** The message of the refusal of [declared], generated against a registry built from [resolved]. */
    fun disagreement(declared: String, resolved: String): String {
        val universe = SchemaUniverse.build(listOf(parse(declared)))
        val thrown = runCatching { JavaGenerator.generate(universe, universe, registryOf(resolved)) }.exceptionOrNull()
        check(thrown is CodegenException) { "expected a CodegenException, got $thrown" }
        return thrown.message!!
    }

    // The name of `type U`, at line 3, column 6 of each `declared` below, where `JavaGenerator.at` locates a failure
    // with no position.
    val atUnionName = "schema.xdls:3:6:"

    test("a resolved branch the declaration does not spell is an internal error at the union") {
        val message = disagreement(
            declared = """
                package org.example

                type U = Int | String
            """.trimIndent(),
            resolved = """
                package org.example

                type U = Int | Bool
            """.trimIndent(),
        )
        message shouldStartWith "${atUnionName}internal error: codegen cannot match the branches of union 'U' "
        message shouldContain "it resolved a branch labelled 'Bool' that the declaration does not spell"
        message shouldContain "generator/registry disagreement, not a mistake in this schema"
    }

    test("a spelled branch nothing resolved is an internal error too") {
        val message = disagreement(
            declared = """
                package org.example

                type U = Int | String | Bool
            """.trimIndent(),
            resolved = """
                package org.example

                type U = Int | String
            """.trimIndent(),
        )
        message shouldStartWith atUnionName
        message shouldContain "the declaration spells [Bool], which it resolved no branch for"
    }

    test("an entry that is not a union at all is reported, never skipped") {
        val message = disagreement(
            declared = """
                package org.example

                type U = Int | String
            """.trimIndent(),
            resolved = """
                package org.example

                type U = Int
            """.trimIndent(),
        )
        message shouldContain "it resolved to 'Int', which is not a union"
    }

    test("a missing entry is reported, never skipped") {
        val message = disagreement(
            declared = """
                package org.example

                type U = Int | String
            """.trimIndent(),
            resolved = """
                package org.example

                type V = Int | String
            """.trimIndent(),
        )
        message shouldContain "it resolved to no entry at all"
    }

    test("agreeing schemas generate, so the disagreements above are the join and not the setup") {
        val source = """
            package org.example

            type U = Int | String
        """.trimIndent()
        val universe = SchemaUniverse.build(listOf(parse(source)))
        JavaGenerator.generate(universe, universe, registryOf(source)).files.keys shouldBe setOf("org/example/U.java")
    }
})
