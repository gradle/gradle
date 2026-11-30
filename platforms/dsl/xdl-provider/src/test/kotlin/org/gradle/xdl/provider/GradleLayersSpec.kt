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

package org.gradle.xdl.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.defaults.Authority
import xdl.defaults.ContributorId

/**
 * The contributors of the plugin layer and their authority, which [GradleLayers] maps from plugin ids and from the
 * dependencies that each plugin declares (`docs/specs/composable-defaults-spec.md` §2).
 */
class GradleLayersSpec : FunSpec({

    test("pluginAuthor keys the contributor by the plugin id") {
        GradleLayers.pluginAuthor("com.example.foo") shouldBe ContributorId("com.example.foo")
    }

    test("pluginAuthority: a dependency edge lets the dependent override its dependency (D4)") {
        val authority = GradleLayers.pluginAuthority(mapOf("com.example.a" to setOf("com.example.base")))
        authority.compare(ContributorId("com.example.a"), ContributorId("com.example.base")) shouldBe Authority.ABOVE
        authority.compare(ContributorId("com.example.base"), ContributorId("com.example.a")) shouldBe Authority.BELOW
    }

    test("pluginAuthority: peers are incomparable; reachability is transitive (the convention diamond)") {
        val authority = GradleLayers.pluginAuthority(
            mapOf("conv" to setOf("a", "b"), "a" to setOf("base"), "b" to setOf("base")),
        )
        authority.compare(ContributorId("a"), ContributorId("b")) shouldBe Authority.INCOMPARABLE
        authority.compare(ContributorId("conv"), ContributorId("base")) shouldBe Authority.ABOVE // through `a` or `b`
    }

    test("pluginAuthority over an empty graph leaves everything incomparable") {
        GradleLayers.pluginAuthority(emptyMap()).compare(ContributorId("x"), ContributorId("y")) shouldBe
            Authority.INCOMPARABLE
    }

    test("a dependency cycle is cycle-safe (members are peers) and reported by pluginCycle") {
        val graph = mapOf("com.example.a" to setOf("com.example.b"), "com.example.b" to setOf("com.example.a"))
        GradleLayers.pluginAuthority(graph)
            .compare(ContributorId("com.example.a"), ContributorId("com.example.b")) shouldBe Authority.INCOMPARABLE
        GradleLayers.pluginCycle(graph) shouldBe listOf("com.example.a", "com.example.b", "com.example.a")
        GradleLayers.pluginCycle(mapOf("com.example.conv" to setOf("com.example.a"))) shouldBe null
    }
})
