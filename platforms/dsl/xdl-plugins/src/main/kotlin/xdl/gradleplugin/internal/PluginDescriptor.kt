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
import xdl.data.ast.ListValue
import xdl.data.ast.NamedBlock
import xdl.data.ast.StringValue
import xdl.data.ast.SymbolValue
import xdl.data.ast.Value
import xdl.eval.ResolvedRoot
import xdl.eval.SchemaRegistry
import xdl.gradle.BootstrapSchemas

/**
 * The reader of the slots of a plugin descriptor by their names. A descriptor is the file `<plugin-id>.xdl` of a
 * plugin's project, whose file name gives the plugin id ([pluginIdOf]). The descriptor is a body of the bootstrap root
 * `PluginDescriptor` (`settings-bootstrap.xdls` in `:xdl-runtime`), under the block name `plugin` or its qualified
 * block name.
 *
 * Deliberate: it reads each slot by its name, and not by its declared type, as [SchemaRegistry.defaultRuleProperty]
 * and [SchemaRegistry.presetRuleProperty] find the two rule slots. A class slot is typed by an alias of `ClassRef`,
 * which is a transparent alias of `Symbol`. The resolved type does not record a transparent alias. `plugins` is a
 * plain `[String]?`. The names are a fixed set, since the bootstrap root is closed.
 *
 * Deliberate: a slot accessor takes a nullable body and returns absence for a missing slot or a value of another type.
 * It does not throw. The evaluation of the descriptor reports a value of another type, located, and the accessors run
 * on paths that come before that report.
 *
 * The accessors of `implementationClass`, `reactions` and `plugins`, where a caller can locate a diagnostic, return
 * value nodes, one for each element of a list. The other accessors return texts.
 */
internal object PluginDescriptor {

    /**
     * The qualified block name of the bootstrap root `PluginDescriptor`, which names that root whatever other root
     * declares the block name `plugin`.
     */
    private const val QUALIFIED_BLOCK_NAME = "${BootstrapSchemas.PACKAGE}.plugin"

    const val FILE_SUFFIX = ".xdl"

    /**
     * The root that the rule slots of a descriptor are read against, the bootstrap root `PluginDescriptor`; null when
     * [registry] has no bootstrap. It finds the root by its qualified block name, whatever the head of the descriptor.
     * Codegen passes it as the host of every extraction of `:xdl-defaults` over a descriptor, and of the slot reads of
     * [CarrierGenerator].
     *
     * Deliberate: it takes no document, since every configuration document that codegen reads is a descriptor, of the
     * source set or of a dependency. A document is a descriptor by its role, and not by its head. With this host, a
     * packed descriptor under a bare `plugin` head keeps its rules when another jar declares a root with the block name
     * `plugin`. A consuming build keeps them too (`docs/specs/defaults-as-typed-data.md` §4.2).
     */
    fun host(registry: SchemaRegistry): ResolvedRoot? = registry.rootAtTopLevel(QUALIFIED_BLOCK_NAME)

    fun pluginIdOf(fileName: String): String = fileName.removeSuffix(FILE_SUFFIX)

    /** The first top-level body of [file], whatever its head; null when the file has none. */
    fun body(file: ConfigFile): NamedBlock? = file.bodies.firstOrNull()

    fun implementationClassRef(body: NamedBlock?): SymbolValue? =
        property(body, "implementationClass") as? SymbolValue

    fun reactionRefs(body: NamedBlock?): List<SymbolValue> =
        elements(body, "reactions").filterIsInstance<SymbolValue>()

    fun declaredPluginIds(body: NamedBlock?): List<StringValue> =
        elements(body, "plugins").filterIsInstance<StringValue>()

    fun displayName(body: NamedBlock?): String? = stringProperty(body, "displayName")

    fun description(body: NamedBlock?): String? = stringProperty(body, "description")

    fun tags(body: NamedBlock?): List<String> = stringList(body, "tags")

    private fun stringProperty(body: NamedBlock?, name: String): String? =
        (property(body, name) as? StringValue)?.value

    private fun stringList(body: NamedBlock?, name: String): List<String> =
        elements(body, name).filterIsInstance<StringValue>().map { it.value }

    private fun property(body: NamedBlock?, name: String): Value? =
        body?.properties?.firstOrNull { it.name.name == name }?.value

    private fun elements(body: NamedBlock?, name: String): List<Value> =
        (property(body, name) as? ListValue)?.elements ?: emptyList()
}
