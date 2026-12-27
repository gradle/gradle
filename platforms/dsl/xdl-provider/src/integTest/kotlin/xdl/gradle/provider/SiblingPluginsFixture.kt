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
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import xdl.classpath.PACKED_ROOT

/**
 * Two settings plugins of one project, P and Q, siblings in the sense of `docs/specs/presets-spec.md` §15.1, in one
 * Maven repository. The carrier (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §9.3c) of P, [P_ID], declares
 * Q, [Q_ID], in its `dependsOn`. One jar holds both carriers and both Gradle plugin descriptors. It stands for the jar
 * of a project that applies `java-gradle-plugin` and has two `<plugin-id>.xdl` descriptors
 * ([xdl.gradleplugin.XdlGradlePlugin]). This fixture writes the carriers itself, in place of generated ones.
 *
 * Q ships the schema of the root `Widget`, its facade and a reaction, and the preset [Q_PRESET_NAME]. Its `apply()`
 * prints [Q_APPLIED_MARKER], an effect beyond its presets, which shows in the output of a build that applies Q whole.
 * P ships neither defaults nor presets.
 */
object SiblingPluginsFixture {

    const val P_ID = "com.example.siblingp"
    const val Q_ID = "com.example.siblingq"

    const val Q_PRESET_NAME = "qWidgetSibling"

    /** The `version` that [Q_PRESET_NAME] gives `widget`. */
    const val Q_WIDGET_VERSION = 7

    const val P_APPLIED_MARKER = "xdl-siblingp-plugin-applied"
    const val Q_APPLIED_MARKER = "xdl-siblingq-plugin-applied"

    private const val GROUP = "com.example"
    private const val ARTIFACT = "siblingpq"

    private val Q_SCHEMA = """
        package com.example.siblingq

        root Widget {
          widget {
            version: Int
          }
        }
    """.trimIndent()

    private val SOURCES: Map<String, String> = mapOf(
        "com/example/siblingq/Widget.java" to """
            package com.example.siblingq;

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
        "com/example/siblingq/WidgetReaction.java" to """
            package com.example.siblingq;

            public class WidgetReaction implements
                    org.gradle.api.xdl.Reaction<Widget, org.gradle.api.Project> {
                @Override
                public void on(Widget data,
                               org.gradle.api.Project context,
                               org.gradle.api.xdl.ReactionScope scope) {
                    System.out.println("xdl-siblingq-widget-version=" + data.version().get());
                }
            }
        """.trimIndent(),
        "com/example/siblingp/SiblingPPlugin.java" to """
            package com.example.siblingp;

            @org.gradle.api.xdl.PluginDefaults(
                pluginId = "$P_ID",
                dependsOn = {"$Q_ID"}
            )
            public class SiblingPPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                @Override
                public void apply(org.gradle.api.initialization.Settings settings) {
                    System.out.println("$P_APPLIED_MARKER");
                }
            }
        """.trimIndent(),
        "com/example/siblingq/SiblingQPlugin.java" to """
            package com.example.siblingq;

            @org.gradle.api.xdl.BindReaction(WidgetReaction.class)
            @org.gradle.api.xdl.PluginDefaults(
                pluginId = "$Q_ID",
                presets = "presets [\n  $Q_PRESET_NAME: widget { version $Q_WIDGET_VERSION } \n]"
            )
            public class SiblingQPlugin implements org.gradle.api.Plugin<org.gradle.api.initialization.Settings> {
                @Override
                public void apply(org.gradle.api.initialization.Settings settings) {
                    System.out.println("$Q_APPLIED_MARKER");
                }
            }
        """.trimIndent(),
    )

    /**
     * The URI of a Maven repository under [workDir] that holds the jar of P and Q, and a plugin marker for P only. Q
     * has no artifact of its own, and a build does not request it by id.
     */
    fun installRepo(workDir: File): String {
        val repo = File(workDir, "sibling-repo")
        val classes = FixtureRepo.compile(File(workDir, "sibling-src"), File(workDir, "sibling-classes"), SOURCES)
        writeSiblingJar(FixtureRepo.artifactFile(repo, GROUP, ARTIFACT, "jar"), classes)
        FixtureRepo.artifactFile(repo, GROUP, ARTIFACT, "pom").writeText(
            FixtureRepo.pom(GROUP, ARTIFACT, "jar", dependency = null)
        )
        FixtureRepo.installPluginMarker(repo, P_ID, GROUP, ARTIFACT)
        return repo.toURI().toString()
    }

    /**
     * Writes [jar] with every file under [classesDir], the Gradle plugin descriptors of P and Q, and the schema of Q.
     *
     * Deliberate: it does not widen [FixtureRepo.writeJar], which writes at most one Gradle plugin descriptor. No other
     * fixture writes two into one jar.
     */
    private fun writeSiblingJar(jar: File, classesDir: File) {
        JarOutputStream(jar.outputStream()).use { out ->
            classesDir.walkTopDown().filter { it.isFile }.forEach { file ->
                out.putNextEntry(JarEntry(file.relativeTo(classesDir).invariantSeparatorsPath))
                out.write(file.readBytes())
                out.closeEntry()
            }
            for ((id, implClass) in listOf(
                P_ID to "com.example.siblingp.SiblingPPlugin",
                Q_ID to "com.example.siblingq.SiblingQPlugin",
            )) {
                out.putNextEntry(JarEntry("META-INF/gradle-plugins/$id.properties"))
                out.write("implementation-class=$implClass\n".toByteArray())
                out.closeEntry()
            }
            out.putNextEntry(JarEntry("$PACKED_ROOT/$ARTIFACT.xdls"))
            out.write(Q_SCHEMA.toByteArray())
            out.closeEntry()
        }
    }
}
