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

// The reactions of the fixtures do nothing: the specs check how reactions register, not what they do.
@file:Suppress("EmptyFunctionBlock")

package xdl.gradle.reaction

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.PluginDefaults
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope

/**
 * The table that [ReactionRegistry.scan] builds: the reactions of [ReactionRegistry.reactionsByFacadeFor], the check
 * of statelessness, and the plugin of each reaction and the pass order.
 */
class ReactionRegistrySpec : FunSpec({

    test("the view filters by context instance and keys reactions by facade type") {
        val registry = ReactionRegistry.scan(ViewProjectCarrier::class.java)

        val view = registry.reactionsByFacadeFor(ViewProject())
        view.keys shouldBe setOf(ViewFacadeA::class.java)
        view.getValue(ViewFacadeA::class.java).size shouldBe 1

        registry.reactionsByFacadeFor(ViewSettings()).shouldBeEmpty()
    }

    test("the view merges bindings from every context type accepting the context") {
        // `ViewAnyAReaction`, bound under `Any`, and `ViewProjectAReaction`, under `ViewProject`, both on
        // `ViewFacadeA`.
        val registry = ReactionRegistry.scan(ViewMixedCarrier::class.java)

        registry.reactionsByFacadeFor(ViewProject()).getValue(ViewFacadeA::class.java).size shouldBe 2
        registry.reactionsByFacadeFor(ViewSettings()).getValue(ViewFacadeA::class.java).size shouldBe 1
    }

    test("scan rejects a reaction declaring an instance field, with carrier and field attribution") {
        val ex = shouldThrow<IllegalStateException> { ReactionRegistry.scan(StatefulCarrier::class.java) }
        ex.message!! shouldContain "StatefulCarrier"
        ex.message!! shouldContain "StatefulViewReaction"
        ex.message!! shouldContain "'seen'"
        ex.message!! shouldContain "stateless"
    }

    test("scan rejects state inherited from a reaction's base class") {
        val ex = shouldThrow<IllegalStateException> { ReactionRegistry.scan(InheritedStateCarrier::class.java) }
        ex.message!! shouldContain "'count'"
        ex.message!! shouldContain "StatefulBase"
    }

    test("static state passes the check (it can't be caught here; it stays the author's responsibility)") {
        val registry = ReactionRegistry.scan(StaticStateCarrier::class.java)
        registry.reactionsByFacadeFor(ViewProject()).getValue(ViewFacadeA::class.java).size shouldBe 1
    }

    test("scan rejects enum reactions outright (the runtime constructs instances; enums can't be)") {
        val ex = shouldThrow<IllegalStateException> { ReactionRegistry.scan(EnumCarrier::class.java) }
        ex.message!! shouldContain "enum"
    }

    test("registration is idempotent: the same reaction class bound by multiple carriers is kept once (first wins)") {
        val registry = ReactionRegistry.scan(DupCarrierA::class.java, DupCarrierB::class.java)

        registry.reactionsByFacadeFor(ViewProject()).getValue(ViewFacadeA::class.java).size shouldBe 1
    }

    test("idempotency holds for repeated bindings of the same reaction class on one carrier") {
        val registry = ReactionRegistry.scan(DoubleBindCarrier::class.java)

        registry.reactionsByFacadeFor(ViewProject()).getValue(ViewFacadeA::class.java).size shouldBe 1
    }

    test("a duplicate reaction class does not crowd out a distinct reaction sharing its facade") {
        // The second reaction class, `ViewAnyAReaction`, is bound under `Any`, which accepts a `ViewProject`.
        val registry = ReactionRegistry.scan(
            DupCarrierA::class.java, DupCarrierB::class.java, ViewMixedCarrier::class.java,
        )

        registry.reactionsByFacadeFor(ViewProject()).getValue(ViewFacadeA::class.java).size shouldBe 2
    }

    test("dedup is per reaction class, not per (context, facade) cell — distinct reactions in one cell both survive") {
        val registry = ReactionRegistry.scan(SameCellCarrier::class.java)

        registry.reactionsByFacadeFor(ViewProject()).getValue(ViewFacadeA::class.java).size shouldBe 2
    }

    test("a stateful reaction is still rejected when bound by several carriers, attributed to the first") {
        val ex = shouldThrow<IllegalStateException> {
            ReactionRegistry.scan(StatefulCarrier::class.java, OtherStatefulBinder::class.java)
        }
        ex.message!! shouldContain "StatefulViewReaction"
        ex.message!! shouldContain "'seen'"
        ex.message!! shouldContain "StatefulCarrier"
        ex.message!! shouldNotContain "OtherStatefulBinder"
    }

    context("attribution and pass order") {
        test("a reaction is attributed to its carrier's @PluginDefaults pluginId") {
            val registry = ReactionRegistry.scan(BasePluginCarrier::class.java)

            registry.pluginOf(BaseReaction::class.java) shouldBe "base"
            registry.passOrder() shouldBe listOf("base")
        }

        test("a reaction on a carrier with no @PluginDefaults is attributed to the carrier's class FQN") {
            val registry = ReactionRegistry.scan(ViewProjectCarrier::class.java)

            registry.pluginOf(ViewProjectAReaction::class.java) shouldBe ViewProjectCarrier::class.java.name
            registry.passOrder() shouldBe listOf(ViewProjectCarrier::class.java.name)
        }

        test("pass order puts dependencies first, then ready plugins lexicographically (carrier-scan order ignored)") {
            val registry = ReactionRegistry.scan(
                ReportingOnlyCarrier::class.java, QualityOnlyCarrier::class.java, BaseOnlyCarrier::class.java,
            )

            registry.passOrder() shouldBe listOf("base", "quality", "reporting")
        }

        test("a reaction bound by several plugins is attributed to the topologically-earliest binder") {
            val registry = ReactionRegistry.scan(SharedAppCarrier::class.java, SharedBaseCarrier::class.java)

            registry.passOrder() shouldBe listOf("base", "app")
            registry.pluginOf(SharedReaction::class.java) shouldBe "base"
        }

        test("a reaction shared by plugins ready together is attributed to the lexicographically-earliest binder") {
            val registry = ReactionRegistry.scan(SharedZCarrier::class.java, SharedACarrier::class.java)

            registry.passOrder() shouldBe listOf("a", "z")
            registry.pluginOf(SharedReaction2::class.java) shouldBe "a"
        }
    }
})

class ViewProject
class ViewSettings
class ViewFacadeA

class ViewProjectAReaction : Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

class ViewAnyAReaction : Reaction<ViewFacadeA, Any> {
    override fun on(data: ViewFacadeA, context: Any, scope: ReactionScope) {}
}

@BindReaction(ViewProjectAReaction::class)
class ViewProjectCarrier

@BindReaction(ViewProjectAReaction::class)
@BindReaction(ViewAnyAReaction::class)
class ViewMixedCarrier

// region Idempotent-registration fixtures
// Several bindings of one reaction class, and two reaction classes under one context and one facade.

@BindReaction(ViewProjectAReaction::class)
class DupCarrierA

@BindReaction(ViewProjectAReaction::class)
class DupCarrierB

@BindReaction(ViewProjectAReaction::class)
@BindReaction(ViewProjectAReaction::class)
class DoubleBindCarrier

class ViewProjectA2Reaction : Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

@BindReaction(ViewProjectAReaction::class)
@BindReaction(ViewProjectA2Reaction::class)
class SameCellCarrier
// endregion

// region Statelessness-enforcement fixtures
class StatefulViewReaction : Reaction<ViewFacadeA, ViewProject> {
    private val seen = mutableListOf<String>()
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {
        seen += data.toString()
    }
}

abstract class StatefulBase {
    protected var count = 0
}

class InheritedStateReaction : StatefulBase(), Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {
        count++
    }
}

class StaticStateReaction : Reaction<ViewFacadeA, ViewProject> {
    companion object {
        var hits = 0
    }

    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {
        hits++
    }
}

enum class EnumReaction : Reaction<ViewFacadeA, ViewProject> {
    INSTANCE;

    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

@BindReaction(StatefulViewReaction::class)
class StatefulCarrier

@BindReaction(StatefulViewReaction::class)
class OtherStatefulBinder

@BindReaction(InheritedStateReaction::class)
class InheritedStateCarrier

@BindReaction(StaticStateReaction::class)
class StaticStateCarrier

@BindReaction(EnumReaction::class)
class EnumCarrier
// endregion

// region Attribution fixtures
// Carriers with a `@PluginDefaults`, which gives the id of their plugin and its dependencies.

class BaseReaction : Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

class QualityReaction : Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

class ReportingReaction : Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

class SharedReaction : Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

class SharedReaction2 : Reaction<ViewFacadeA, ViewProject> {
    override fun on(data: ViewFacadeA, context: ViewProject, scope: ReactionScope) {}
}

@PluginDefaults(pluginId = "base")
@BindReaction(BaseReaction::class)
class BasePluginCarrier

@PluginDefaults(pluginId = "base")
@BindReaction(BaseReaction::class)
class BaseOnlyCarrier

@PluginDefaults(pluginId = "quality", dependsOn = ["base"])
@BindReaction(QualityReaction::class)
class QualityOnlyCarrier

@PluginDefaults(pluginId = "reporting", dependsOn = ["base"])
@BindReaction(ReportingReaction::class)
class ReportingOnlyCarrier

@PluginDefaults(pluginId = "base")
@BindReaction(SharedReaction::class)
class SharedBaseCarrier

@PluginDefaults(pluginId = "app", dependsOn = ["base"])
@BindReaction(SharedReaction::class)
class SharedAppCarrier

@PluginDefaults(pluginId = "z")
@BindReaction(SharedReaction2::class)
class SharedZCarrier

@PluginDefaults(pluginId = "a")
@BindReaction(SharedReaction2::class)
class SharedACarrier
// endregion
