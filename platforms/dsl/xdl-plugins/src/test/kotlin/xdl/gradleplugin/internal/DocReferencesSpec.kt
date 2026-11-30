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
import xdl.eval.DocScope
import xdl.eval.NamedSchema
import xdl.eval.QName
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry
import xdl.eval.XdlsDocResolver

/**
 * The translation that [DocReferences.translationOf] gives a reference over a real registry, and in particular the
 * italic form of a quotation slot (`isQuotationSlot` in `DocReferences.kt`). [DocJavaReferenceSpec] checks the
 * targets, and `codegen-scenarios/docs/doc-references.yaml` the generated files.
 */
class DocReferencesSpec : FunSpec({

    val schema = """
        package org.example

        root Settings {
          settings {
            port: Int
            defaults: [default]?
            presets: [String: default]?
          }
        }
    """.trimIndent()

    val registry = when (val built = SchemaRegistry.build(listOf(NamedSchema("s.xdls", schema)))) {
        is RegistryBuildResult.Built -> built.registry
        is RegistryBuildResult.Errors -> error("registry build failed: ${built.errors.map { it.message }}")
    }

    val scope = DocScope(
        packageParts = listOf("org", "example"),
        imports = emptyList(),
        enclosingDecl = QName(listOf("org", "example", "Settings")),
    )

    fun translate(text: String): String {
        // The schema declares no union, so `translationOf` does not call the carrier.
        val refs = DocReferences(XdlsDocResolver(registry), scope, "org.example") { _, branchType, _ ->
            CarriedBranch.Permitted(branchType)
        }
        return DocMarkdownEscaper.escape(text) { site -> refs.translationOf(site, text) }
    }

    test("a reference to a [default] slot is italic display text, with no link") {
        translate("Rules live in [defaults].") shouldBe "Rules live in _defaults (schema only)_."
    }

    test("a reference to a [String: default] slot is italic too — the map twin is the same slot") {
        translate("Named ones live in [presets].") shouldBe
            "Named ones live in _presets (schema only)_."
    }

    test("a dotted quotation reference renders the name as written") {
        translate("See [Settings.defaults].") shouldBe "See _Settings.defaults (schema only)_."
    }

    test("a two-part quotation reference keeps the author's display half") {
        translate("See [the rule host][defaults].") shouldBe "See _the rule host (schema only)_."
    }

    test("an ordinary property of the same declaration still links — only the slot is italic") {
        translate("Bound to [port], hosted by [defaults].") shouldBe
            "Bound to [port][#port()], hosted by _defaults (schema only)_."
    }

    test("a quotation reference raises no warning: it resolved") {
        XdlsDocResolver(registry).let { resolver ->
            val site = xdl.text.DocReferenceScanner.scan("[defaults]").single()
            resolver.warnings(
                listOf(
                    xdl.eval.ResolvedDocReference(
                        site = site,
                        resolution = resolver.resolve(site, scope),
                        documentName = "s.xdls",
                        loc = 0,
                        endLoc = 10,
                        segments = site.segments,
                    ),
                ),
            ) shouldBe emptyList()
        }
    }
})
