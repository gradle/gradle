/*
 * Copyright 2022 the original author or authors.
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

package org.gradle.kotlin.dsl.execution

import org.gradle.api.internal.plugins.DefaultPluginManager.CORE_PLUGIN_PREFIX
import org.gradle.kotlin.dsl.support.expectedKotlinDslPluginsVersion
import org.jetbrains.kotlin.lexer.KtTokens.DOT
import org.jetbrains.kotlin.lexer.KtTokens.LBRACE
import org.jetbrains.kotlin.lexer.KtTokens.LPAR
import org.jetbrains.kotlin.lexer.KtTokens.RBRACE


internal
sealed class PluginsBlockInterpretation {

    /**
     * The `plugins` block applies exactly the given list of [plugins].
     */
    data class Static(val plugins: List<ResidualProgram.PluginRequestSpec>) : PluginsBlockInterpretation()

    /**
     * The `plugins` block cannot be interpreted because of [reason].
     */
    data class Dynamic(val reason: String) : PluginsBlockInterpretation()
}


/**
 * Tells whether a plugin id, such as `org.gradle.java-library`, is the id of a Gradle core plugin that the accessor of the same name resolves to.
 *
 * It is not when the id is not the id of a core plugin, or when another declaration can take precedence over the core plugin accessor.
 */
internal
fun interface CorePluginIds {
    fun contains(pluginId: String): Boolean
}


internal
fun interpret(program: Program.Plugins, corePluginIds: CorePluginIds): PluginsBlockInterpretation {
    val blockString = program.fragment.blockString
    return when (val r = pluginsBlockParser(blockString)) {
        is ParserResult.Failure -> PluginsBlockInterpretation.Dynamic(r.reason)
        is ParserResult.Success -> r.result.let { (requests, lastRequest) ->
            interpretationOf(requests + listOfNotNull(lastRequest), corePluginIds)
        }
    }
}


private
fun interpretationOf(requests: List<ParsedPluginRequest>, corePluginIds: CorePluginIds): PluginsBlockInterpretation {
    val unknownAccessorRequest = requests.firstOrNull { it.isUnknownAccessor(corePluginIds) }
    return when (unknownAccessorRequest) {
        null -> PluginsBlockInterpretation.Static(requests.map { it.spec })
        else -> PluginsBlockInterpretation.Dynamic("Plugin accessor ${unknownAccessorRequest.accessor} is not known to resolve to a core plugin")
    }
}


/**
 * A plugin request parsed from the `plugins` block.
 *
 * [accessor] is set when the request is written as a plugin accessor, such as `` `java-library` ``.
 * Gradle generates such an accessor for every core plugin `org.gradle.<accessor>`, as `id("org.gradle.<accessor>")`.
 * Any other accessor, such as one of a precompiled script plugin, can only be resolved by the compiler.
 */
private
data class ParsedPluginRequest(val spec: ResidualProgram.PluginRequestSpec, val accessor: String? = null) {

    fun isUnknownAccessor(corePluginIds: CorePluginIds): Boolean =
        accessor != null && !isCorePluginAccessor(accessor, corePluginIds)

    /**
     * Core plugins with more segments after `org.gradle`, such as `org.gradle.kotlin.kotlin-dsl-project`, have no accessor.
     */
    private
    fun isCorePluginAccessor(accessor: String, corePluginIds: CorePluginIds): Boolean =
        '.' !in accessor && corePluginIds.contains(spec.id)
}


private
fun pluginRequestSpecOf(id: String, versionAndApply: Pair<String?, Boolean?>?): ResidualProgram.PluginRequestSpec =
    when (versionAndApply) {
        null -> ResidualProgram.PluginRequestSpec(id)
        else -> versionAndApply.let { (version, apply) ->
            ResidualProgram.PluginRequestSpec(id, version = version, apply = apply ?: true)
        }
    }


private
fun corePluginIdOf(accessor: String): String =
    CORE_PLUGIN_PREFIX + accessor.removeSurrounding("`")


private
val combinator = Combinator(ignoresComments = true, ignoresNewline = false)


private
val pluginsBlockParser = run {

    combinator.run {

        val parenString by debug {
            paren(stringLiteral)
        }

        val parenBool by debug {
            paren(booleanLiteral)
        }

        val kotlinPluginId by debug {
            symbol("kotlin") * parenString.map { "org.jetbrains.kotlin.$it" }
        }

        val pluginId by debug {
            (symbol("id") * parenString + kotlinPluginId)
        }

        val dot by debug {
            wsOrNewLine() * token(DOT)
        }

        val version by debug {
            symbol("version")
        }

        val apply by debug {
            symbol("apply")
        }

        val dotVersion by debug {
            dot * version * parenString
        }

        val dotApply by debug {
            dot * apply * parenBool
        }

        val infixVersion by debug {
            version * (parenString + stringLiteral)
        }

        val infixApply by debug {
            apply * (parenBool + booleanLiteral)
        }

        val optionalApply by debug {
            optional(dotApply + infixApply)
        }

        val optionalVersion by debug {
            optional(dotVersion + infixVersion)
        }

        val infixVersionApply by debug {
            infixVersion * optionalApply
        }

        val infixApplyVersion by debug {
            flip(infixApply, optionalVersion)
        }

        val dotVersionApply by debug {
            dotVersion * optionalApply
        }

        val dotApplyVersion by debug {
            flip(dotApply, optionalVersion)
        }

        val optionalVersionAndApply by debug {
            optional(infixVersionApply + infixApplyVersion + dotVersionApply + dotApplyVersion)
        }

        val pluginIdSpec by debug {
            zip(pluginId, optionalVersionAndApply) { id, versionAndApply ->
                ParsedPluginRequest(pluginRequestSpecOf(id, versionAndApply))
            }
        }

        val kotlinDslSpec by debug {
            zip(symbol("`kotlin-dsl`"), optionalApply) { _, a ->
                ParsedPluginRequest(
                    ResidualProgram.PluginRequestSpec(
                        "org.gradle.kotlin.kotlin-dsl",
                        expectedKotlinDslPluginsVersion,
                        apply = a ?: true
                    )
                )
            }
        }

        val pluginAccessor by debug {
            symbol() * notFollowedBy(LPAR)
        }

        val pluginAccessorSpec by debug {
            zip(pluginAccessor, optionalVersionAndApply) { accessor, versionAndApply ->
                ParsedPluginRequest(pluginRequestSpecOf(corePluginIdOf(accessor), versionAndApply), accessor)
            }
        }

        val pluginSpec by debug {
            pluginIdSpec + kotlinDslSpec + pluginAccessorSpec
        }

        val firstLines by debug {
            zeroOrMore(pluginSpec * statementSeparator())
        }

        val lastLine by debug {
            optional(pluginSpec * wsOrNewLine())
        }

        token(LBRACE) * wsOrNewLine() *
            firstLines *
            lastLine *
            token(RBRACE)
    }
}
