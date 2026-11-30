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
import xdl.conventions.JavaNames

/** The names that [MintedNames] mints, checked for the `$` and against [JavaNames.javaName]. */
class MintedNamesSpec : FunSpec({

    /** The names of [MintedNames] but `value`, each function called with an identifier of the schema language. */
    val minted = listOf(
        MintedNames.NODE,
        MintedNames.PROVIDERS,
        MintedNames.IMPL,
        MintedNames.extractor("ListValue"),
        MintedNames.field("port"),
        MintedNames.local("port"),
        MintedNames.lambda(0),
        MintedNames.lambda(1),
    )

    test("law: every minted name carries a `\$`, so no xdls identifier can spell one") {
        for (name in minted) name shouldContain "$"
    }

    test("law: no minted name needs escaping — the escape set knows nothing about them") {
        // The reserved set of `JavaNames` is internal, and `javaName` changes each name in it.
        for (name in minted) JavaNames.javaName(name) shouldBe name
    }

    test("the implementation class is `Impl\$` — a minted name like the variables") {
        // See `MintedNames.IMPL`.
        MintedNames.IMPL shouldBe "Impl$"
    }

    test("the value component is the one plain name, and it is public API") {
        MintedNames.VALUE_COMPONENT shouldBe "value"
    }
})
