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

import org.junit.Test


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

    private
    fun withRootPackageJavaAccessorInBuildSrc() {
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
            "buildSrc/src/main/kotlin/JavaAccessor.kt",
            """
            import org.gradle.plugin.use.PluginDependenciesSpec
            import org.gradle.plugin.use.PluginDependencySpec

            val PluginDependenciesSpec.java: PluginDependencySpec
                get() = id("my-convention")
            """
        )
    }
}
