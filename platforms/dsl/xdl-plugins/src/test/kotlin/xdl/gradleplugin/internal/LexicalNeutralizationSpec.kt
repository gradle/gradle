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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.Codepoint
import io.kotest.property.arbitrary.of
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll

/** The rewrite of doc text by [neutralizeLexicalHazards], as its doc comment states it. */
class LexicalNeutralizationSpec : FunSpec({

    test("an eligible `\\u` is rewritten so javac reads it as six literal characters") {
        neutralizeLexicalHazards("under \\usr/local") shouldBe "under \\u005cusr/local"
        neutralizeLexicalHazards("\\u000A") shouldBe "\\u005cu000A"
        neutralizeLexicalHazards("caf\\u00e9") shouldBe "caf\\u005cu00e9"
    }

    test("a backslash not followed by `u` is left alone — it is not an escape") {
        neutralizeLexicalHazards("C:\\temp\\n") shouldBe "C:\\temp\\n"
        neutralizeLexicalHazards("trailing \\") shouldBe "trailing \\"
    }

    test("eligibility counts preceding backslashes — `\\\\u` is already inert, `\\\\\\u` is not") {
        neutralizeLexicalHazards("\\\\u000A") shouldBe "\\\\u000A"
        neutralizeLexicalHazards("\\\\\\u000A") shouldBe "\\\\\\u005cu000A"
        neutralizeLexicalHazards("\\\\\\\\u000A") shouldBe "\\\\\\\\u000A"
    }

    test("every CR is dropped, CRLF and lone CR alike") {
        neutralizeLexicalHazards("line one\r\nline two\r") shouldBe "line one\nline two"
        neutralizeLexicalHazards("mid\r int injected();") shouldBe "mid int injected();"
    }

    test("the CR drop runs FIRST, so it cannot expose a new escape") {
        // A backslash, a carriage return and `u000A`, which form an escape after the pass drops the carriage return.
        neutralizeLexicalHazards("\\\ru000A") shouldBe "\\u005cu000A"
    }

    test("text with neither hazard comes through identical") {
        val text = "Globs such as `src/**/*.kt` and */ are fine.\n\n- bullet"
        neutralizeLexicalHazards(text) shouldBe text
    }

    test("law: no eligible `\\u` survives except the pass's own, and undoing it restores the input") {
        // The alphabet spells an escape opener and a hexadecimal tail. It has no `5` and no `c`, so that no input
        // holds `\u005c` and the undo is unambiguous.
        val alphabet = Arb.of(listOf('\\', 'u', 'a', '0').map { Codepoint(it.code) })
        checkAll(Arb.string(0..12, alphabet)) { input ->
            val output = neutralizeLexicalHazards(input)
            withClue("input=<$input> output=<$output>") {
                eligibleEscapeOpeners(output).all { output.startsWith("\\u005c", it) } shouldBe true
                output.replace("\\u005c", "\\") shouldBe input
            }
        }
    }

    test("the eligibility oracle finds the openers javac would") {
        // The law checks the pass against this oracle.
        eligibleEscapeOpeners("\\u0041") shouldBe listOf(0)
        eligibleEscapeOpeners("\\\\u0041") shouldBe emptyList()
        eligibleEscapeOpeners("\\\\\\u0041") shouldBe listOf(2)
        eligibleEscapeOpeners("no escapes here") shouldBe emptyList()
    }
})

/**
 * The indices of the backslashes that open a Unicode escape for javac (JLS 3.3), the oracle of the law.
 *
 * Deliberate: it is written apart from [neutralizeLexicalHazards], and does not reuse its scan, so that the law
 * compares two readings of JLS 3.3.
 */
private fun eligibleEscapeOpeners(text: String): List<Int> =
    text.indices.filter { i ->
        if (text[i] != '\\' || i + 1 >= text.length || text[i + 1] != 'u') return@filter false
        var preceding = 0
        var j = i - 1
        while (j >= 0 && text[j] == '\\') { preceding++; j-- }
        preceding % 2 == 0
    }
