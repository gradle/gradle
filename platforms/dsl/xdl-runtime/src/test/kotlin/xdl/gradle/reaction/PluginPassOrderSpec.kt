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

package xdl.gradle.reaction

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** The order of the plugin passes that [PluginPassOrder.of] computes. */
class PluginPassOrderSpec : FunSpec({

    test("an empty graph is an empty order") {
        PluginPassOrder.of(emptyMap()) shouldBe emptyList()
    }

    test("a dependency comes before its dependent") {
        PluginPassOrder.of(mapOf("app" to setOf("base"), "base" to emptySet())) shouldBe listOf("base", "app")
    }

    test("plugins ready together are ordered lexicographically by id") {
        PluginPassOrder.of(mapOf("c" to emptySet(), "a" to emptySet(), "b" to emptySet())) shouldBe
            listOf("a", "b", "c")
    }

    test("a shared dependency settles before both dependents; dependents ready together break lexicographically") {
        PluginPassOrder.of(
            mapOf("quality" to setOf("base"), "reporting" to setOf("base"), "base" to emptySet()),
        ) shouldBe listOf("base", "quality", "reporting")
    }

    test("ready components are chosen lexicographically at each step") {
        // `lib` can be placed from the start, and `app` only after `base`.
        PluginPassOrder.of(
            mapOf("app" to setOf("base"), "base" to emptySet(), "lib" to emptySet()),
        ) shouldBe listOf("base", "app", "lib")
    }

    test("a two-plugin dependency cycle condenses to lexicographically-ordered peers") {
        PluginPassOrder.of(mapOf("a" to setOf("b"), "b" to setOf("a"))) shouldBe listOf("a", "b")
    }

    test("a three-plugin cycle condenses to lexicographically-ordered peers") {
        PluginPassOrder.of(mapOf("b" to setOf("c"), "c" to setOf("a"), "a" to setOf("b"))) shouldBe
            listOf("a", "b", "c")
    }

    test("a dependsOn target that owns no reactions (not a vertex) is dropped") {
        PluginPassOrder.of(mapOf("app" to setOf("base", "ext"), "base" to emptySet())) shouldBe
            listOf("base", "app")
        PluginPassOrder.of(mapOf("a" to setOf("x"))) shouldBe listOf("a")
    }
})
