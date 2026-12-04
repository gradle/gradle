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

package xdl.gradle.model

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** The build path of a project ([buildPathOf]), in the root build and in an included build. */
class BuildPathSpec : FunSpec({
    test("root project of the root build") { buildPathOf(":", ":") shouldBe ":" }
    test("a root-build subproject collapses to the root build") { buildPathOf(":lib", ":lib") shouldBe ":" }
    test("root project of an included build") { buildPathOf(":build-logic", ":") shouldBe ":build-logic" }
    test("a subproject of an included build collapses to that build") { buildPathOf(":build-logic:core", ":core") shouldBe ":build-logic" }
    test("a deep subproject of an included build collapses to that build") { buildPathOf(":build-logic:sub:deep", ":sub:deep") shouldBe ":build-logic" }
})
