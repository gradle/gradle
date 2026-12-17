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

package xdl.gradle.provider

import java.io.File
import xdl.eval.NamedSchema
import xdl.gradle.BootstrapSchemas
import xdl.gradleplugin.Codegen

/**
 * Settings plugins for the presets of `docs/specs/presets-spec.md`, in one Maven repository. The base plugin,
 * [BASE_ID], ships [SCHEMA], its facade, and a project reaction that prints `javaVersion` and `debug`. A consuming
 * build applies it, with settings defaults and presets, or with a plugin of this fixture whose carrier ships presets
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c).
 *
 * Deliberate: the root is not the `FixtureProject` of [PluginFixture], whose only property is required. The root of
 * [SCHEMA] has a required property and a property that has a schema default. It is the root of the example of
 * `docs/specs/presets-spec.md` §0, without one default.
 */
object PresetsFixture {

    const val BASE_ID = "com.example.javalib"
    /**
     * A plugin that ships the preset [PLUGIN_PRESET_NAME] and no schema, whose carrier [FixtureRepo.installCarrier]
     * writes.
     */
    const val PLUGIN_PRESET_ID = "com.example.presetplugin"
    /** The preset, headed `javaLib`, that [PLUGIN_PRESET_ID] ships. */
    const val PLUGIN_PRESET_NAME = "pluginLib"

    /**
     * A plugin that ships a default and the preset [CODEGEN_PRESET_NAME], and no schema. [Codegen.generate] writes its
     * carrier from a descriptor ([installCodegenCarrierPlugin]).
     */
    const val CODEGEN_PRESET_ID = "com.example.codegenpreset"
    /** The preset, headed `javaLib`, that [CODEGEN_PRESET_ID] ships. */
    const val CODEGEN_PRESET_NAME = "java9Lib"

    /**
     * A plugin whose schema declares only a root with the block name `plugin`, which the bootstrap `PluginDescriptor`
     * declares too. A build re-hosts the text of a carrier in a body of `PluginDescriptor`; see `rehostedCarrierSource`
     * in `XdlApply`.
     */
    const val PLUGIN_BLOCK_NAME_ID = "com.example.pluginroot"

    private const val GROUP = "com.example"

    /**
     * The root `JavaLibrary` of `docs/specs/presets-spec.md` §0, without the default of `javaVersion`, and a record
     * `Dep`. `dep` gives [REFERENCING_PRESET_ID] a record-typed property, at which one of its presets references
     * another (§6.2, §14). The facade of [BASE_ID] does not read it.
     */
    val SCHEMA = """
        package com.example.javalib

        root JavaLibrary {
          javaLib {
            javaVersion: Int
            debug: Bool = true
            dep: Dep?
          }
        }

        record Dep {
          tag: String = "none"
        }
    """.trimIndent()

    private val BASE_SOURCES: Map<String, String> = mapOf(
        "com/example/javalib/JavaLibrary.java" to """
            package com.example.javalib;

            public interface JavaLibrary extends org.gradle.api.xdl.RootFacade {
                org.gradle.api.provider.Provider<Integer> javaVersion();
                org.gradle.api.provider.Provider<Boolean> debug();

                static JavaLibrary from(org.gradle.api.xdl.ConfigurationNode node,
                                        org.gradle.api.provider.ProviderFactory providers) {
                    return new Impl(node, providers);
                }

                final class Impl implements JavaLibrary {
                    private final org.gradle.api.provider.Provider<Integer> javaVersion;
                    private final org.gradle.api.provider.Provider<Boolean> debug;

                    private Impl(org.gradle.api.xdl.ConfigurationNode node,
                                 org.gradle.api.provider.ProviderFactory providers) {
                        int javaVersionValue = node.field("javaVersion").asInt();
                        this.javaVersion = providers.provider(() -> javaVersionValue);
                        boolean debugValue = node.field("debug").asBool();
                        this.debug = providers.provider(() -> debugValue);
                    }

                    @Override
                    public org.gradle.api.provider.Provider<Integer> javaVersion() { return javaVersion; }

                    @Override
                    public org.gradle.api.provider.Provider<Boolean> debug() { return debug; }
                }
            }
        """.trimIndent(),
        "com/example/javalib/JavaLibraryReaction.java" to """
            package com.example.javalib;

            public class JavaLibraryReaction implements
                    org.gradle.api.xdl.Reaction<JavaLibrary, org.gradle.api.Project> {
                @Override
                public void on(JavaLibrary data,
                               org.gradle.api.Project context,
                               org.gradle.api.xdl.ReactionScope scope) {
                    System.out.println("xdl-javalib-javaVersion=" + data.javaVersion().get());
                    System.out.println("xdl-javalib-debug=" + data.debug().get());
                }
            }
        """.trimIndent(),
        "com/example/javalib/JavaLibraryPlugin.java" to """
            package com.example.javalib;

            @org.gradle.api.xdl.BindReaction(JavaLibraryReaction.class)
            public class JavaLibraryPlugin implements
                    org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                @Override
                public void apply(org.gradle.api.initialization.Settings settings) {}
            }
        """.trimIndent(),
    )

    /** The URI of a Maven repository under [workDir] that holds only [BASE_ID]. */
    fun installRepo(workDir: File): String {
        val repo = File(workDir, "presets-repo")
        installBase(workDir, repo)
        return repo.toURI().toString()
    }

    /** The URI of a Maven repository under [workDir] that holds [BASE_ID] and [PLUGIN_PRESET_ID]. */
    fun installPluginShippedPresetRepo(workDir: File): String {
        val repo = File(workDir, "presets-repo")
        installBase(workDir, repo)
        FixtureRepo.installCarrier(
            workDir, repo, GROUP, PLUGIN_PRESET_ID,
            presets = """
                presets [
                  $PLUGIN_PRESET_NAME: javaLib { javaVersion 9 }
                ]
            """.trimIndent(),
        )
        return repo.toURI().toString()
    }

    /** The URI of a Maven repository under [workDir] that holds [BASE_ID] and [REFERENCING_PRESET_ID]. */
    fun installReferencingPresetRepo(workDir: File): String {
        val repo = File(workDir, "presets-repo")
        installBase(workDir, repo)
        FixtureRepo.installCarrier(
            workDir, repo, GROUP, REFERENCING_PRESET_ID,
            presets = """
                presets [
                  $REFERENCED_PRESET_NAME: Dep { tag "plugin-value" }
                  $REFERENCING_PRESET_NAME: javaLib { javaVersion 9  dep $REFERENCED_PRESET_NAME {} }
                ]
            """.trimIndent(),
        )
        return repo.toURI().toString()
    }

    /**
     * A plugin that ships the presets [REFERENCED_PRESET_NAME] and [REFERENCING_PRESET_NAME], and no schema. It is the
     * plugin side of an interposition (`docs/specs/presets-spec.md` §15.3). The other side is a settings file that
     * redefines [REFERENCED_PRESET_NAME].
     */
    const val REFERENCING_PRESET_ID = "com.example.refpresetplugin"

    /** A preset, headed `Dep`, that [REFERENCING_PRESET_ID] ships. */
    const val REFERENCED_PRESET_NAME = "depPreset"

    /**
     * A preset, headed `javaLib`, that [REFERENCING_PRESET_ID] ships. It references [REFERENCED_PRESET_NAME] as the
     * value of `dep`.
     */
    const val REFERENCING_PRESET_NAME = "bundleLib"

    /**
     * The URI of a Maven repository under [workDir] that holds [BASE_ID], [CODEGEN_PRESET_ID] and
     * [PLUGIN_BLOCK_NAME_ID].
     */
    fun installCodegenPresetRepo(workDir: File): String {
        val repo = File(workDir, "presets-repo")
        installBase(workDir, repo)
        installCodegenCarrierPlugin(workDir, repo)
        FixtureRepo.installCarrier(
            workDir, repo, GROUP, PLUGIN_BLOCK_NAME_ID,
            schema = """
                package com.example.pluginroot

                root PluginRoot {
                  plugin {
                    other: Int?
                  }
                }
            """.trimIndent(),
        )
        return repo.toURI().toString()
    }

    private fun installBase(workDir: File, repo: File) {
        val classes = FixtureRepo.compile(File(workDir, "javalib-base-src"), File(workDir, "javalib-base-classes"), BASE_SOURCES)
        install(repo, artifact = "javalib-base", pluginId = BASE_ID, implClass = "com.example.javalib.JavaLibraryPlugin", classes = classes, schema = SCHEMA)
    }

    /**
     * Installs into [repo] the plugin [CODEGEN_PRESET_ID], whose carrier [Codegen.generate] writes from a descriptor
     * with a default and a preset, both headed `javaLib`. The carrier is the class of the plugin (see
     * `PluginDescriptor.implementationClass` in `settings-bootstrap.xdls` of `:xdl-runtime`).
     *
     * Deliberate: [SCHEMA] is an imported schema of the generation, and not a schema of its source set. The generation
     * then writes only the carrier, and no facade of `JavaLibrary`, which the plugin does not use.
     */
    private fun installCodegenCarrierPlugin(workDir: File, repo: File) {
        val pluginId = CODEGEN_PRESET_ID
        val documentName = "$pluginId.xdl"
        val descriptorSource = """
            plugin {
              defaults [
                javaLib { debug false }
              ]
              presets [
                $CODEGEN_PRESET_NAME: javaLib { javaVersion 9 }
              ]
            }
        """.trimIndent()

        val output = Codegen.generate(
            schemas = emptyList(),
            importedSchemas = BootstrapSchemas.all() + NamedSchema("javalib.xdls", SCHEMA),
            configs = mapOf(documentName to descriptorSource),
        )
        val carrier = output.javaFiles.entries.single { (path, _) -> path.substringBeforeLast('/').endsWith("/xdl") }
        val fqn = carrier.key.removeSuffix(".java").replace('/', '.')

        val classes = FixtureRepo.compile(
            File(workDir, "codegenpreset-src"), File(workDir, "codegenpreset-classes"),
            mapOf(carrier.key to carrier.value),
        )
        install(repo, artifact = "codegenpreset", pluginId = pluginId, implClass = fqn, classes = classes, schema = null)
    }

    private fun install(repo: File, artifact: String, pluginId: String, implClass: String, classes: File, schema: String?) =
        FixtureRepo.install(repo, GROUP, artifact, pluginId, implClass, classes, schema)
}
