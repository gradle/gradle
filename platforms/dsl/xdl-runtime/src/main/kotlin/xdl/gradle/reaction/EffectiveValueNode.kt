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

import java.util.Optional
import org.gradle.api.xdl.ConfigurationNode
import org.gradle.api.xdl.NodeMapper
import xdl.conventions.UnionBranchLabels
import xdl.eval.CleanMapEntry
import xdl.eval.EffectiveComposedMap
import xdl.eval.EffectiveList
import xdl.eval.EffectiveMap
import xdl.eval.EffectivePoison
import xdl.eval.EffectivePrimitive
import xdl.eval.EffectiveRecord
import xdl.eval.EffectiveSequence
import xdl.eval.EffectiveValue
import xdl.eval.PoisonContributor
import xdl.eval.PoisonedMapEntry
import xdl.eval.PrimitiveValue
import xdl.eval.ResolvedList
import xdl.eval.ResolvedMap
import xdl.eval.ResolvedPrimitive
import xdl.eval.ResolvedRecord
import xdl.eval.renderTypeName

/**
 * The implementation of [ConfigurationNode] over a value of an evaluated tree, through which a generated facade reads
 * its node. With it, neither a facade nor a plugin author depends on `:xdl-eval`
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.7). The accessors return plain values, which a
 * facade wraps in `Provider`s.
 *
 * Its constructor throws an `IllegalStateException` on an [EffectivePoison], whose message names the conflict.
 */
class EffectiveValueNode(private val value: EffectiveValue) : ConfigurationNode {

    init {
        // The evaluator reports a located error for each poison that an instance materializes
        // (`docs/specs/composable-defaults-spec.md` §6.4). A caller builds a node on a poison only when it read past
        // those errors, or did not evaluate the tree. The check keeps a facade from giving a plugin a value that no
        // contributor agreed on.
        if (value is EffectivePoison) error("reached a poisoned value ${conflictOf(value.contributors, value.detail)}")
    }

    override fun field(name: String): ConfigurationNode =
        findField(name).orElseGet { error("no property '$name' on this record (${value::class.simpleName})") }

    override fun findField(name: String): Optional<ConfigurationNode> {
        val record = value as? EffectiveRecord
            ?: error("findField('$name') on a non-record node (${value::class.simpleName})")
        // The record leaves out an optional property that nothing sets, since an `EffectiveProperty` cannot be absent.
        val property = record.properties.firstOrNull { it.name == name } ?: return Optional.empty()
        return Optional.of(EffectiveValueNode(property.value))
    }

    /**
     * The value of this `Int` node, cut to its low 32 bits.
     *
     * TODO(gradle/xdcl#115): Read an `Int` outside the range of a Java `int` without cutting it. Today a facade reads
     * `4294967297` as 1.
     */
    override fun asInt(): Int = (primitive() as PrimitiveValue.Int).v.toInt()

    override fun asBool(): Boolean = (primitive() as PrimitiveValue.Bool).v

    override fun asString(): String = when (val p = primitive()) {
        is PrimitiveValue.Str -> p.v
        is PrimitiveValue.Sym -> p.v
        else -> error("expected a String/Symbol primitive, got ${p::class.simpleName}")
    }

    override fun asFloat(): Double = (primitive() as PrimitiveValue.Float).v

    override fun <T : Any> asList(element: NodeMapper<T>): List<T> = when (value) {
        // One arm reads a plain list and a composed one, by the values after the fold (see `EffectiveSequence`).
        is EffectiveSequence -> value.values.map { element.map(EffectiveValueNode(it)) }
        else -> error("asList on a non-list node (${value::class.simpleName})")
    }

    override fun <K : Any, V : Any> asMap(keyFn: NodeMapper<K>, valueFn: NodeMapper<V>): Map<K, V> {
        val out = LinkedHashMap<K, V>()
        fun put(entryKey: EffectiveValue, entryValue: EffectiveValue) {
            out[keyFn.map(EffectiveValueNode(entryKey))] = valueFn.map(EffectiveValueNode(entryValue))
        }
        when (value) {
            is EffectiveMap -> for (entry in value.entries) put(entry.key, entry.value)
            is EffectiveComposedMap -> for (entry in value.entries) {
                when (entry) {
                    is CleanMapEntry -> put(entry.key, entry.value)
                    is PoisonedMapEntry ->
                        error("asMap reached a poisoned key ${conflictOf(entry.contributors, entry.detail)}")
                }
            }
            else -> error("asMap on a non-map node (${value::class.simpleName})")
        }
        return out
    }

    // `renderTypeName` gives the label of a refinement, its `ResolvedRefinement.aliasName`. This function returns a
    // label for an `EffectiveContainerContribution` too, which every accessor of a value refuses, since it reads only
    // the type of the value.
    override fun resolvedBranch(): String = when (val type = value.type) {
        is ResolvedRecord -> type.qname.last
        is ResolvedPrimitive -> type.kind.name
        is ResolvedList -> UnionBranchLabels.LIST
        is ResolvedMap -> UnionBranchLabels.MAP
        else -> renderTypeName(type)
    }

    private fun primitive(): PrimitiveValue =
        (value as? EffectivePrimitive)?.value
            ?: error("expected a primitive node (${value::class.simpleName})")

    /** The conflict a poison of [contributors] stands for, in the message of a refusal to read it. */
    private fun conflictOf(contributors: List<PoisonContributor>, detail: String): String =
        "(${contributors.joinToString(" vs ") { it.label }}) — " +
            "materializing it requires resolving the conflict explicitly ($detail)"
}

