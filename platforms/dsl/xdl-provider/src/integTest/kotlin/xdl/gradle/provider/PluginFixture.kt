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
 * The settings plugin [PLUGIN_ID] in a Maven repository, which a consuming build resolves offline. Its jar holds a
 * schema and a `Plugin<Settings>`. In some scenarios, it also holds other classes, such as facades and the reactions
 * that the plugin's class binds as a carrier (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c).
 * [FixtureRepo] builds the repository.
 */
object PluginFixture {

    const val PLUGIN_ID = "com.example.xdlfixture"

    /** The line that the `apply()` of [PLUGIN_ID] prints. */
    const val APPLIED_MARKER = "xdl-fixture-plugin-applied"

    private const val GROUP = "com.example"
    private const val IMPL_ARTIFACT = "fixture-impl"

    /** A schema that parses, whose root `FixtureProject` a project's `build.gradle.xdl` configures. */
    val VALID_SCHEMA = """
        package com.example.fixture

        root FixtureProject {
          fixtureProject {
            name: String
          }
        }
    """.trimIndent()

    /**
     * [VALID_SCHEMA] as the host of the defaults of a project. The bootstrap trait `Defaults` gives `fixtureProject` a
     * `defaults` slot, in which a project's `build.gradle.xdl` writes its rules. `greeting` is a second property, which
     * a project can default apart from `name`. The facade of `FixtureProject` in [REACTION_SOURCES] reads only `name`.
     */
    val PROJECT_DEFAULTS_SCHEMA = """
        package com.example.fixture

        import xdl.gradle.bootstrap

        root FixtureProject with Defaults {
          fixtureProject {
            name: String
            greeting: String?
          }
        }
    """.trimIndent()

    /**
     * The facades of the bootstrap root `Settings` and of `FixtureProject`, written by hand, and a reaction to each,
     * which [REACTION_CARRIER_PLUGIN] binds. Each facade has the class name that
     * [xdl.gradle.reaction.ReflectiveFacadeBinder] computes from the qualified name of its root.
     */
    val REACTION_SOURCES: Map<String, String> = mapOf(
        "xdl/gradle/bootstrap/Settings.java" to """
            package xdl.gradle.bootstrap;

            public interface Settings extends org.gradle.api.xdl.RootFacade {
                org.gradle.api.provider.Provider<java.util.List<String>> include();

                static Settings from(org.gradle.api.xdl.ConfigurationNode node,
                                     org.gradle.api.provider.ProviderFactory providers) {
                    return new Impl(node, providers);
                }

                final class Impl implements Settings {
                    private final org.gradle.api.provider.Provider<java.util.List<String>> include;

                    private Impl(org.gradle.api.xdl.ConfigurationNode node,
                                 org.gradle.api.provider.ProviderFactory providers) {
                        java.util.List<String> value = node.findField("include")
                            .map(f -> f.asList(org.gradle.api.xdl.ConfigurationNode::asString))
                            .orElse(null);
                        this.include = providers.provider(() -> value);
                    }

                    @Override
                    public org.gradle.api.provider.Provider<java.util.List<String>> include() {
                        return include;
                    }
                }
            }
        """.trimIndent(),
        "com/example/fixture/FixtureProject.java" to """
            package com.example.fixture;

            public interface FixtureProject extends org.gradle.api.xdl.RootFacade {
                org.gradle.api.provider.Provider<String> name();

                static FixtureProject from(org.gradle.api.xdl.ConfigurationNode node,
                                           org.gradle.api.provider.ProviderFactory providers) {
                    return new Impl(node, providers);
                }

                final class Impl implements FixtureProject {
                    private final org.gradle.api.provider.Provider<String> name;

                    private Impl(org.gradle.api.xdl.ConfigurationNode node,
                                 org.gradle.api.provider.ProviderFactory providers) {
                        String value = node.field("name").asString();
                        this.name = providers.provider(() -> value);
                    }

                    @Override
                    public org.gradle.api.provider.Provider<String> name() {
                        return name;
                    }
                }
            }
        """.trimIndent(),
        "com/example/fixture/SettingsReaction.java" to """
            package com.example.fixture;

            public class SettingsReaction implements
                    org.gradle.api.xdl.Reaction<xdl.gradle.bootstrap.Settings, org.gradle.api.initialization.Settings> {
                @Override
                public void on(xdl.gradle.bootstrap.Settings data,
                               org.gradle.api.initialization.Settings context,
                               org.gradle.api.xdl.ReactionScope scope) {
                    System.out.println("xdl-reaction-include=" + data.include().get());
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
                }
            }
        """.trimIndent(),
    )

    val REACTION_CARRIER_PLUGIN = """
        package com.example.fixture;

        import org.gradle.api.Plugin;
        import org.gradle.api.initialization.Settings;

        @org.gradle.api.xdl.BindReaction(SettingsReaction.class)
        @org.gradle.api.xdl.BindReaction(ProjectReaction.class)
        public class FixtureSettingsPlugin implements Plugin<Settings> {
            @Override
            public void apply(Settings settings) {
                System.out.println("$APPLIED_MARKER");
            }
        }
    """.trimIndent()

    fun installReactionPluginRepo(workDir: File): String =
        installPluginRepo(workDir, VALID_SCHEMA, REACTION_SOURCES, REACTION_CARRIER_PLUGIN)

    /** The plugin class that the settings reaction of [SECOND_PLUGIN_SOURCES] passes to `PluginManager.apply`. */
    const val SECOND_PLUGIN_CLASS = "com.example.fixture.SecondSettingsPlugin"

    /**
     * The sources of a settings reaction that applies [SECOND_PLUGIN_CLASS], a declarative plugin
     * ([org.gradle.xdl.provider.DeclarativePlugins]). The reaction runs after the `plugins` block of the settings file.
     */
    val SECOND_PLUGIN_SOURCES: Map<String, String> = mapOf(
        "xdl/gradle/bootstrap/Settings.java" to REACTION_SOURCES["xdl/gradle/bootstrap/Settings.java"]!!,
        "com/example/fixture/SettingsReaction.java" to """
            package com.example.fixture;

            public class SettingsReaction implements
                    org.gradle.api.xdl.Reaction<xdl.gradle.bootstrap.Settings, org.gradle.api.initialization.Settings> {
                @Override
                public void on(xdl.gradle.bootstrap.Settings data,
                               org.gradle.api.initialization.Settings context,
                               org.gradle.api.xdl.ReactionScope scope) {
                    context.getPluginManager().apply(SecondSettingsPlugin.class);
                }
            }
        """.trimIndent(),
        "com/example/fixture/SecondSettingsPlugin.java" to """
            package com.example.fixture;

            @org.gradle.api.xdl.PluginDefaults(pluginId = "com.example.second")
            public class SecondSettingsPlugin
                    implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                @Override
                public void apply(org.gradle.api.initialization.Settings settings) {
                    System.out.println("second-plugin-applied");
                }
            }
        """.trimIndent(),
    )

    /** The source of the class of [PLUGIN_ID] that binds the settings reaction of [SECOND_PLUGIN_SOURCES]. */
    val SECOND_PLUGIN_CARRIER = """
        package com.example.fixture;

        import org.gradle.api.Plugin;
        import org.gradle.api.initialization.Settings;

        @org.gradle.api.xdl.BindReaction(SettingsReaction.class)
        public class FixtureSettingsPlugin implements Plugin<Settings> {
            @Override
            public void apply(Settings settings) {
                System.out.println("$APPLIED_MARKER");
            }
        }
    """.trimIndent()

    fun installReactionAppliesSecondPluginRepo(workDir: File): String =
        installPluginRepo(workDir, VALID_SCHEMA, SECOND_PLUGIN_SOURCES, SECOND_PLUGIN_CARRIER)

    fun installReactionPluginRepoWithProjectDefaults(workDir: File): String =
        installPluginRepo(workDir, PROJECT_DEFAULTS_SCHEMA, REACTION_SOURCES, REACTION_CARRIER_PLUGIN)

    /**
     * The URI of a Maven repository under [workDir] that holds [PLUGIN_ID], whose jar holds [schemaText] and the
     * classes of [pluginSource] and [extraSources]. [pluginSource] declares the class that the Gradle plugin descriptor
     * names, `com.example.fixture.FixtureSettingsPlugin`. Without [pluginSource], that class only prints
     * [APPLIED_MARKER].
     */
    fun installPluginRepo(
        workDir: File,
        schemaText: String,
        extraSources: Map<String, String> = emptyMap(),
        pluginSource: String? = null,
    ): String {
        val sources = mapOf("FixtureSettingsPlugin.java" to (pluginSource ?: defaultPluginSource())) + extraSources
        val classesDir = FixtureRepo.compile(File(workDir, "fixture-src"), File(workDir, "fixture-classes"), sources)

        val repo = File(workDir, "fixture-repo")
        FixtureRepo.writeJar(
            FixtureRepo.artifactFile(repo, GROUP, IMPL_ARTIFACT, "jar"), classesDir,
            schemas = mapOf("fixture.xdls" to schemaText),
            gradlePluginDescriptor = PLUGIN_ID to "com.example.fixture.FixtureSettingsPlugin",
        )
        FixtureRepo.artifactFile(repo, GROUP, IMPL_ARTIFACT, "pom").writeText(
            FixtureRepo.pom(GROUP, IMPL_ARTIFACT, "jar", dependency = null)
        )
        FixtureRepo.installPluginMarker(repo, PLUGIN_ID, GROUP, IMPL_ARTIFACT)

        return repo.toURI().toString()
    }

    private fun defaultPluginSource(): String = """
        package com.example.fixture;

        import org.gradle.api.Plugin;
        import org.gradle.api.initialization.Settings;

        public class FixtureSettingsPlugin implements Plugin<Settings> {
            @Override
            public void apply(Settings settings) {
                System.out.println("$APPLIED_MARKER");
            }
        }
    """.trimIndent()
}
