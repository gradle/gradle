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

/**
 * The settings plugin [BASE_ID], and other settings plugins whose carriers carry `@PluginDefaults`, in one Maven
 * repository. [FixtureRepo.installCarrier] writes the carriers (`platforms/dsl/docs/xdl/gradle-scripting-language.md`
 * §9.3c), in place of generated ones. A consuming build applies [BASE_ID] and the plugins of its scenario.
 *
 * Each plugin is an artifact of its own, whose POM has no dependency. Its edges in the authority order are the
 * `dependsOn` of its carrier ([org.gradle.api.xdl.PluginDefaults.dependsOn]).
 */
object PluginDefaultsFixture {

    /**
     * The plugin that ships the schema of `FixtureProject`, its facade and a project reaction that prints `name`,
     * `tags` and `env`. It has no defaults.
     */
    const val BASE_ID = "com.example.base"

    /** A plugin that defaults `name`, with no `dependsOn`. */
    const val A_ID = "com.example.a"

    /** A plugin that defaults `name` to a value other than the one [A_ID] gives it, with no `dependsOn`. */
    const val B_ID = "com.example.b"

    /** A plugin that defaults `name` to the value that [A_ID] gives it, with no `dependsOn`. */
    const val ASAME_ID = "com.example.asame"

    /** A plugin above two incomparable peers: it defaults `name` and declares [A_ID] and [B_ID] in its `dependsOn`. */
    const val CONV_ID = "com.example.conv"

    /** A plugin that defaults `name` and declares only [A_ID] of the two peers in its `dependsOn`. */
    const val CONVP_ID = "com.example.convp"

    /** A plugin that defaults `name` and declares [CYCLE_B_ID] in its `dependsOn`. */
    const val CYCLE_A_ID = "com.example.cyclea"

    /**
     * A plugin that defaults `name` to the value that [CYCLE_A_ID] gives it, and declares [CYCLE_A_ID] in its
     * `dependsOn`, which closes a cycle.
     */
    const val CYCLE_B_ID = "com.example.cycleb"

    /** A plugin that appends to `tags`, with no `dependsOn`, and that [TAGB_ID] declares. */
    const val TAGA_ID = "com.example.taga"

    /** A plugin that appends to `tags` an element other than [TAGA_ID]'s, and declares [TAGA_ID] in `dependsOn`. */
    const val TAGB_ID = "com.example.tagb"

    /** A plugin that appends to `tags`, with no `dependsOn`. */
    const val TAGX_ID = "com.example.tagx"

    /** A plugin that appends to `tags` another element than [TAGX_ID] does, with no `dependsOn`. */
    const val TAGY_ID = "com.example.tagy"

    /** A plugin that puts a key into `env`, with no `dependsOn`. */
    const val ENVX_ID = "com.example.envx"

    /** A plugin that puts into `env` another key than [ENVX_ID] does, with no `dependsOn`. */
    const val ENVY_ID = "com.example.envy"

    private const val GROUP = "com.example"

    /**
     * The schema of [BASE_ID]. `tags` and `env` are optional, so that a scenario whose plugins default neither can
     * omit them.
     */
    private val SCHEMA = """
        package com.example.fixture

        root FixtureProject {
          fixtureProject {
            name: String
            tags: [String]?
            env: [String: String]?
          }
        }
    """.trimIndent()

    private val BASE_SOURCES: Map<String, String> = mapOf(
        "com/example/fixture/FixtureProject.java" to """
            package com.example.fixture;

            public interface FixtureProject extends org.gradle.api.xdl.RootFacade {
                org.gradle.api.provider.Provider<String> name();
                org.gradle.api.provider.Provider<java.util.List<String>> tags();
                org.gradle.api.provider.Provider<java.util.Map<String, String>> env();

                static FixtureProject from(org.gradle.api.xdl.ConfigurationNode node,
                                           org.gradle.api.provider.ProviderFactory providers) {
                    return new Impl(node, providers);
                }

                final class Impl implements FixtureProject {
                    private final org.gradle.api.provider.Provider<String> name;
                    private final org.gradle.api.provider.Provider<java.util.List<String>> tags;
                    private final org.gradle.api.provider.Provider<java.util.Map<String, String>> env;

                    private Impl(org.gradle.api.xdl.ConfigurationNode node,
                                 org.gradle.api.provider.ProviderFactory providers) {
                        String value = node.field("name").asString();
                        this.name = providers.provider(() -> value);

                        java.util.List<String> tagsValue = node.findField("tags")
                            .map(f -> f.asList(org.gradle.api.xdl.ConfigurationNode::asString))
                            .orElse(null);
                        this.tags = providers.provider(() -> tagsValue);

                        java.util.Map<String, String> envValue = node.findField("env")
                            .map(f -> f.asMap(
                                org.gradle.api.xdl.ConfigurationNode::asString,
                                org.gradle.api.xdl.ConfigurationNode::asString))
                            .orElse(null);
                        this.env = providers.provider(() -> envValue);
                    }

                    @Override
                    public org.gradle.api.provider.Provider<String> name() { return name; }

                    @Override
                    public org.gradle.api.provider.Provider<java.util.List<String>> tags() { return tags; }

                    @Override
                    public org.gradle.api.provider.Provider<java.util.Map<String, String>> env() { return env; }
                }
            }
        """.trimIndent(),
        "com/example/fixture/ProjectReaction.java" to """
            package com.example.fixture;

            public class ProjectReaction implements
                    org.gradle.api.xdl.Reaction<FixtureProject, org.gradle.api.Project> {
                @Override
                public void on(FixtureProject data,
                               org.gradle.api.Project context,
                               org.gradle.api.xdl.ReactionScope scope) {
                    System.out.println("xdl-project-reaction-name=" + data.name().get());
                    System.out.println("xdl-project-reaction-tags=" + data.tags().getOrNull());
                    System.out.println("xdl-project-reaction-env=" + data.env().getOrNull());
                }
            }
        """.trimIndent(),
        "com/example/fixture/BasePlugin.java" to """
            package com.example.fixture;

            @org.gradle.api.xdl.BindReaction(ProjectReaction.class)
            public class BasePlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                @Override
                public void apply(org.gradle.api.initialization.Settings settings) {}
            }
        """.trimIndent(),
    )

    /** The URI of a Maven repository under [workDir] that holds every plugin of this fixture. */
    fun installRepo(workDir: File): String {
        val repo = File(workDir, "plugin-defaults-repo")

        installBase(workDir, repo)
        installDefaults(workDir, repo, A_ID, "from-a", dependsOn = emptyList())
        installDefaults(workDir, repo, B_ID, "from-b", dependsOn = emptyList())
        installDefaults(workDir, repo, ASAME_ID, "from-a", dependsOn = emptyList())
        installDefaults(workDir, repo, CONV_ID, "from-conv", dependsOn = listOf(A_ID, B_ID))
        installDefaults(workDir, repo, CONVP_ID, "from-convp", dependsOn = listOf(A_ID))
        installDefaults(workDir, repo, CYCLE_A_ID, "from-cycle", dependsOn = listOf(CYCLE_B_ID))
        installDefaults(workDir, repo, CYCLE_B_ID, "from-cycle", dependsOn = listOf(CYCLE_A_ID))
        installTagsAppend(workDir, repo, TAGA_ID, "from-a", dependsOn = emptyList())
        installTagsAppend(workDir, repo, TAGB_ID, "from-b", dependsOn = listOf(TAGA_ID))
        installTagsAppend(workDir, repo, TAGX_ID, "from-x", dependsOn = emptyList())
        installTagsAppend(workDir, repo, TAGY_ID, "from-y", dependsOn = emptyList())
        installEnvPut(workDir, repo, ENVX_ID, "k1", "v1", dependsOn = emptyList())
        installEnvPut(workDir, repo, ENVY_ID, "k2", "v2", dependsOn = emptyList())

        return repo.toURI().toString()
    }

    private fun installBase(workDir: File, repo: File) {
        val classes = FixtureRepo.compile(File(workDir, "base-src"), File(workDir, "base-classes"), BASE_SOURCES)
        install(repo, artifact = "base", pluginId = BASE_ID, implClass = "com.example.fixture.BasePlugin", classes = classes, schema = SCHEMA)
    }

    private fun installDefaults(workDir: File, repo: File, pluginId: String, value: String, dependsOn: List<String>) =
        FixtureRepo.installCarrier(
            workDir, repo, GROUP, pluginId,
            defaults = """
                defaults [
                  fixtureProject { name "$value" }
                ]
            """.trimIndent(),
            dependsOn = dependsOn,
        )

    private fun installTagsAppend(workDir: File, repo: File, pluginId: String, tag: String, dependsOn: List<String>) =
        FixtureRepo.installCarrier(
            workDir, repo, GROUP, pluginId,
            defaults = """
                defaults [
                  fixtureProject { tags { append ["$tag"] } }
                ]
            """.trimIndent(),
            dependsOn = dependsOn,
        )

    private fun installEnvPut(workDir: File, repo: File, pluginId: String, key: String, value: String, dependsOn: List<String>) =
        FixtureRepo.installCarrier(
            workDir, repo, GROUP, pluginId,
            defaults = """
                defaults [
                  fixtureProject { env { put [$key: "$value"] } }
                ]
            """.trimIndent(),
            dependsOn = dependsOn,
        )

    private fun install(repo: File, artifact: String, pluginId: String, implClass: String, classes: File, schema: String?) =
        FixtureRepo.install(repo, GROUP, artifact, pluginId, implClass, classes, schema)
}
