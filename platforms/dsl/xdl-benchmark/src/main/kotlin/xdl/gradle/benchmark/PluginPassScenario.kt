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

import bench.reaction.Hooked
import bench.reaction.Root
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.PluginDefaults
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope
import xdl.eval.EffectiveDefinition

/**
 * The scenario of `PluginPassBenchmark`: the tree of [ReactionScenario] at depth [DEPTH], with no activation of
 * `Audit`. Its reactions come from a ladder of plugins. A dispatch takes one pass for each plugin of the ladder
 * (`ReactionDispatcher`), and none under [NullFacadeBinder]. The dispatch points are the root and the `Item` records,
 * and the declaration of each carries `Hooked`.
 *
 * Each plugin of a ladder binds one reaction ([ladder]):
 *
 * - in the sparse ladder, a reaction to `Root`, so that the pass of the plugin fires once, at the root, and descends
 *   into no `Item`;
 * - in the dense ladder, a reaction to `Hooked`, so that the pass of the plugin fires at every dispatch point.
 *
 * Each plugin but [BASE_PLUGIN_ID] depends on that plugin, and the passes run in the order of the plugin ids
 * (`docs/specs/reaction-dispatch-order.md` §5).
 */
object PluginPassScenario {

    /** The depth of the tree, which has 39 `Item` records and 40 dispatch points. */
    const val DEPTH = 3

    const val LADDER_SIZE = 48

    fun itemCount(): Int = ReactionScenario.itemCount(DEPTH)

    fun dispatchPoints(): Int = 1 + itemCount()

    /**
     * The number of fires of one dispatch over the first [pluginCount] plugins of the [distribution] ladder, under a
     * binder other than [NullFacadeBinder]. The count holds for a [pluginCount] of at most [LADDER_SIZE].
     *
     * @throws IllegalStateException when [distribution] is not `sparse` or `dense`.
     */
    fun expectedFires(distribution: String, pluginCount: Int): Int = when (distribution) {
        "sparse" -> pluginCount
        "dense" -> pluginCount * dispatchPoints()
        else -> error("unknown distribution: $distribution")
    }

    fun definition(): EffectiveDefinition = ReactionScenario.definition(DEPTH, activateAudit = false)

    /**
     * The carriers, for `ReactionRegistry.scan`, of the first [pluginCount] plugins of the [distribution] ladder, or of
     * its [LADDER_SIZE] plugins when [pluginCount] is greater.
     *
     * @throws IllegalStateException when [distribution] is not `sparse` or `dense`.
     * @throws IllegalArgumentException when [pluginCount] is negative.
     */
    fun ladder(distribution: String, pluginCount: Int): Array<Class<*>> {
        val all = when (distribution) {
            "sparse" -> SPARSE_LADDER
            "dense" -> DENSE_LADDER
            else -> error("unknown distribution: $distribution")
        }
        return all.take(pluginCount).toTypedArray()
    }

    private val SPARSE_LADDER: List<Class<*>> = listOf(
        SparseP00::class.java, SparseP01::class.java, SparseP02::class.java, SparseP03::class.java,
        SparseP04::class.java, SparseP05::class.java, SparseP06::class.java, SparseP07::class.java,
        SparseP08::class.java, SparseP09::class.java, SparseP10::class.java, SparseP11::class.java,
        SparseP12::class.java, SparseP13::class.java, SparseP14::class.java, SparseP15::class.java,
        SparseP16::class.java, SparseP17::class.java, SparseP18::class.java, SparseP19::class.java,
        SparseP20::class.java, SparseP21::class.java, SparseP22::class.java, SparseP23::class.java,
        SparseP24::class.java, SparseP25::class.java, SparseP26::class.java, SparseP27::class.java,
        SparseP28::class.java, SparseP29::class.java, SparseP30::class.java, SparseP31::class.java,
        SparseP32::class.java, SparseP33::class.java, SparseP34::class.java, SparseP35::class.java,
        SparseP36::class.java, SparseP37::class.java, SparseP38::class.java, SparseP39::class.java,
        SparseP40::class.java, SparseP41::class.java, SparseP42::class.java, SparseP43::class.java,
        SparseP44::class.java, SparseP45::class.java, SparseP46::class.java, SparseP47::class.java,
    )

    private val DENSE_LADDER: List<Class<*>> = listOf(
        DenseP00::class.java, DenseP01::class.java, DenseP02::class.java, DenseP03::class.java,
        DenseP04::class.java, DenseP05::class.java, DenseP06::class.java, DenseP07::class.java,
        DenseP08::class.java, DenseP09::class.java, DenseP10::class.java, DenseP11::class.java,
        DenseP12::class.java, DenseP13::class.java, DenseP14::class.java, DenseP15::class.java,
        DenseP16::class.java, DenseP17::class.java, DenseP18::class.java, DenseP19::class.java,
        DenseP20::class.java, DenseP21::class.java, DenseP22::class.java, DenseP23::class.java,
        DenseP24::class.java, DenseP25::class.java, DenseP26::class.java, DenseP27::class.java,
        DenseP28::class.java, DenseP29::class.java, DenseP30::class.java, DenseP31::class.java,
        DenseP32::class.java, DenseP33::class.java, DenseP34::class.java, DenseP35::class.java,
        DenseP36::class.java, DenseP37::class.java, DenseP38::class.java, DenseP39::class.java,
        DenseP40::class.java, DenseP41::class.java, DenseP42::class.java, DenseP43::class.java,
        DenseP44::class.java, DenseP45::class.java, DenseP46::class.java, DenseP47::class.java,
    )
}

// region Reactions
// A reaction class that several plugins bind fires once, in the pass of the first of them
// (`docs/specs/reaction-dispatch-order.md` §5). Each plugin of a ladder then binds its own subclass of the reaction of
// the ladder.

/** The reaction of each plugin of the sparse ladder. */
abstract class RootPassReaction : Reaction<Root, BenchContext> {
    override fun on(data: Root, context: BenchContext, scope: ReactionScope) {
        context.fires++
        context.acc += data.tag().get().length
    }
}

/** The reaction of each plugin of the dense ladder. */
abstract class HookedPassReaction : Reaction<Hooked, BenchContext> {
    override fun on(data: Hooked, context: BenchContext, scope: ReactionScope) {
        context.fires++
        context.acc += data.tag().get().length
    }
}

class SparseR00 : RootPassReaction(); class SparseR01 : RootPassReaction()
class SparseR02 : RootPassReaction(); class SparseR03 : RootPassReaction()
class SparseR04 : RootPassReaction(); class SparseR05 : RootPassReaction()
class SparseR06 : RootPassReaction(); class SparseR07 : RootPassReaction()
class SparseR08 : RootPassReaction(); class SparseR09 : RootPassReaction()
class SparseR10 : RootPassReaction(); class SparseR11 : RootPassReaction()
class SparseR12 : RootPassReaction(); class SparseR13 : RootPassReaction()
class SparseR14 : RootPassReaction(); class SparseR15 : RootPassReaction()
class SparseR16 : RootPassReaction(); class SparseR17 : RootPassReaction()
class SparseR18 : RootPassReaction(); class SparseR19 : RootPassReaction()
class SparseR20 : RootPassReaction(); class SparseR21 : RootPassReaction()
class SparseR22 : RootPassReaction(); class SparseR23 : RootPassReaction()
class SparseR24 : RootPassReaction(); class SparseR25 : RootPassReaction()
class SparseR26 : RootPassReaction(); class SparseR27 : RootPassReaction()
class SparseR28 : RootPassReaction(); class SparseR29 : RootPassReaction()
class SparseR30 : RootPassReaction(); class SparseR31 : RootPassReaction()
class SparseR32 : RootPassReaction(); class SparseR33 : RootPassReaction()
class SparseR34 : RootPassReaction(); class SparseR35 : RootPassReaction()
class SparseR36 : RootPassReaction(); class SparseR37 : RootPassReaction()
class SparseR38 : RootPassReaction(); class SparseR39 : RootPassReaction()
class SparseR40 : RootPassReaction(); class SparseR41 : RootPassReaction()
class SparseR42 : RootPassReaction(); class SparseR43 : RootPassReaction()
class SparseR44 : RootPassReaction(); class SparseR45 : RootPassReaction()
class SparseR46 : RootPassReaction(); class SparseR47 : RootPassReaction()

class DenseR00 : HookedPassReaction(); class DenseR01 : HookedPassReaction()
class DenseR02 : HookedPassReaction(); class DenseR03 : HookedPassReaction()
class DenseR04 : HookedPassReaction(); class DenseR05 : HookedPassReaction()
class DenseR06 : HookedPassReaction(); class DenseR07 : HookedPassReaction()
class DenseR08 : HookedPassReaction(); class DenseR09 : HookedPassReaction()
class DenseR10 : HookedPassReaction(); class DenseR11 : HookedPassReaction()
class DenseR12 : HookedPassReaction(); class DenseR13 : HookedPassReaction()
class DenseR14 : HookedPassReaction(); class DenseR15 : HookedPassReaction()
class DenseR16 : HookedPassReaction(); class DenseR17 : HookedPassReaction()
class DenseR18 : HookedPassReaction(); class DenseR19 : HookedPassReaction()
class DenseR20 : HookedPassReaction(); class DenseR21 : HookedPassReaction()
class DenseR22 : HookedPassReaction(); class DenseR23 : HookedPassReaction()
class DenseR24 : HookedPassReaction(); class DenseR25 : HookedPassReaction()
class DenseR26 : HookedPassReaction(); class DenseR27 : HookedPassReaction()
class DenseR28 : HookedPassReaction(); class DenseR29 : HookedPassReaction()
class DenseR30 : HookedPassReaction(); class DenseR31 : HookedPassReaction()
class DenseR32 : HookedPassReaction(); class DenseR33 : HookedPassReaction()
class DenseR34 : HookedPassReaction(); class DenseR35 : HookedPassReaction()
class DenseR36 : HookedPassReaction(); class DenseR37 : HookedPassReaction()
class DenseR38 : HookedPassReaction(); class DenseR39 : HookedPassReaction()
class DenseR40 : HookedPassReaction(); class DenseR41 : HookedPassReaction()
class DenseR42 : HookedPassReaction(); class DenseR43 : HookedPassReaction()
class DenseR44 : HookedPassReaction(); class DenseR45 : HookedPassReaction()
class DenseR46 : HookedPassReaction(); class DenseR47 : HookedPassReaction()
// endregion

// region Carrier ladders
private const val BASE_PLUGIN_ID = "p00"

@PluginDefaults(pluginId = BASE_PLUGIN_ID) @BindReaction(SparseR00::class) class SparseP00
@PluginDefaults(pluginId = "p01", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR01::class) class SparseP01
@PluginDefaults(pluginId = "p02", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR02::class) class SparseP02
@PluginDefaults(pluginId = "p03", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR03::class) class SparseP03
@PluginDefaults(pluginId = "p04", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR04::class) class SparseP04
@PluginDefaults(pluginId = "p05", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR05::class) class SparseP05
@PluginDefaults(pluginId = "p06", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR06::class) class SparseP06
@PluginDefaults(pluginId = "p07", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR07::class) class SparseP07
@PluginDefaults(pluginId = "p08", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR08::class) class SparseP08
@PluginDefaults(pluginId = "p09", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR09::class) class SparseP09
@PluginDefaults(pluginId = "p10", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR10::class) class SparseP10
@PluginDefaults(pluginId = "p11", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR11::class) class SparseP11
@PluginDefaults(pluginId = "p12", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR12::class) class SparseP12
@PluginDefaults(pluginId = "p13", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR13::class) class SparseP13
@PluginDefaults(pluginId = "p14", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR14::class) class SparseP14
@PluginDefaults(pluginId = "p15", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR15::class) class SparseP15
@PluginDefaults(pluginId = "p16", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR16::class) class SparseP16
@PluginDefaults(pluginId = "p17", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR17::class) class SparseP17
@PluginDefaults(pluginId = "p18", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR18::class) class SparseP18
@PluginDefaults(pluginId = "p19", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR19::class) class SparseP19
@PluginDefaults(pluginId = "p20", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR20::class) class SparseP20
@PluginDefaults(pluginId = "p21", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR21::class) class SparseP21
@PluginDefaults(pluginId = "p22", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR22::class) class SparseP22
@PluginDefaults(pluginId = "p23", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR23::class) class SparseP23
@PluginDefaults(pluginId = "p24", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR24::class) class SparseP24
@PluginDefaults(pluginId = "p25", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR25::class) class SparseP25
@PluginDefaults(pluginId = "p26", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR26::class) class SparseP26
@PluginDefaults(pluginId = "p27", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR27::class) class SparseP27
@PluginDefaults(pluginId = "p28", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR28::class) class SparseP28
@PluginDefaults(pluginId = "p29", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR29::class) class SparseP29
@PluginDefaults(pluginId = "p30", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR30::class) class SparseP30
@PluginDefaults(pluginId = "p31", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR31::class) class SparseP31
@PluginDefaults(pluginId = "p32", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR32::class) class SparseP32
@PluginDefaults(pluginId = "p33", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR33::class) class SparseP33
@PluginDefaults(pluginId = "p34", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR34::class) class SparseP34
@PluginDefaults(pluginId = "p35", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR35::class) class SparseP35
@PluginDefaults(pluginId = "p36", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR36::class) class SparseP36
@PluginDefaults(pluginId = "p37", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR37::class) class SparseP37
@PluginDefaults(pluginId = "p38", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR38::class) class SparseP38
@PluginDefaults(pluginId = "p39", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR39::class) class SparseP39
@PluginDefaults(pluginId = "p40", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR40::class) class SparseP40
@PluginDefaults(pluginId = "p41", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR41::class) class SparseP41
@PluginDefaults(pluginId = "p42", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR42::class) class SparseP42
@PluginDefaults(pluginId = "p43", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR43::class) class SparseP43
@PluginDefaults(pluginId = "p44", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR44::class) class SparseP44
@PluginDefaults(pluginId = "p45", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR45::class) class SparseP45
@PluginDefaults(pluginId = "p46", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR46::class) class SparseP46
@PluginDefaults(pluginId = "p47", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(SparseR47::class) class SparseP47

@PluginDefaults(pluginId = BASE_PLUGIN_ID) @BindReaction(DenseR00::class) class DenseP00
@PluginDefaults(pluginId = "p01", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR01::class) class DenseP01
@PluginDefaults(pluginId = "p02", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR02::class) class DenseP02
@PluginDefaults(pluginId = "p03", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR03::class) class DenseP03
@PluginDefaults(pluginId = "p04", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR04::class) class DenseP04
@PluginDefaults(pluginId = "p05", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR05::class) class DenseP05
@PluginDefaults(pluginId = "p06", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR06::class) class DenseP06
@PluginDefaults(pluginId = "p07", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR07::class) class DenseP07
@PluginDefaults(pluginId = "p08", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR08::class) class DenseP08
@PluginDefaults(pluginId = "p09", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR09::class) class DenseP09
@PluginDefaults(pluginId = "p10", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR10::class) class DenseP10
@PluginDefaults(pluginId = "p11", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR11::class) class DenseP11
@PluginDefaults(pluginId = "p12", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR12::class) class DenseP12
@PluginDefaults(pluginId = "p13", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR13::class) class DenseP13
@PluginDefaults(pluginId = "p14", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR14::class) class DenseP14
@PluginDefaults(pluginId = "p15", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR15::class) class DenseP15
@PluginDefaults(pluginId = "p16", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR16::class) class DenseP16
@PluginDefaults(pluginId = "p17", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR17::class) class DenseP17
@PluginDefaults(pluginId = "p18", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR18::class) class DenseP18
@PluginDefaults(pluginId = "p19", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR19::class) class DenseP19
@PluginDefaults(pluginId = "p20", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR20::class) class DenseP20
@PluginDefaults(pluginId = "p21", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR21::class) class DenseP21
@PluginDefaults(pluginId = "p22", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR22::class) class DenseP22
@PluginDefaults(pluginId = "p23", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR23::class) class DenseP23
@PluginDefaults(pluginId = "p24", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR24::class) class DenseP24
@PluginDefaults(pluginId = "p25", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR25::class) class DenseP25
@PluginDefaults(pluginId = "p26", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR26::class) class DenseP26
@PluginDefaults(pluginId = "p27", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR27::class) class DenseP27
@PluginDefaults(pluginId = "p28", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR28::class) class DenseP28
@PluginDefaults(pluginId = "p29", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR29::class) class DenseP29
@PluginDefaults(pluginId = "p30", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR30::class) class DenseP30
@PluginDefaults(pluginId = "p31", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR31::class) class DenseP31
@PluginDefaults(pluginId = "p32", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR32::class) class DenseP32
@PluginDefaults(pluginId = "p33", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR33::class) class DenseP33
@PluginDefaults(pluginId = "p34", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR34::class) class DenseP34
@PluginDefaults(pluginId = "p35", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR35::class) class DenseP35
@PluginDefaults(pluginId = "p36", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR36::class) class DenseP36
@PluginDefaults(pluginId = "p37", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR37::class) class DenseP37
@PluginDefaults(pluginId = "p38", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR38::class) class DenseP38
@PluginDefaults(pluginId = "p39", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR39::class) class DenseP39
@PluginDefaults(pluginId = "p40", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR40::class) class DenseP40
@PluginDefaults(pluginId = "p41", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR41::class) class DenseP41
@PluginDefaults(pluginId = "p42", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR42::class) class DenseP42
@PluginDefaults(pluginId = "p43", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR43::class) class DenseP43
@PluginDefaults(pluginId = "p44", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR44::class) class DenseP44
@PluginDefaults(pluginId = "p45", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR45::class) class DenseP45
@PluginDefaults(pluginId = "p46", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR46::class) class DenseP46
@PluginDefaults(pluginId = "p47", dependsOn = [BASE_PLUGIN_ID]) @BindReaction(DenseR47::class) class DenseP47
// endregion
