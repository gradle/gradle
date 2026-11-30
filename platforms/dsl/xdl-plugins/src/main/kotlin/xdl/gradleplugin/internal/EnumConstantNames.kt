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

import xdl.conventions.JavaNames

/**
 * The mapping of a symbol to a Java enum constant, for the members of a `Symbol` set refinement, which the generator
 * writes as an enum. A symbol admits `.` and `-` (`README.md`, "Symbol"), which a Java identifier does not, and
 * the mapping rewrites them. Its steps:
 *
 * - It drops a `-`, and uppercases the character after it when it is a letter, as camel case writes a hyphenated
 *   name. For example, `:reject-all` becomes `rejectAll`, `:a-1` becomes `a1`, and `:a--b` becomes `aB`.
 * - It writes a `.` as `_`. For example, `:a.b` becomes `a_b`.
 * - Then [JavaNames.javaName] escapes the result, as it escapes any other name. For example, `:for` becomes `for_`,
 *   and `:a.` becomes `a__`.
 *
 * Every symbol maps to a legal Java identifier, and the generator refuses no symbol for its spelling
 * (`docs/specs/generated-java-names.md` §4.2). A symbol starts with an identifier start, and each other character is
 * an identifier part or one of the two that the mapping rewrites. [JavaNames.javaName] escapes the reserved names.
 *
 * Deliberate: the mapping is not injective, as `:a.b` and `:a_b` both map to `a_b`. No rule for `_` would keep them
 * apart without making the common case unreadable. Why nothing is lost, and the refusal of two members of one set that
 * map to one constant, are `docs/specs/generated-java-names.md` §4.3.
 *
 * Deliberate: the mapping is in this module, and not in `:xdl-conventions` (`docs/specs/conventions-charter.md` §4).
 */
internal object EnumConstantNames {

    /** The Java enum constant of the symbol [symbol], given without its `:`. */
    fun constantName(symbol: String): String {
        val mapped = buildString(symbol.length) {
            // The character after a `-` clears the flag, whether or not it is a letter. For example, `:a-.b` becomes
            // `a_b`, not `a_B`.
            var afterDash = false
            for (c in symbol) {
                when {
                    c == '-' -> afterDash = true
                    else -> {
                        append(if (c == '.') '_' else if (afterDash && c.isAsciiLetter()) c.uppercaseChar() else c)
                        afterDash = false
                    }
                }
            }
        }
        return JavaNames.javaName(mapped)
    }

    /**
     * Whether this character is an ASCII letter. A symbol is ASCII (`README.md`, "Names And Keywords" and "Symbol").
     */
    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'
}
