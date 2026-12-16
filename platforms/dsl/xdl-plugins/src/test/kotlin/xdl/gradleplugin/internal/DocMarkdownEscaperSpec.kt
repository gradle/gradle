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

/**
 * The escape of doc text by [DocMarkdownEscaper], and the text that it copies unchanged, as its doc comment states
 * them. The cases of inline links, code spans and fences check, through the escaper, the span rules of
 * [xdl.text.DocMarkdownSpans].
 */
class DocMarkdownEscaperSpec : FunSpec({

    fun escape(text: String) = DocMarkdownEscaper.escape(text) { null }

    /** The escape of [text] with [replacement] as the translation of the form written [form], and of no other form. */
    fun escape(text: String, form: String, replacement: String) =
        DocMarkdownEscaper.escape(text) { site ->
            replacement.takeIf { text.substring(site.start, site.end) == form }
        }

    context("prose") {
        test("a reference link's opener is escaped; its closer needs no help") {
            escape("Takes a [Dependency] and a [T].") shouldBe "Takes a \\[Dependency] and a \\[T]."
        }

        test("a `[` the author already escaped is left alone") {
            escape("An explicit \\[Foo] escape") shouldBe "An explicit \\[Foo] escape"
            // Two backslashes, an escaped backslash before an unescaped `[`.
            escape("A literal \\\\[Foo] backslash") shouldBe "A literal \\\\\\[Foo] backslash"
        }

        test("javadoc tags become a numeric character reference, which cannot start a tag") {
            escape("Prefer {@code x} here.") shouldBe "Prefer {&#64;code x} here."
            escape("@param x the thing") shouldBe "&#64;param x the thing"
            escape("   @return nothing") shouldBe "   &#64;return nothing"
            escape("mail me @ home") shouldBe "mail me @ home"
            // A backslash before a `{@`, and before the `@` of a line (see `DocMarkdownEscaper`).
            escape("\\{@code x}") shouldBe "\\{&#64;code x}"
            escape("\\@param x") shouldBe "\\@param x"
        }

        test("CommonMark keeps the meaning it already has") {
            val text = "# A heading\n> and a quote\n\nProvider<List<T>> and a & b and &amp; and C:\\bin\n\n" +
                "**Strong**, *em*, snake_case, a --- break and:\n\n- one\n- two"
            escape(text) shouldBe text
        }

        test("text with nothing to escape is returned unchanged") {
            val text = "Globs such as `src/**/*.kt` and a bare */ are fine.\n\nSecond paragraph."
            escape(text) shouldBe text
        }

        test("the escaped-name note codegen appends is a code span, so it survives whole") {
            escape("xdl property `for`.") shouldBe "xdl property `for`."
        }
    }

    context("inline links") {
        test("an inline link is copied through untouched") {
            val text = "See [the docs](https://example.com/x) for more."
            escape(text) shouldBe text
        }

        test("an angle-bracket destination is a destination too") {
            val text = "See [the docs](<https://example.com/a b>) now."
            escape(text) shouldBe text
        }

        test("an image is an inline link with a `!`") {
            val text = "![a diagram](https://example.com/d.png) shows it."
            escape(text) shouldBe text
        }

        test("a label may hold a code span, whose `]` does not close it") {
            escape("[a `]` span](https://example.com) and [T].") shouldBe
                "[a `]` span](https://example.com) and \\[T]."
        }

        test("a label's brackets nest") {
            escape("[an [inner] label](https://example.com) then [T].") shouldBe
                "[an [inner] label](https://example.com) then \\[T]."
        }

        test("a destination's parentheses balance") {
            val text = "[wiki](https://example.com/Foo_(bar)) here."
            escape(text) shouldBe text
        }

        test("a shortcut reference beside a link: only the reference is escaped") {
            escape("A [Foo] and a [Label](https://example.com).") shouldBe
                "A \\[Foo] and a [Label](https://example.com)."
            // The two-part form.
            escape("A [text][Foo] link") shouldBe "A \\[text]\\[Foo] link"
        }

        test("no matching `]`, or a `]` not followed by `(`, falls back to escaping") {
            escape("An unclosed [Label( url) still escapes") shouldBe
                "An unclosed \\[Label( url) still escapes"
            escape("A spaced [Label] (url) is not a link") shouldBe
                "A spaced \\[Label] (url) is not a link"
        }

        test("an autolink passes because nothing escapes `<`") {
            escape("Visit <https://example.com/docs> and [T].") shouldBe
                "Visit <https://example.com/docs> and \\[T]."
        }
    }

    context("code spans") {
        test("a span's content is exempt, the prose around it is not") {
            escape("Prose [T] but a span `[T]` then [U]") shouldBe "Prose \\[T] but a span `[T]` then \\[U]"
        }

        test("runs pair by length, so a double-backtick span can hold a single backtick") {
            escape("``a ` [b]`` and [c]") shouldBe "``a ` [b]`` and \\[c]"
        }

        test("an unmatched opener is literal text and scanning continues after it") {
            escape("An unmatched ` opener leaves [T] escaped") shouldBe
                "An unmatched ` opener leaves \\[T] escaped"
            // A run of two backticks, with only a run of one after it.
            escape("``a` [b]") shouldBe "``a` \\[b]"
        }

        test("a span may cross a line inside one paragraph, but never a blank line") {
            escape("open `a [x]\nb` close [y]") shouldBe "open `a [x]\nb` close \\[y]"
            // A backtick on each side of a blank line.
            escape("open ` [x]\n\nb ` [y]") shouldBe "open ` \\[x]\n\nb ` \\[y]"
        }
    }

    context("translated references") {
        test("a translated form is emitted verbatim, and the walk resumes past it") {
            escape("Built by [JavaLibrary]; see [T].", "[JavaLibrary]", "[JavaLibrary][JavaLibrary_]") shouldBe
                "Built by [JavaLibrary][JavaLibrary_]; see \\[T]."
        }

        test("a two-part form is replaced whole — neither half survives to be re-read") {
            escape("See [the loop][for] and [x].", "[the loop][for]", "[the loop][for_]") shouldBe
                "See [the loop][for_] and \\[x]."
        }

        test("an untranslated form still takes the `[` rule") {
            escape("A [Missing] name.") shouldBe "A \\[Missing] name."
        }

        test("a form the walker never reaches as prose is never offered for translation") {
            escape("Not `[Server]` here.", "[Server]", "[Server][Server]") shouldBe "Not `[Server]` here."
            escape("```\n[Server]\n```", "[Server]", "[Server][Server]") shouldBe "```\n[Server]\n```"
        }

        test("a `[` the author escaped is never translated") {
            escape("An explicit \\[Foo] escape", "[Foo]", "[Foo][Foo_]") shouldBe "An explicit \\[Foo] escape"
        }

        test("an image reference is not a reference, and its brackets still escape") {
            escape("See ![alt][Foo] here.", "[Foo]", "[Foo][Foo_]") shouldBe "See !\\[alt]\\[Foo] here."
        }
    }

    context("fenced blocks") {
        test("a fenced block is exempt for its whole length, info string and all") {
            val text = "before [a]\n```java\nList<String> xs = deps[0];\n```\nafter [b]"
            escape(text) shouldBe "before \\[a]\n```java\nList<String> xs = deps[0];\n```\nafter \\[b]"
        }

        test("a tilde fence is a fence too, and its info string may hold a backtick") {
            escape("~~~ info `x`\n<T> [T] &\n~~~\n[after]") shouldBe
                "~~~ info `x`\n<T> [T] &\n~~~\n\\[after]"
            // Tildes that open no fence, fewer than three or not at the start of a line.
            escape("~~ and a lone ~ mid-line ~~~") shouldBe "~~ and a lone ~ mid-line ~~~"
        }

        test("an unterminated fence swallows the rest of the text") {
            escape("```\n[a]\n<b>") shouldBe "```\n[a]\n<b>"
        }

        test("a closing fence must be at least as long as its opener and nothing else") {
            // Inside each fence, a run too short to close it, and a run with text after it.
            escape("````\n```\n``` x\n[a]\n````\n[b]") shouldBe "````\n```\n``` x\n[a]\n````\n\\[b]"
            escape("~~~~\n~~~\n~~~ x\n[a]\n~~~~\n[b]") shouldBe "~~~~\n~~~\n~~~ x\n[a]\n~~~~\n\\[b]"
        }

        test("an inline span is not a fence: a backtick run whose info string holds a backtick") {
            escape("``` a ``` [b]") shouldBe "``` a ``` \\[b]"
        }
    }
})
