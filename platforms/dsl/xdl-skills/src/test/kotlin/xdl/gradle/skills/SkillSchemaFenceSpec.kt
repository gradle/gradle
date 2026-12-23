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
import xdl.gradle.BootstrapSchemas
import xdl.schema.ParseResult
import xdl.schema.Parser
import xdl.schema.ast.ExtensionDecl
import xdl.schema.ast.PropertyDecl
import xdl.schema.ast.RecordDecl
import xdl.schema.ast.SchemaFile
import xdl.schema.ast.RootDecl
import xdl.schema.ast.TopLevelDecl
import xdl.schema.ast.TraitDecl
import xdl.schema.ast.TypeAliasDecl
import xdl.text.SourceMap
import java.io.File

/**
 * The schema text that the Gradle skills' markdown restates, in the ` ```schema ` fences under
 * the Gradle skills of `src/main/skills/`. A checked fence parses. Each of its declarations whose simple
 * name the bootstrap schema ([BootstrapSchemas.all]) declares matches that declaration in its kind, its `closed`
 * modifier and its properties. A root matches in its `with` clause and its block name too, and an alias in its
 * right-hand side.
 *
 * Which fences the test checks is the rule of [SchemaFence.isDeclarationFence]. Today it checks none; see the `TODO`
 * there. The inventory test prints each fence, and whether the test checks or skips it.
 *
 * Deliberate: this is a spec of its own, not a part of `GalleryValiditySpec`. Its input is markdown and not the
 * gallery files, and most of its code lifts the fences and compares their declarations.
 */
class SkillSchemaFenceSpec : FunSpec({

    val fences = SchemaFence.under(Galleries.gradleSkills)
    val checked = fences.filter { it.isDeclarationFence }
    val skipped = fences - checked.toSet()
    val bootstrap = BootstrapSchemas.all().single().let { schema ->
        when (val r = Parser.parse(schema.documentName, schema.source)) {
            is ParseResult.Valid -> ParsedSchema(schema.source, r.file, r.sourceMap)
            is ParseResult.Invalid -> error("the bootstrap schema itself failed to parse: ${r.errors}")
        }
    }

    test("```schema fence inventory") {
        val lines = buildList {
            add("```schema fences under ${Galleries.label(Galleries.gradleSkills)}: ${fences.size} " +
                "(${checked.size} checked, ${skipped.size} skipped)")
            fences.groupBy { it.file }.forEach { (file, inFile) ->
                val keptHere = inFile.count { it.isDeclarationFence }
                add("  ${Galleries.label(file)}: ${inFile.size} fence(s), $keptHere kept, ${inFile.size - keptHere} skipped")
                inFile.forEach { fence ->
                    if (fence.isDeclarationFence) {
                        val names = fence.parsed?.file?.decls.orEmpty().map { it.name.name }
                        val mirrored = names.filter { bootstrap.declOrNull(it) != null }
                        add("    line ${fence.startLine}: CHECKED — declares $names; " +
                            "compared against the bootstrap: ${mirrored.ifEmpty { "(none — illustrative only)" }}")
                    } else {
                        add("    line ${fence.startLine}: skipped — opens with `${fence.firstMeaningfulLine}`")
                    }
                }
            }
        }
        println(lines.joinToString("\n"))
        withClue("no ```schema fence found under ${Galleries.gradleSkills} — the guard would be vacuous") {
            fences.isNotEmpty() shouldBe true
        }
        val openers = SchemaFence.markdownFenceOpeners(Galleries.gradleSkills)
        withClue("a ```schema fence opener was not lifted by SchemaFence.under:\n${openers.joinToString("\n")}") {
            openers.size shouldBe fences.size
        }
    }

    context("parse tier") {
        context("every checked ```schema fence parses") {
            checked.forEach { fence ->
                test(fence.label) {
                    when (val r = Parser.parse(fence.label, fence.text)) {
                        is ParseResult.Valid -> {}
                        is ParseResult.Invalid -> fail(
                            r.errors.joinToString("; ") { e ->
                                "${fence.at(r.sourceMap, e.loc)}: ${e.message}"
                            },
                        )
                    }
                }
            }
        }
    }

    context("mirror tier") {
        context("every fence declaration that mirrors a bootstrap declaration matches it") {
            checked.forEach { fence ->
                val parsed = fence.parsed ?: return@forEach // the parse tier reports this fence
                parsed.file.decls.forEach { decl ->
                    val real = bootstrap.declOrNull(decl.name.name) ?: return@forEach // illustrative, not a mirror
                    test("${fence.label} — ${decl.kindLabel} ${decl.name.name}") {
                        val where = "${fence.at(parsed.sourceMap, decl.name.loc)} (${decl.kindLabel} ${decl.name.name})"

                        withClue("$where: declaration KIND differs from the real bootstrap's") {
                            decl.kindLabel shouldBe real.kindLabel
                        }

                        // A mirror that drops or adds `closed` states another contract of extension
                        // (`docs/specs/extension-targets.md` §4.1).
                        withClue(
                            "$where: the `closed` modifier differs from the real bootstrap's — `closed` " +
                                "withdraws the body from extension, so dropping it (or adding it) here " +
                                "documents a different contract",
                        ) {
                            decl.isClosed shouldBe real.isClosed
                        }

                        when (decl) {
                            // A trait or record mirror may hold a subset of the declaration's properties. Each
                            // property it holds is in the bootstrap declaration, with the same type.
                            is TraitDecl, is RecordDecl ->
                                decl.propertyDecls.forEach { p ->
                                    val realProp = real.propertyDecls.firstOrNull { it.name.name == p.name.name }
                                    withClue(
                                        "$where: property `${p.name.name}` is documented here but the real " +
                                            "bootstrap declares only ${real.propertyDecls.map { it.name.name }}",
                                    ) { (realProp != null) shouldBe true }
                                    withClue(
                                        "$where: property `${p.name.name}` — type differs from the bootstrap's",
                                    ) {
                                        parsed.typeText(p) shouldBe bootstrap.typeText(realProp!!)
                                    }
                                }

                            // A root mirror holds the whole root. Its properties and the traits of its `with`
                            // clause equal the bootstrap's as sets. For the order of properties, see `README.md`,
                            // "Record Types".
                            is RootDecl -> {
                                val realRoot = real as RootDecl
                                withClue("$where: `with`-clause traits differ from the bootstrap's") {
                                    decl.traits.map { it.name.parts.last().name }.sorted() shouldBe
                                        realRoot.traits.map { it.name.parts.last().name }.sorted()
                                }
                                withClue("$where: body block name differs from the bootstrap's") {
                                    decl.root.blockName.name shouldBe realRoot.root.blockName.name
                                }
                                withClue(
                                    "$where: the documented root property list is not the bootstrap's — a new " +
                                        "bootstrap property must be documented here, a removed one dropped",
                                ) {
                                    decl.root.properties.map(parsed::signature).sorted() shouldBe
                                        realRoot.root.properties.map(bootstrap::signature).sorted()
                                }
                            }

                            is TypeAliasDecl -> withClue("$where: alias right-hand side differs from the bootstrap's") {
                                parsed.text(decl.type.loc, decl.type.endLoc) shouldBe
                                    bootstrap.text((real as TypeAliasDecl).type.loc, real.type.endLoc)
                            }

                            is ExtensionDecl -> {} // the bootstrap schema declares no extension
                        }
                    }
                }
            }
        }
    }
})

/** A ` ```schema ` fence of a markdown file. */
private class SchemaFence(val file: File, val startLine: Int, val text: String) {

    /** The path and the line of the fence's opening marker, which a failure of the fence reports. */
    val label: String = "${Galleries.label(file)}:$startLine"

    /** The first line that is neither blank nor a `//` comment, which [isDeclarationFence] reads. */
    val firstMeaningfulLine: String = text.lineSequence()
        .map(String::trim)
        .firstOrNull { it.isNotEmpty() && !it.startsWith("//") }
        .orEmpty()

    /**
     * Whether the test checks the fence as a mirror of bootstrap declarations, which it does when its first meaningful
     * line opens with a keyword of [DECLARATION_KEYWORDS]. A mirror quotes declarations out of their file, with no
     * `package` or `import`. The test skips any other fence, such as an illustration of a schema of its own.
     *
     * TODO: Check a fence whose first meaningful line opens with `closed` before a declaration keyword. Today the test
     * skips it, and the two bootstrap mirrors of the skills open with `closed`, so the mirror tier compares no
     * declaration.
     */
    val isDeclarationFence: Boolean =
        firstMeaningfulLine.substringBefore(' ') in DECLARATION_KEYWORDS

    val parsed: ParsedSchema? =
        (Parser.parse(label, text) as? ParseResult.Valid)?.let { ParsedSchema(text, it.file, it.sourceMap) }

    /**
     * The location of [loc], an offset in the fence's text, as `path:line:column` in the markdown file. The fence's
     * text starts on the line after the opening marker.
     */
    fun at(sourceMap: SourceMap, loc: Int): String {
        val inFence = sourceMap.resolve(loc)
        return "${Galleries.label(file)}:${startLine + inFence.line}:${inFence.column}"
    }

    companion object {
        val DECLARATION_KEYWORDS = setOf("root", "record", "trait", "extension", "type")

        /**
         * The opening marker of a ` ```schema ` fence, in the general form of CommonMark: three or more backticks or
         * tildes, and `schema` as the first word of the info string.
         *
         * Deliberate: it is a pattern, not the string ` ```schema `. The string misses an opener of four backticks or
         * with a title, and [under] would drop the fence of that opener with no failure.
         */
        val OPEN = Regex("^\\s*(`{3,}|~{3,})\\s*schema\\b")

        /** The ` ```schema ` fences of the markdown files under [root], by path, then in the order of each file. */
        fun under(root: File): List<SchemaFence> = Galleries.files(root, "md").flatMap { file ->
            val lines = file.readText().lines()
            buildList {
                var i = 0
                while (i < lines.size) {
                    val marker = OPEN.find(lines[i])?.groupValues?.get(1)
                    if (marker != null) {
                        // A line that holds only a run of the opener's character, at least as long as the
                        // opener, closes the fence (CommonMark §4.5).
                        val close = Regex("^\\s*${marker[0]}{${marker.length},}\\s*$")
                        val start = i
                        val body = ArrayList<String>()
                        i++
                        while (i < lines.size && !close.matches(lines[i])) body.add(lines[i++])
                        add(SchemaFence(file, start + 1, body.joinToString("\n") + "\n"))
                    }
                    i++
                }
            }
        }

        /**
         * The lines under [root] that open a ` ```schema ` fence, each as `path:line: text`. The inventory test fails
         * when [under] does not lift one fence for each.
         */
        fun markdownFenceOpeners(root: File): List<String> = Galleries.files(root, "md").flatMap { file ->
            file.readText().lines().withIndex()
                .filter { (_, line) -> OPEN.containsMatchIn(line) }
                .map { (n, line) -> "${Galleries.label(file)}:${n + 1}: ${line.trim()}" }
        }
    }
}

/** A parsed schema with its text, in which the comparisons read the spelling of a type. */
private class ParsedSchema(val source: String, val file: SchemaFile, val sourceMap: SourceMap) {

    fun declOrNull(name: String): TopLevelDecl? = file.decls.firstOrNull { it.name.name == name }

    fun text(from: Int, to: Int): String = normalize(source.substring(from, to))

    /**
     * The type of [p] as written, its [normalize]d text, with the `?` marker. The parser records the marker on the
     * [PropertyDecl], not in the range of the type.
     *
     * Deliberate: the comparison reads the text of the type, not a rendering of its AST. The AST has no printer, and
     * a rendering written here would be a second spelling of the language.
     */
    fun typeText(p: PropertyDecl): String = text(p.type.loc, p.type.endLoc) + if (p.optional) "?" else ""

    /** The property as `name: Type`, the element of the set that the root comparison compares. */
    fun signature(p: PropertyDecl): String = "${p.name.name}: ${typeText(p)}"

    private companion object {
        val WHITESPACE = Regex("\\s+")

        /** The punctuation of a type, with the whitespace around it. */
        val PUNCTUATION = Regex("""\s*([\[\]:?|,&()])\s*""")

        /**
         * [text] with no whitespace around the punctuation of a type, and one space for each other run of
         * whitespace. A mirror may then lay out a type its own way, such as `[ String ]?`, while a change of the type
         * still differs.
         */
        fun normalize(text: String): String =
            text.replace(PUNCTUATION, "$1").replace(WHITESPACE, " ").trim()
    }
}

private val TopLevelDecl.kindLabel: String
    get() = when (this) {
        is RootDecl -> "root"
        is RecordDecl -> "record"
        is TraitDecl -> "trait"
        is ExtensionDecl -> "extension"
        is TypeAliasDecl -> "type"
    }

/** Whether the declaration carries the `closed` modifier, which a type alias cannot carry. */
private val TopLevelDecl.isClosed: Boolean
    get() = when (this) {
        is RootDecl -> closed
        is RecordDecl -> closed
        is TraitDecl -> closed
        is ExtensionDecl -> closed
        is TypeAliasDecl -> false
    }

private val TopLevelDecl.propertyDecls: List<PropertyDecl>
    get() = when (this) {
        is TraitDecl -> properties
        is RecordDecl -> properties
        is RootDecl -> root.properties
        is ExtensionDecl -> root.properties
        is TypeAliasDecl -> emptyList()
    }
