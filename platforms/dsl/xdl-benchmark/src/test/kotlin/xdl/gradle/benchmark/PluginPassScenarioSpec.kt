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

package xdl.gradle.benchmark

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.gradle.reaction.ReactionDispatcher
import xdl.gradle.reaction.ReactionRegistry

/**
 * The dispatch of the tree of [PluginPassScenario], which `PluginPassBenchmark` measures. The tests assert its fires
 * for each ladder and each number of plugins of the benchmark ([PluginPassScenario.expectedFires]), and the
 * activations that [NullFacadeBinder] leaves unhandled.
 */
class PluginPassScenarioSpec : FunSpec({

    fun fires(distribution: String, pluginCount: Int): Int {
        val providers = ReactionScenario.providers()
        val definition = PluginPassScenario.definition()
        val registry = ReactionRegistry.scan(*PluginPassScenario.ladder(distribution, pluginCount))
        val ctx = BenchContext()
        ReactionDispatcher(registry, ReactionScenario.binder("direct", providers)) { _, _ -> }
            .dispatch(ctx, definition)
        return ctx.fires
    }

    val pluginCounts = listOf(1, 4, 8, 16, 32, 48)

    test("the no-audit tree has one dispatch point per node: the root plus every Item record") {
        PluginPassScenario.itemCount() shouldBe 39
        PluginPassScenario.dispatchPoints() shouldBe 40
        PluginPassScenario.LADDER_SIZE shouldBe 48
        PluginPassScenario.ladder("sparse", PluginPassScenario.LADDER_SIZE).size shouldBe PluginPassScenario.LADDER_SIZE
        PluginPassScenario.ladder("dense", PluginPassScenario.LADDER_SIZE).size shouldBe PluginPassScenario.LADDER_SIZE
    }

    test("sparse fires once per plugin — each pass fires only at the root") {
        for (n in pluginCounts) {
            fires("sparse", n) shouldBe PluginPassScenario.expectedFires("sparse", n)
        }
    }

    test("dense fires at every dispatch point, once per plugin") {
        for (n in pluginCounts) {
            fires("dense", n) shouldBe PluginPassScenario.expectedFires("dense", n)
        }
    }

    test("coverage reports the root activation once across all passes; Item records stay silent") {
        val providers = ReactionScenario.providers()
        // The root is the only activation of the tree.
        val definition = PluginPassScenario.definition()
        val registry = ReactionRegistry.scan(*PluginPassScenario.ladder("sparse", 4))
        val unhandled = mutableListOf<String>()
        ReactionDispatcher(registry, ReactionScenario.binder("none", providers)) { q, _ -> unhandled += q.last }
            .dispatch(BenchContext(), definition)
        unhandled shouldBe listOf("Root")
    }
})
