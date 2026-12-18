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

package org.gradle.kotlin.dsl.integration

import org.gradle.kotlin.dsl.fixtures.AbstractKotlinIntegrationTest
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Test


/**
 * `Project` has `Action` overloads of `configurations`, `repositories` and `buildscript`, and `ScriptHandler`
 * has an `Action` overload of `dependencies`.
 * Kotlin callers must keep resolving these blocks to the Kotlin DSL scopes and extensions.
 *
 * The `buildscript` blocks configure the script classpath of `:lib`, which is resolved after the root project configured it.
 */
class ProjectConfigureBlocksIntegrationTest : AbstractKotlinIntegrationTest() {

    @Test
    fun `configurations, repositories and buildscript blocks in build scripts keep their Kotlin DSL receivers`() {

        withSettings(
            """
            rootProject.name = "root"
            include("lib")
            """
        )
        withBuildScriptIn("lib", "")
        withFile("lib/nested-marker/placeholder.txt")
        withBuildScript(
            """
            plugins { `java-library` }

            repositories {
                println("script repositories receiver is RepositoryHandler: ${'$'}{this is RepositoryHandler}")
                maven("https://example.com/script")
            }

            configurations {
                println("script configurations receiver is ConfigurationContainerScope: ${'$'}{this is ConfigurationContainerScope}")
                create("scriptConf")
                "scriptConf" { description = "configured by script string invoke" }
            }

            project.configurations {
                println("explicit receiver configurations receiver is ConfigurationContainerScope: ${'$'}{this is ConfigurationContainerScope}")
                create("explicitReceiverConf")
                "explicitReceiverConf" { description = "configured by explicit receiver string invoke" }
            }

            subprojects {
                buildscript {
                    println("nested buildscript receiver is ScriptHandlerScope: ${'$'}{this is ScriptHandlerScope}")
                    dependencies {
                        println("nested buildscript dependencies receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                        classpath(files("nested-marker"))
                    }
                }
                repositories {
                    maven("https://example.com/nested")
                }
                configurations {
                    println("nested configurations receiver is ConfigurationContainerScope: ${'$'}{this is ConfigurationContainerScope}")
                    create("nestedConf")
                    "nestedConf" { description = "configured by nested string invoke" }
                }
            }

            allprojects {
                $printBlocksTask
            }
            """
        )

        build("printBlocks").apply {
            listOf(
                "script repositories receiver is RepositoryHandler: true",
                "script configurations receiver is ConfigurationContainerScope: true",
                "explicit receiver configurations receiver is ConfigurationContainerScope: true",
                "nested buildscript receiver is ScriptHandlerScope: true",
                "nested buildscript dependencies receiver is DependencyHandlerScope: true",
                "nested configurations receiver is ConfigurationContainerScope: true",
                ": repository https://example.com/script",
                ": configuration scriptConf configured by script string invoke",
                ": configuration explicitReceiverConf configured by explicit receiver string invoke",
                ":lib: repository https://example.com/nested",
                ":lib: configuration nestedConf configured by nested string invoke",
                ":lib: classpath nested-marker",
            ).forEach {
                assertThat(output, containsString(it))
            }
        }
    }

    @Test
    fun `configurations, repositories and buildscript blocks in precompiled script plugins and compiled Kotlin plugins keep their Kotlin DSL receivers`() {

        withKotlinBuildSrc()
        withFile(
            "buildSrc/src/main/kotlin/my-conventions.gradle.kts",
            """
            repositories {
                println("precompiled script repositories receiver is RepositoryHandler: ${'$'}{this is RepositoryHandler}")
                maven("https://example.com/precompiled")
            }

            configurations {
                println("precompiled script configurations receiver is ConfigurationContainerScope: ${'$'}{this is ConfigurationContainerScope}")
                create("precompiledConf")
                "precompiledConf" { description = "configured by precompiled script string invoke" }
            }

            project.buildscript {
                println("precompiled script buildscript receiver is ScriptHandlerScope: ${'$'}{this is ScriptHandlerScope}")
                dependencies {
                    println("precompiled script buildscript dependencies receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                    classpath(files("precompiled-marker"))
                }
            }
            """
        )
        withFile(
            "buildSrc/src/main/kotlin/my/KotlinDslPlugin.kt",
            """
            package my

            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.kotlin.dsl.*

            class KotlinDslPlugin : Plugin<Project> {
                override fun apply(project: Project) {
                    ${pluginBody("kotlin-dsl plugin", "kotlinDsl", configurationsScope = "this")}
                }
            }
            """
        )

        withSettingsIn(
            "plain-kotlin-plugin",
            """
            pluginManagement {
                $repositoriesBlock
            }
            $defaultSettingsScript
            """
        )
        withBuildScriptIn(
            "plain-kotlin-plugin",
            """
            plugins {
                `java-gradle-plugin`
                kotlin("jvm") version embeddedKotlinVersion
            }

            $repositoriesBlock

            dependencies {
                compileOnly(gradleKotlinDsl())
            }

            gradlePlugin {
                plugins {
                    create("plainKotlinPlugin") {
                        id = "plain-kotlin-plugin"
                        implementationClass = "plain.PlainKotlinPlugin"
                    }
                }
            }
            """
        )
        withFile(
            "plain-kotlin-plugin/src/main/kotlin/plain/PlainKotlinPlugin.kt",
            """
            package plain

            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.kotlin.dsl.*

            class PlainKotlinPlugin : Plugin<Project> {
                override fun apply(project: Project) {
                    ${pluginBody("plain Kotlin plugin", "plainKotlin", configurationsScope = "it")}
                }
            }
            """
        )

        withSettings(
            """
            pluginManagement {
                includeBuild("plain-kotlin-plugin")
            }
            rootProject.name = "root"
            include("lib")
            """
        )
        withBuildScriptIn("lib", "")
        listOf("precompiled", "kotlinDsl", "plainKotlin").forEach {
            withFile("lib/$it-marker/placeholder.txt")
        }
        withBuildScript(
            """
            plugins {
                id("plain-kotlin-plugin") apply false
            }

            subprojects {
                apply(plugin = "my-conventions")
                apply(plugin = "plain-kotlin-plugin")
                apply<my.KotlinDslPlugin>()
            }

            allprojects {
                $printBlocksTask
            }
            """
        )

        build("printBlocks").apply {
            listOf("precompiled script", "kotlin-dsl plugin", "plain Kotlin plugin").forEach { site ->
                assertThat(output, containsString("$site repositories receiver is RepositoryHandler: true"))
                assertThat(output, containsString("$site configurations receiver is ConfigurationContainerScope: true"))
                assertThat(output, containsString("$site buildscript receiver is ScriptHandlerScope: true"))
                assertThat(output, containsString("$site buildscript dependencies receiver is DependencyHandlerScope: true"))
            }
            listOf("precompiled", "kotlinDsl", "plainKotlin").forEach { prefix ->
                assertThat(output, containsString(":lib: repository https://example.com/$prefix"))
                assertThat(output, containsString(":lib: configuration ${prefix}Conf configured by"))
                assertThat(output, containsString(":lib: classpath $prefix-marker"))
            }
        }
    }

    /**
     * Without `sam-with-receiver`, the `Action` of the `ConfigurationContainer` invoke operator is a lambda with `it`.
     */
    private
    fun pluginBody(site: String, prefix: String, configurationsScope: String) =
        """
        project.repositories {
            println("$site repositories receiver is RepositoryHandler: ${'$'}{this is org.gradle.api.artifacts.dsl.RepositoryHandler}")
            maven("https://example.com/$prefix")
        }
        project.configurations {
            val scope: Any = $configurationsScope
            println("$site configurations receiver is ConfigurationContainerScope: ${'$'}{scope is ConfigurationContainerScope}")
            with(scope as ConfigurationContainerScope) {
                create("${prefix}Conf")
                "${prefix}Conf" { description = "configured by $site string invoke" }
            }
        }
        project.buildscript {
            println("$site buildscript receiver is ScriptHandlerScope: ${'$'}{this is ScriptHandlerScope}")
            dependencies {
                println("$site buildscript dependencies receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                classpath(project.files("$prefix-marker"))
            }
        }
        """

    private
    val printBlocksTask =
        """
        tasks.register("printBlocks") {
            val prefix = project.path.removeSuffix(":") + ":"
            val lines =
                repositories.filterIsInstance<MavenArtifactRepository>().map { "${'$'}prefix repository ${'$'}{it.url}" } +
                    configurations.filter { it.description?.startsWith("configured by") == true }.map { "${'$'}prefix configuration ${'$'}{it.name} ${'$'}{it.description}" } +
                    buildscript.configurations["classpath"].dependencies.filterIsInstance<FileCollectionDependency>().flatMap { dependency ->
                        dependency.files.files.map { "${'$'}prefix classpath ${'$'}{it.name}" }
                    }
            doLast { lines.forEach { println(it) } }
        }
        """
}
