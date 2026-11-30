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
 * Two settings plugins, P and Q, for the implication of `docs/specs/presets-spec.md` §15.1, in one Maven repository.
 * The carrier (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c) of P, [P_ID], declares Q, [Q_ID], in its
 * `dependsOn`. The POM of P's jar depends on Q's jar, which is then on the settings classpath of a build that requests
 * only P.
 *
 * Q ships the schema of the root `Widget`, its facade and a reaction, and the preset [Q_PRESET_NAME]. Its `apply()`
 * prints [Q_APPLIED_MARKER], an effect beyond its presets, which shows in the output of a build that applies Q whole.
 * P ships neither defaults nor presets.
 */
object ImpliedPluginsFixture {

    const val P_ID = "com.example.impliedp"
    const val Q_ID = "com.example.impliedq"
    private const val Q_IMPL_CLASS = "com.example.impliedq.ImpliedQPlugin"
    /**
     * The id that P declares in [installMissingRepo], for which no jar of the repository holds a Gradle plugin
     * descriptor. It stands for a version skew between P and its dependency.
     */
    const val GHOST_ID = "com.example.ghost"

    /**
     * The implementation class that the Gradle plugin descriptor of Q names in [installUnloadableRepo]. It is the
     * canonical name of a nested class, as a `ClassRef` writes it (see `ClassRef` in `settings-bootstrap.xdls` of
     * `:xdl-runtime`). The jar holds no such class.
     */
    const val UNLOADABLE_IMPL = "$Q_IMPL_CLASS.Nested"

    const val Q_PRESET_NAME = "qWidget"

    /** The `version` that [Q_PRESET_NAME] gives `widget`. */
    const val Q_WIDGET_VERSION = 9

    const val P_APPLIED_MARKER = "xdl-impliedp-plugin-applied"
    const val Q_APPLIED_MARKER = "xdl-impliedq-plugin-applied"

    private const val GROUP = "com.example"
    private const val P_ARTIFACT = "impliedp"
    private const val Q_ARTIFACT = "impliedq"

    val Q_SCHEMA = """
        package com.example.impliedq

        root Widget {
          widget {
            version: Int
          }
        }
    """.trimIndent()

    private val Q_SOURCES: Map<String, String> = mapOf(
        "com/example/impliedq/Widget.java" to """
            package com.example.impliedq;

            public interface Widget extends org.gradle.api.xdl.RootFacade {
                org.gradle.api.provider.Provider<Integer> version();

                static Widget from(org.gradle.api.xdl.ConfigurationNode node,
                                    org.gradle.api.provider.ProviderFactory providers) {
                    return new Impl(node, providers);
                }

                final class Impl implements Widget {
                    private final org.gradle.api.provider.Provider<Integer> version;

                    private Impl(org.gradle.api.xdl.ConfigurationNode node,
                                 org.gradle.api.provider.ProviderFactory providers) {
                        int value = node.field("version").asInt();
                        this.version = providers.provider(() -> value);
                    }

                    @Override
                    public org.gradle.api.provider.Provider<Integer> version() { return version; }
                }
            }
        """.trimIndent(),
        "com/example/impliedq/WidgetReaction.java" to """
            package com.example.impliedq;

            public class WidgetReaction implements
                    org.gradle.api.xdl.Reaction<Widget, org.gradle.api.Project> {
                @Override
                public void on(Widget data,
                               org.gradle.api.Project context,
                               org.gradle.api.xdl.ReactionScope scope) {
                    System.out.println("xdl-impliedq-widget-version=" + data.version().get());
                }
            }
        """.trimIndent(),
    )

    /** The URI of a Maven repository under [workDir] that holds P and Q. */
    fun installRepo(workDir: File): String = install(workDir, "implied-repo", qDependsOn = emptyList())

    /** The URI of a Maven repository under [workDir] that holds P and Q, where Q declares P too, in a cycle. */
    fun installCycleRepo(workDir: File): String = install(workDir, "implied-cycle-repo", qDependsOn = listOf(P_ID))

    /** The URI of a Maven repository under [workDir] that holds only P, which declares [GHOST_ID]. */
    fun installMissingRepo(workDir: File): String {
        val repo = File(workDir, "implied-missing-repo")
        installP(workDir, repo, dependsOn = listOf(GHOST_ID), pomDependency = null)
        return repo.toURI().toString()
    }

    /**
     * The URI of a Maven repository under [workDir] that holds P and Q, where the Gradle plugin descriptor of Q names
     * [UNLOADABLE_IMPL]. The rest of Q's jar is intact, so that only the loading of that class fails.
     */
    fun installUnloadableRepo(workDir: File): String {
        val repo = File(workDir, "implied-unloadable-repo")
        installQ(workDir, repo, dependsOn = emptyList(), implClass = UNLOADABLE_IMPL)
        installP(workDir, repo, dependsOn = listOf(Q_ID))
        return repo.toURI().toString()
    }

    private fun install(workDir: File, repoName: String, qDependsOn: List<String>): String {
        val repo = File(workDir, repoName)
        installQ(workDir, repo, dependsOn = qDependsOn)
        installP(workDir, repo, dependsOn = listOf(Q_ID))
        return repo.toURI().toString()
    }

    private fun installQ(
        workDir: File,
        repo: File,
        dependsOn: List<String>,
        implClass: String = Q_IMPL_CLASS,
    ) {
        val classes = FixtureRepo.compile(
            File(workDir, "impliedq-src"), File(workDir, "impliedq-classes"),
            Q_SOURCES + mapOf("com/example/impliedq/ImpliedQPlugin.java" to qCarrierSource(dependsOn)),
        )
        FixtureRepo.install(
            repo, GROUP, Q_ARTIFACT, Q_ID,
            implClass, classes, Q_SCHEMA,
        )
    }

    private fun installP(workDir: File, repo: File, dependsOn: List<String>, pomDependency: Pair<String, String>? = GROUP to Q_ARTIFACT) {
        val classes = FixtureRepo.compile(
            File(workDir, "impliedp-src"), File(workDir, "impliedp-classes"),
            mapOf("com/example/impliedp/ImpliedPPlugin.java" to pCarrierSource(dependsOn)),
        )
        FixtureRepo.install(
            repo, GROUP, P_ARTIFACT, P_ID,
            "com.example.impliedp.ImpliedPPlugin", classes, schema = null, dependency = pomDependency,
        )
    }

    private fun qCarrierSource(dependsOn: List<String>): String = """
        package com.example.impliedq;

        @org.gradle.api.xdl.BindReaction(WidgetReaction.class)
        @org.gradle.api.xdl.PluginDefaults(
            pluginId = "$Q_ID",
            presets = "presets [\n  $Q_PRESET_NAME: widget { version $Q_WIDGET_VERSION } \n]"${FixtureRepo.dependsOnClause(dependsOn)}
        )
        public class ImpliedQPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
            @Override
            public void apply(org.gradle.api.initialization.Settings settings) {
                System.out.println("$Q_APPLIED_MARKER");
            }
        }
    """.trimIndent()

    private fun pCarrierSource(dependsOn: List<String>): String = """
        package com.example.impliedp;

        @org.gradle.api.xdl.PluginDefaults(
            pluginId = "$P_ID"${FixtureRepo.dependsOnClause(dependsOn)}
        )
        public class ImpliedPPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
            @Override
            public void apply(org.gradle.api.initialization.Settings settings) {
                System.out.println("$P_APPLIED_MARKER");
            }
        }
    """.trimIndent()
}
