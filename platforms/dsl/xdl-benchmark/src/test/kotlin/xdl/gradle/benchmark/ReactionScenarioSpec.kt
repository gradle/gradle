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
 * The dispatch of the tree of [ReactionScenario], which `ReactionDispatchBenchmark` measures. The tests assert the
 * count of its dispatch points, and the activations that [NullFacadeBinder] leaves unhandled. They assert its fires
 * under the binders `reflective` and `direct`, and with each set of reactions.
 */
class ReactionScenarioSpec : FunSpec({

    test("the dispatch-point counting math matches the generated tree (branching 3)") {
        // TODO: Assert the counting functions against the `Item` records and the activations of the tree that the
        // scenario generates, at several depths. Today the test asserts hand-computed numbers and builds no tree, so it
        // passes whatever tree the scenario generates.
        ReactionScenario.itemCount(1) shouldBe 3
        ReactionScenario.itemCount(2) shouldBe 12
        ReactionScenario.itemCount(3) shouldBe 39
        ReactionScenario.activationCount(2) shouldBe 14
        ReactionScenario.dispatchPoints(2) shouldBe 26
    }

    test("the walk fires every dispatch point: reflective handles all, none leaves every activation unhandled") {
        val depth = 2
        val expected = ReactionScenario.dispatchPoints(depth)
        val definition = ReactionScenario.definition(depth)
        val providers = ReactionScenario.providers()
        val registry = ReactionRegistry.scan(BenchReactions::class.java)

        val handled = BenchContext()
        val unhandled = mutableListOf<String>()
        ReactionDispatcher(registry, ReactionScenario.binder("reflective", providers)) { q, _ -> unhandled += q.last }
            .dispatch(handled, definition)
        handled.fires shouldBe expected
        unhandled shouldBe emptyList()

        val unhandledNone = mutableListOf<String>()
        ReactionDispatcher(registry, ReactionScenario.binder("none", providers)) { q, _ -> unhandledNone += q.last }
            .dispatch(BenchContext(), definition)
        unhandledNone.size shouldBe ReactionScenario.activationCount(depth)
    }

    test("the direct binder is equivalent to the reflective binder for dispatch coverage") {
        val definition = ReactionScenario.definition(2)
        val providers = ReactionScenario.providers()
        val registry = ReactionRegistry.scan(BenchReactions::class.java)

        val ctx = BenchContext()
        val unhandled = mutableListOf<String>()
        ReactionDispatcher(registry, ReactionScenario.binder("direct", providers)) { q, _ -> unhandled += q.last }
            .dispatch(ctx, definition)
        ctx.fires shouldBe ReactionScenario.dispatchPoints(2)
        unhandled shouldBe emptyList()
    }

    test("trait-bound reactions fire at every dispatch point; mixed fires twice per point") {
        val depth = 2
        val definition = ReactionScenario.definition(depth)
        val providers = ReactionScenario.providers()

        for (kind in listOf("direct", "trait", "mixed")) {
            val registry = ReactionRegistry.scan(ReactionScenario.reactions(kind))
            val ctx = BenchContext()
            val unhandled = mutableListOf<String>()
            ReactionDispatcher(registry, ReactionScenario.binder("reflective", providers)) { q, _ -> unhandled += q.last }
                .dispatch(ctx, definition)
            ctx.fires shouldBe ReactionScenario.expectedFires(kind, depth)
            unhandled shouldBe emptyList()
        }
    }
})
