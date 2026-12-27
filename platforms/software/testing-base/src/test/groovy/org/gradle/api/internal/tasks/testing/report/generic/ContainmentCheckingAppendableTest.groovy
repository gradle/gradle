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

package org.gradle.api.internal.tasks.testing.report.generic

import spock.lang.Specification

class ContainmentCheckingAppendableTest extends Specification {

    def "accepts '#html' when appended #mode"() {
        given:
        def out = new StringBuilder()
        def checked = new ContainmentCheckingAppendable(out)

        when:
        append(checked, html, mode)
        checked.close()

        then:
        out.toString() == html

        where:
        [html, mode] << [
            [
                "<p>text</p>",
                "<!-- comment -->",
                "<!-- comment --!>",
                "<!---->",
                "<!-->",
                "<!--->",
                "<!---- comment ---->",
                "<!-- a -> b -->",
                "<!-- a --> <!-- b -->",
                "<template-like></template-like>",
                "<templates>",
                "<p>template</p>",
                "<! not a comment >",
            ],
            AppendMode.values()
        ].combinations()
    }

    def "rejects template tag in '#html' when appended #mode"() {
        given:
        def checked = new ContainmentCheckingAppendable(new StringBuilder())

        when:
        append(checked, html, mode)

        then:
        def e = thrown(TestReportEntryContainmentException)
        e.message == "The HTML of a custom test report entry must not contain <template> tags, as they could break out of the entry. Found '${tag}'."
        e.solutions == [
            "Remove the <template> tags from the HTML of the entry.",
            "Escape the <template> tags as &lt;template&gt; to show them as text."
        ]

        where:
        [html, tag, mode] << [
            [
                ["<template>", "<template"],
                ["<p></p></template>", "</template"],
                ["</TEMPLATE >", "</TEMPLATE"],
                ["<template shadowrootmode=open>", "<template"],
                ["<template\n>", "<template"],
                ["<template/>", "<template"],
                ["</template/>", "</template"],
                // Also rejected in comments, as this doesn't parse the HTML
                ["<!-- </template> -->", "</template"],
            ],
            AppendMode.values()
        ].combinations().collect { pair, mode -> pair + [mode] }
    }

    def "rejects unclosed comment in '#html' when appended #mode"() {
        given:
        def checked = new ContainmentCheckingAppendable(new StringBuilder())

        when:
        append(checked, html, mode)
        checked.close()

        then:
        def e = thrown(TestReportEntryContainmentException)
        e.message == "The HTML of a custom test report entry must not end inside a comment, as it would hide the end of the entry. The unclosed comment starts with '${commentStart}'."
        e.solutions == [
            "Close the comment with -->.",
            "Escape the start of the comment as &lt;!-- to show it as text."
        ]

        where:
        [html, commentStart, mode] << [
            [
                ["<!-- unclosed", "<!-- unclosed"],
                ["<p>a</p><!-- unclosed", "<!-- unclosed"],
                ["<!-- closed --><!-- unclosed", "<!-- unclosed"],
                ["<!-- a -> b", "<!-- a -> b"],
                // The `--` of the start doesn't count towards the end
                ["<!--!>", "<!--!>"],
                ["<!---!>", "<!---!>"],
                ["<!-- -!>", "<!-- -!>"],
                // Long comments are shortened
                ["<!--" + "a" * 40, "<!--" + "a" * 28 + "..."],
            ],
            AppendMode.values()
        ].combinations().collect { pair, mode -> pair + [mode] }
    }

    enum AppendMode {
        WHOLE,
        BY_CHAR,
        BY_RANGE,
    }

    private static void append(Appendable out, String html, AppendMode mode) {
        switch (mode) {
            case AppendMode.WHOLE:
                out.append(html)
                break
            case AppendMode.BY_CHAR:
                html.each { out.append(it as char) }
                break
            case AppendMode.BY_RANGE:
                // Pad with a tag that is rejected if any of it is appended, to check that only the range is appended
                def padding = "<template>"
                def padded = padding + html + padding
                def start = padding.length()
                def middle = start + html.length().intdiv(2)
                def end = start + html.length()
                // Append the halves from a String and a StringBuilder, which are handled separately
                out.append(padded, start, middle)
                out.append(new StringBuilder(padded), middle, end)
                break
        }
    }
}
