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
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.filter
import io.kotest.property.checkAll
import xdl.conventions.JavaNames

/**
 * The mapping of [EnumConstantNames], by example and by two laws over generated symbols. Injectivity is not one of
 * them; see [EnumConstantNames].
 */
class EnumConstantNamesSpec : FunSpec({

    test("a `-` drops and uppercases the letter after it") {
        EnumConstantNames.constantName("reject-all") shouldBe "rejectAll"
        EnumConstantNames.constantName("for-each") shouldBe "forEach"
        EnumConstantNames.constantName("a-b-c") shouldBe "aBC"
        EnumConstantNames.constantName("a-1") shouldBe "a1"
        EnumConstantNames.constantName("a-_b") shouldBe "a_b"
        EnumConstantNames.constantName("a--b") shouldBe "aB"
        EnumConstantNames.constantName("trailing-") shouldBe "trailing"
    }

    test("a `.` becomes `_`") {
        EnumConstantNames.constantName("a.b") shouldBe "a_b"
        EnumConstantNames.constantName("a.b.c") shouldBe "a_b_c"
    }

    test("the two rules compose, left to right") {
        EnumConstantNames.constantName("a.b-c") shouldBe "a_bC"
        EnumConstantNames.constantName("a-.b") shouldBe "a_b"
    }

    test("the ordinary `_`-escape runs over the mapped result, not the raw symbol") {
        EnumConstantNames.constantName("for") shouldBe "for_"
        EnumConstantNames.constantName("class.name") shouldBe "class_name"
        // `a.` maps to `a_`, which `JavaNames.javaName` escapes.
        EnumConstantNames.constantName("a.") shouldBe "a__"
        EnumConstantNames.constantName("dot.") shouldBe "dot__"
    }

    test("a symbol with neither `.` nor `-` maps exactly as javaName does") {
        for (symbol in listOf("plain", "ok", "for", "for_", "record", "_", "camelCase", "a9_B")) {
            EnumConstantNames.constantName(symbol) shouldBe JavaNames.javaName(symbol)
        }
    }

    test("law: every symbol maps to a legal, non-reserved Java identifier") {
        // An ASCII name of one segment with no `$` passes `JavaNames.classRefProblem` when javac accepts it as the name
        // of a type.
        checkAll(2000, symbol) { s ->
            JavaNames.classRefProblem(EnumConstantNames.constantName(s)) shouldBe null
        }
    }

    test("law: a symbol in the xdls identifier space maps exactly as javaName does") {
        checkAll(1000, symbol.filter { '.' !in it && '-' !in it }) { s ->
            EnumConstantNames.constantName(s) shouldBe JavaNames.javaName(s)
        }
    }
})

private val RESERVED_LIST = listOf(
    "class", "default", "for", "goto", "int", "new", "package", "record", "sealed", "static",
    "switch", "var", "yield", "true", "false", "null", "_", "hashCode", "toString", "clone",
)
private val START_CHARS = ('a'..'c').toList() + ('A'..'B').toList() + '_'
private val PART_CHARS = START_CHARS + '0' + '1' + '.' + '-' + '-'

/**
 * Symbols over a few of the characters of a symbol, with many runs of `.` and `-`, inside and at the end. Some are
 * names that [JavaNames.javaName] escapes, which test that the escape runs after the mapping.
 */
private val symbol: Arb<String> = arbitrary { rs ->
    val r = rs.random
    fun plain(): String = buildString {
        append(START_CHARS[r.nextInt(START_CHARS.size)])
        repeat(r.nextInt(6)) { append(PART_CHARS[r.nextInt(PART_CHARS.size)]) }
    }
    when (r.nextInt(6)) {
        0 -> RESERVED_LIST[r.nextInt(RESERVED_LIST.size)]
        1 -> RESERVED_LIST[r.nextInt(RESERVED_LIST.size)] + "_".repeat(1 + r.nextInt(2))
        2 -> plain() + (if (r.nextBoolean()) "-" else ".").repeat(1 + r.nextInt(3))
        else -> plain()
    }
}
