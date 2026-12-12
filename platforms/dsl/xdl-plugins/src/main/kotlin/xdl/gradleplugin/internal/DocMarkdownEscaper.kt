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

import xdl.text.DocMarkdownSpans
import xdl.text.DocReferenceScanner
import xdl.text.DocReferenceSite

/**
 * The escaper of the text of a schema's XDL doc comment, for the JEP 467 doc comment of the generated Java. It
 * escapes, in prose, three forms: a `[`, a `{@` and a line-leading `@`. Javadoc reads each as a reference or a tag,
 * where CommonMark reads text. It copies the rest unchanged; see `docs/specs/xdls-doc-references.md` §10.2 for the
 * rules and their reasons.
 *
 * [DocMarkdownSpans] finds where the prose is, by the span rules under which [DocReferenceScanner] finds a reference
 * (§4). The escaper copies each opaque range unchanged, such as a code span, a fenced block, or an inline link or
 * image. Today a tag or a reference form inside a link then reaches javadoc unescaped, an open question of
 * §10.2. [neutralizeLexicalHazards] handles the Java lexical hazards, in code as in prose.
 *
 * The escaper places the translation of each doc reference (§5) in the `[` rule (§10.2). At each `[` of prose,
 * [DocReferenceScanner.matchAt] gives the reference form that opens there, and a translation replaces the form
 * ([escape]).
 *
 * Deliberate: the escaper finds each form in its walk, and not by a second scan of the text, which would have offsets
 * to keep in step.
 */
internal object DocMarkdownEscaper {

    /**
     * `@` as a numeric character reference. Javadoc splits its tags out of the comment text before it renders the
     * Markdown, and a numeric character reference opens no tag. CommonMark decodes it to the `@` that the author
     * wrote.
     */
    private const val AT = "&#64;"

    /**
     * The escaped form of [text]. It asks [translate] for the translation of each reference form in prose, and
     * escapes the `[` of a form whose translation is null. It does not ask about a form in code, or about one whose
     * `[` the author escaped.
     */
    fun escape(text: String, translate: (DocReferenceSite) -> String?): String {
        if (text.isEmpty()) return text
        val out = StringBuilder(text.length + 8)
        // The end of the last image form, `![alt]` or `![alt][Name]`, which is not a reference
        // (`docs/specs/xdls-doc-references.md` §2).
        //
        // Deliberate: the walk does not skip an image form, which `DocReferenceScanner.Match` lets a walk do, since
        // each `[` in it takes the `[` rule. Instead, it translates no form that starts before this end.
        var imageEnd = 0

        // The `[` rule, with the translation of a reference form. The result is the count of characters it uses.
        fun appendBracket(i: Int, end: Int, precedingBackslashes: Int): Int {
            val match = DocReferenceScanner.matchAt(text, i, end, precedingBackslashes)
            val isImageForm = match.site == null && match.consumed > 1
            if (isImageForm) imageEnd = i + match.consumed
            val replacement = if (i < imageEnd) null else match.site?.let(translate)
            if (replacement != null) {
                out.append(replacement)
                return match.consumed
            }
            out.append("\\[")
            return 1
        }

        // With each opaque range copied, the output is the input with only its prose escaped (see
        // `DocMarkdownSpans.walk`).
        DocMarkdownSpans.walk(
            text,
            onOpaque = { start, end -> out.append(text, start, end) },
            onProse = { i, end, lineStart, precedingBackslashes ->
                // A `[` that the author escaped opens no reference for javadoc, and `matchAt` refuses it too.
                if (text[i] == '[' && !DocMarkdownSpans.isEscaped(precedingBackslashes)) {
                    appendBracket(i, end, precedingBackslashes)
                } else {
                    appendOther(out, text, i, lineStart)
                }
            },
        )
        return out.toString()
    }

    /** The count of the characters at [i] that it uses. Appends them to [out], escaped by the two `@` rules. */
    private fun appendOther(out: StringBuilder, text: String, i: Int, lineStart: Boolean): Int {
        // A `{@` after a backslash is escaped too, and renders as the same `{@`.
        if (text.startsWith("{@", i)) {
            out.append('{').append(AT)
            return 2
        }
        // A `@` after a backslash is not line-leading, and JDK 25's javadoc reads `\@` as text.
        if (lineStart && text[i] == '@') out.append(AT) else out.append(text[i])
        return 1
    }
}
