/*
 * Copyright 2026 Gradle and contributors.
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

package org.gradle.kotlin.dsl.compile

import org.hamcrest.CoreMatchers.hasItems
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import java.util.jar.JarEntry
import java.util.jar.JarFile


class PluginsBlockInterpretationIntegrationTest : AbstractCompileAvoidanceIntegrationTest() {

    @Test
    fun `plugins block with core plugin accessors is applied without compiling it`() {
        withUniqueScript(
            """
            plugins {
                `java-library`
                `maven-publish` apply true
            }

            java {
                withSourcesJar()
            }

            publishing {
                publications.register<MavenPublication>("library")
            }

            tasks.register("printPublications") {
                val publicationNames = publishing.publications.names
                doLast { println("publications: " + publicationNames) }
            }
            """
        )

        configureProject("printPublications")
            .assertBuildScriptClasspathCompilationAvoided()
            .assertBuildScriptBodyCompiledOnce()
            .assertOutputContains("publications: [library]")
    }

    @Test
    fun `plugins block with precompiled script plugin accessor is compiled`() {
        withKotlinDslPluginInBuildSrc()
        withFile(
            "buildSrc/src/main/kotlin/my-convention.gradle.kts",
            """
            tasks.register("conventionTask") {
                doLast { println("convention applied") }
            }
            """
        )
        withUniqueScript(
            """
            plugins {
                `java-library`
                `my-convention`
            }
            """
        )

        configureProject("conventionTask")
            .assertBuildScriptClasspathCompiled()
            .assertOutputContains("convention applied")
    }

    @Test
    fun `compiled plugins block resolves core plugin accessor to root package extension of the same name`() {
        withRootPackageJavaAccessorInBuildSrc()
        withUniqueScript(
            """
            plugins {
                java.apply(1 == 1)
            }
            """
        )

        configureProject("conventionTask")
            .assertBuildScriptClasspathCompiled()
            .assertOutputContains("convention applied")
    }

    @Test
    fun `plugins block with core plugin accessor honors root package extension of the same name`() {
        withRootPackageJavaAccessorInBuildSrc()
        withUniqueScript(
            """
            plugins {
                java
            }
            """
        )

        configureProject("conventionTask")
            .assertOutputContains("convention applied")
    }

    @Test
    fun `plugins block with core plugin accessor honors root package extension on Any of the same name`() {
        withRootPackageAccessorInBuildSrc(
            """val Any.`java-library`: PluginDependencySpec get() = (this as PluginDependenciesSpec).id("my-convention")"""
        )
        withUniqueScript(
            """
            plugins {
                `java-library`
            }
            """
        )

        configureProject("conventionTask")
            .assertOutputContains("convention applied")
    }

    @Test
    fun `plugins block with core plugin accessor honors root package extension on a type parameter of the same name`() {
        withRootPackageAccessorInBuildSrc(
            """val <T> T.`java-library`: PluginDependencySpec get() = (this as PluginDependenciesSpec).id("my-convention")"""
        )
        withUniqueScript(
            """
            plugins {
                `java-library`
            }
            """
        )

        configureProject("conventionTask")
            .assertOutputContains("convention applied")
    }

    @Test
    fun `plugins block with core plugin accessor honors root package extension on the plugins block receiver of the same name`() {
        withRootPackageAccessorInBuildSrc(
            """val org.gradle.kotlin.dsl.PluginDependenciesSpecScope.`java-library`: PluginDependencySpec get() = id("my-convention")"""
        )
        withUniqueScript(
            """
            plugins {
                `java-library`
            }
            """
        )

        configureProject("conventionTask")
            .assertOutputContains("convention applied")
    }

    @Test
    fun `plugins block with core plugin accessor honors root package inline extension with a reified type parameter of the same name`() {
        withRootPackageAccessorInBuildSrc(
            """inline val <reified T : PluginDependenciesSpec> T.`java-library`: PluginDependencySpec get() = id("my-convention")"""
        )
        withUniqueScript(
            """
            plugins {
                `java-library`
            }
            """
        )

        configureProject("conventionTask")
            .assertOutputContains("convention applied")
    }

    @Test
    fun `plugins block with core plugin accessor is applied without compiling it when buildSrc has root package precompiled script plugins`() {
        withKotlinDslPluginInBuildSrc()
        withFile(
            "buildSrc/src/main/kotlin/my-convention.gradle.kts",
            """
            tasks.register("conventionTask")
            """
        )
        withUniqueScript(
            """
            plugins {
                `java-library`
            }
            """
        )

        configureProject("help")
            .assertBuildScriptClasspathCompilationAvoided()
    }

    /**
     * The interpreter takes the core plugins from the plugin registry, the compiler takes them from the generated accessors.
     */
    @Test
    fun `every core plugin that the interpreter knows has an accessor`() {
        val accessors = corePluginDescriptorNames().filter { '.' !in it }
        assertThat(accessors, hasItems("java-library", "maven-publish"))

        withUniqueScript(
            """
            plugins {
                if (1 == 2) {
                    ${accessors.joinToString("\n                    ") { "`$it`" }}
                }
            }
            """
        )

        configureProject("help")
            .assertBuildScriptClasspathCompiled()
    }

    private
    fun corePluginDescriptorNames(): List<String> =
        distribution.gradleHomeDir.walkTopDown()
            .filter { it.isFile && it.extension == "jar" }
            .flatMap { jar -> JarFile(jar).use { it.entries().asSequence().map(JarEntry::getName).toList() } }
            .mapNotNull { corePluginDescriptor.matchEntire(it)?.groupValues?.get(1) }
            .filter { it !in DECLARATIVE_PLUGIN_IDS }
            .distinct()
            .sorted()
            .toList()

    private
    val corePluginDescriptor = Regex("META-INF/gradle-plugins/org\\.gradle\\.(.+)\\.properties")

    companion object {
        /**
         * Declarative (XDL) carrier plugins ship a plugin descriptor but have no generated Kotlin DSL accessor.
         *
         * See https://github.com/gradle/gradle-private/issues/5780
         */
        private val DECLARATIVE_PLUGIN_IDS = setOf("declarative-plugins")
    }

    private
    fun withRootPackageJavaAccessorInBuildSrc() =
        withRootPackageAccessorInBuildSrc("""val PluginDependenciesSpec.java: PluginDependencySpec get() = id("my-convention")""")

    private
    fun withRootPackageAccessorInBuildSrc(accessorDeclaration: String) {
        withKotlinDslPluginInBuildSrc()
        withFile(
            "buildSrc/src/main/kotlin/my-convention.gradle.kts",
            """
            tasks.register("conventionTask") {
                doLast { println("convention applied") }
            }
            """
        )
        withFile(
            "buildSrc/src/main/kotlin/PluginAccessor.kt",
            """
            import org.gradle.plugin.use.PluginDependenciesSpec
            import org.gradle.plugin.use.PluginDependencySpec

            $accessorDeclaration
            """
        )
    }
}
