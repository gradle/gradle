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

import javax.lang.model.SourceVersion

/**
 * The name of the carrier class of a plugin id. The codegen of the plugin's build writes the carrier under this name
 * ([CarrierGenerator]); the `gradlePlugin` registration names it when the descriptor declares no `implementationClass`
 * ([PluginRegistrationsSource]). Both compute it from the plugin id and nothing else
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c, `platforms/dsl/docs/xdl/carrier-packages.md`).
 *
 * A carrier goes in a package derived from the plugin id — the id's segments, each escaped to a legal Java identifier,
 * plus the [MARKER_SEGMENT] — and is named after the id's last segment ([simpleName]). The package escaping is
 * injective, so two distinct plugin ids never map to one carrier class, even though their simple names may coincide:
 * `com.example.foo` gives `com.example.foo.xdl.FooPlugin`, and `a-b` and `a_b` give the distinct `a$h$b.xdl.ABPlugin`
 * and `a_b.xdl.ABPlugin`.
 *
 * The same rule applies to Gradle's own built-in carriers; their fully-qualified plugin ids land them under
 * `org.gradle`, so `org.gradle.declarative-plugins` gives `org.gradle.declarative$h$plugins.xdl.DeclarativePluginsPlugin`.
 * The build-logic manifest task re-implements this rule ([GenerateXdlCarrierManifests], since build-logic cannot depend
 * on `:xdl-plugins`), so the two must stay in step.
 */
object CarrierNaming {

    /** The last package segment of a carrier, which keeps it out of the author's own packages. */
    const val MARKER_SEGMENT = "xdl"

    /** The fully-qualified name of the carrier of [pluginId]: a package derived from the id, named after its last segment. */
    fun carrierFqn(pluginId: String): String = "${derivedPackage(pluginId)}.${simpleName(pluginId)}"

    /**
     * The derived package of a carrier of [pluginId]: each `.`-segment of the id escaped to a legal Java identifier
     * ([escapeSegment]), rejoined with `.`, plus the [MARKER_SEGMENT].
     */
    private fun derivedPackage(pluginId: String): String =
        pluginId.split('.').filter { it.isNotEmpty() }
            .joinToString(separator = ".", postfix = ".$MARKER_SEGMENT") { escapeSegment(it) }

    /**
     * [segment] escaped to a legal Java package identifier, injectively. `$` can never appear in a plugin id (see
     * [pluginIdProblem]), so each `$<code>$` marker is unambiguous and the transform is reversible:
     *
     * - each `-` becomes `$h$`;
     * - a segment that is a Java reserved keyword (or a `true`/`false`/`null` literal, or the reserved lone `_`) is
     *   prefixed with `$k$`;
     * - a segment that starts with a digit is prefixed with `$n$`.
     *
     * A keyword never contains `-` or starts with a digit, and a segment starting with `-` becomes `$h$…` (a legal
     * identifier start), so the three rules never conflict.
     *
     * The keyword test is pinned to [KEYWORD_SOURCE_VERSION], not the JDK running codegen, so the carrier name stays a
     * function of the plugin id alone: a word a future Java release reserves cannot silently change an existing
     * plugin's carrier class, which a consuming build may hard-code.
     */
    private fun escapeSegment(segment: String): String {
        val prefix = when {
            SourceVersion.isKeyword(segment, KEYWORD_SOURCE_VERSION) -> "\$k\$"
            segment.firstOrNull()?.isDigit() == true -> "\$n\$"
            else -> ""
        }
        return prefix + segment.replace("-", "\$h\$")
    }

    /**
     * The Java source version whose reserved words `escapeSegment` escapes. Pinned so the carrier name does not depend
     * on the JDK running codegen. Covers every classic keyword, the `true`/`false`/`null` literals and the reserved
     * lone `_` (a keyword since Java 9); the restricted identifiers `var`/`yield`/`record`/`sealed`/`permits` are not
     * keywords and are correctly left alone.
     */
    private val KEYWORD_SOURCE_VERSION = SourceVersion.RELEASE_17

    /**
     * The simple name of a carrier of [pluginId]: the id's last `.`-segment, split on `-` and `_` with each part's
     * first letter in upper case, joined, plus `Plugin`. So `com.example.foo` gives `FooPlugin` and `a-b` gives
     * `ABPlugin`. The name need not be unique — the derived package already is ([derivedPackage]) — only legal:
     *
     * - a keyword last segment becomes a legal class name once its first letter is capitalised (`int` -> `IntPlugin`);
     * - a `-` or `_` in the last segment splits it (`foo-bar` -> `FooBarPlugin`);
     * - a last segment that starts with a digit yields a name that would too, which a class name may not, so it is
     *   prefixed with `_` (`9to5` -> `_9to5Plugin`).
     */
    private fun simpleName(pluginId: String): String {
        val pascal = pluginId.substringAfterLast('.')
            .split('-', '_')
            .filter { it.isNotEmpty() }
            .joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }
        val name = pascal + "Plugin"
        return if (name.first().isDigit()) "_$name" else name
    }

    /**
     * A sentence that says why [pluginId] is not a plugin id the escaping can handle, or null when it is. The escaping
     * ([escapeSegment]) assumes the plugin-id alphabet, ASCII alphanumerics with `.`, `-` and `_`, and non-empty
     * segments. The XDL build derives the id from a descriptor's file name with no such check
     * ([PluginDescriptor.pluginIdOf]), so codegen establishes the premise here.
     */
    fun pluginIdProblem(pluginId: String): String? = when {
        pluginId.isEmpty() -> "a plugin descriptor must have a non-empty id"
        !pluginId.matches(PLUGIN_ID) ->
            "plugin id '$pluginId' has a character outside 'A-Z a-z 0-9 . _ -', or an empty segment; the carrier " +
                "class derived from it would not be a legal Java name"
        else -> null
    }

    /** The plugin-id grammar: one or more `.`-separated non-empty segments of ASCII alphanumerics, `-` and `_`. */
    private val PLUGIN_ID = Regex("""[A-Za-z0-9_-]+(\.[A-Za-z0-9_-]+)*""")
}
