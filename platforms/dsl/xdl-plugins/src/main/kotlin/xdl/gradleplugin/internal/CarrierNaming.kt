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

/**
 * The name of the carrier class of a plugin id, such as `xdl.generated.plugins.ComExampleFooPlugin` for
 * `com.example.foo`. The codegen of the plugin's build writes the carrier under this name ([CarrierGenerator]). The
 * `gradlePlugin` registration names it when the descriptor declares no `implementationClass`
 * ([PluginRegistrationsSource]). Both compute it from the plugin id and nothing else
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c).
 *
 * TODO: Report or prevent a carrier class that two plugins share. Today the plugin's build checks only the
 * descriptors of its project (`generateCarriers` in `Codegen.kt`). For a descriptor `a.b` beside a dependency `a-b`,
 * the plugin's build generates the class that the build of the dependency generates. The name then gives one class for
 * both plugins in a consuming build that applies them.
 */
object CarrierNaming {

    /**
     * The package of every carrier. A schema can declare a type in it too; see `checkCarrierPathsAreFree` in
     * `Codegen.kt`.
     */
    const val PACKAGE = "xdl.generated.plugins"

    fun carrierFqn(pluginId: String): String = "$PACKAGE.${carrierSimpleName(pluginId)}"

    /**
     * The simple name of the carrier of [pluginId]. Two ids map to one name in these cases:
     *
     * - they differ only in their separators, such as `a.b` and `a-b`;
     * - they differ only in the case of the first letter of a segment, such as `a.b` and `a.B`;
     * - one has a separator where the other has a capital letter, such as `a.b` and `aB`;
     * - they differ in several of these ways, such as `a-b` and `AB`.
     */
    fun carrierSimpleName(pluginId: String): String =
        pluginId.split('.', '-', '_')
            .filter { it.isNotEmpty() }
            .joinToString("") { seg -> seg.replaceFirstChar { it.uppercaseChar() } } + "Plugin"
}
