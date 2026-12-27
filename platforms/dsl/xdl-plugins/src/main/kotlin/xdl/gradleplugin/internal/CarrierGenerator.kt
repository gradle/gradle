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

import xdl.data.ast.ConfigFile
import xdl.data.ast.NamedBlock
import xdl.data.ast.PropertyAssignment
import xdl.eval.SchemaRegistry

/**
 * The writer of the carrier of a plugin, the `Plugin<Settings>` class that the plugin's build generates from its
 * descriptor, `src/main/xdl/<plugin-id>.xdl`. The `@PluginDefaults` of the class holds the plugin id, the rule slots
 * of the descriptor as text and the `plugins` list of the descriptor. Each element of the `reactions` of the
 * descriptor is a `@BindReaction` of the class. A consuming build reads the annotations from the carriers of the
 * plugins it applies (`PluginDefaults` in `:xdl-api`). The design of a descriptor and its carrier is
 * `platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c.
 *
 * Besides the reaction classes of its descriptor, a carrier names only types of the JDK, of Gradle's API and of
 * `org.gradle.api.xdl`. Gradle's API and `org.gradle.api.xdl` are on the compile classpath of the plugin's author.
 */
object CarrierGenerator {

    /** A carrier: the path of its file, such as `com/example/foo/xdl/FooPlugin.java`, and its source. */
    class Carrier(val path: String, val source: String)

    /**
     * The carrier of [pluginId], from [config], the descriptor that [configSource] parses to. Its `dependsOn` lists
     * [dependsOn] in its order. The carrier's package is derived from the id ([CarrierNaming]).
     */
    fun generate(pluginId: String, config: ConfigFile, configSource: String, dependsOn: List<String>, registry: SchemaRegistry): Carrier {
        val pluginBody = PluginDescriptor.body(config)
        val reactions = PluginDescriptor.reactionRefs(pluginBody).map { it.value }
        val defaultsText = pluginBody?.let { defaultsListText(it, configSource, registry) } ?: ""
        val presetsText = pluginBody?.let { presetsMapText(it, configSource, registry) } ?: ""

        val fqn = CarrierNaming.carrierFqn(pluginId)
        val simpleName = fqn.substringAfterLast('.')
        val pkg = fqn.substringBeforeLast('.')

        val source = buildString {
            append("package $pkg;\n\n")
            // TODO: Refuse, located, a schema type of the carrier's package that captures the first segment of a
            // qualified name the carrier spells. Examples are `org` in `org.gradle.api.Plugin` and the first segment
            // of a reaction class. Today a `record org` in that package makes javac fail here with
            // `cannot find symbol`, with no located refusal.
            append("@org.gradle.api.xdl.PluginDefaults(\n")
            append("    pluginId = ${javaString(pluginId)},\n")
            append("    defaults = ${javaString(defaultsText)},\n")
            append("    presets = ${javaString(presetsText)}")
            if (dependsOn.isNotEmpty()) {
                append(",\n    dependsOn = {")
                append(dependsOn.joinToString(", ") { javaString(it) })
                append("}")
            }
            append("\n)\n")
            for (reaction in reactions) append("@org.gradle.api.xdl.BindReaction($reaction.class)\n")
            append("public class $simpleName implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {\n")
            // TODO: Spell `Override` so that javac does not resolve it to a schema type of that name. Today javac fails
            // here when a schema declares a type named `Override` in the carrier's package, with the error
            // `<carrier-package>.Override cannot be converted to java.lang.annotation.Annotation`.
            append("    @Override\n")
            append("    public void apply(org.gradle.api.initialization.Settings settings) {}\n")
            append("}\n")
        }
        return Carrier("${fqn.replace('.', '/')}.java", source)
    }

    /**
     * The text of the `[default]`-typed slot of [pluginBody], which [SchemaRegistry.defaultRuleProperty] finds by its
     * declared type (`docs/specs/defaults-as-typed-data.md` §4.2); empty when the body has none.
     *
     * Deliberate: it finds the slot by its type, and not by the name `defaults`, as [PluginDescriptor] reads the other
     * slots. `defaults` is an ordinary property name (§3.1), and nothing in the language makes a host give its slot
     * that name, though the bootstrap does.
     */
    private fun defaultsListText(pluginBody: NamedBlock, source: String, registry: SchemaRegistry): String =
        quotedPropertyText(registry.defaultRuleProperty(pluginBody, PluginDescriptor.host(registry)), source)

    /**
     * The text of the `[String: default]`-typed slot of [pluginBody], which [SchemaRegistry.presetRuleProperty] finds
     * by its declared type (`docs/specs/presets-spec.md` §9); empty when the body has none. It finds the slot by its
     * type for the reason of [defaultsListText].
     */
    private fun presetsMapText(pluginBody: NamedBlock, source: String, registry: SchemaRegistry): String =
        quotedPropertyText(registry.presetRuleProperty(pluginBody, PluginDescriptor.host(registry)), source)

    /**
     * The text of [prop] in [source], the text of its descriptor, in the form of `PluginDefaults` in
     * `:xdl-api`.
     */
    private fun quotedPropertyText(prop: PropertyAssignment?, source: String): String =
        prop?.let { "${it.name.name} " + source.substring(it.value.loc, it.value.endLoc) } ?: ""

    private fun javaString(s: String): String =
        buildString {
            append('"')
            for (c in s) when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
            append('"')
        }
}
