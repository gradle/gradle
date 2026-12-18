/*
 * Copyright 2018 the original author or authors.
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
import org.gradle.kotlin.dsl.fixtures.containsMultiLineString
import org.gradle.kotlin.dsl.fixtures.normalisedPath

import org.hamcrest.CoreMatchers.containsString

import org.hamcrest.MatcherAssert.assertThat
import org.junit.Test
import spock.lang.Issue


class DependencyManagementIntegrationTest : AbstractKotlinIntegrationTest() {

    @Test
    fun `declare dependency constraints`() {

        withFile("repo/in-block/accessor-1.0.jar")
        withFile("repo/in-block/accessor-with-action-1.0.jar")
        withFile("repo/in-block/string-invoke-1.0.jar")
        withFile("repo/in-block/string-invoke-with-action-1.0.jar")
        withFile("repo/direct/accessor-1.0.jar")
        withFile("repo/direct/accessor-with-action-1.0.jar")
        withFile("repo/direct-block/string-invoke-1.0.jar")
        withFile("repo/direct-block/string-invoke-with-action-1.0.jar")

        withBuildScript(
            """
            plugins {
                `java-library`
            }

            // Declare some dependencies

            dependencies {
                api("in-block:accessor")
                api("in-block:accessor-with-action")
                api("in-block:string-invoke")
                api("in-block:string-invoke-with-action")
                api("direct:accessor")
                api("direct:accessor-with-action")
                api("direct-block:string-invoke")
                api("direct-block:string-invoke-with-action")
            }

            // Declare dependency constraints

            dependencies {
                constraints {
                    api("in-block:accessor:1.0")
                    api("in-block:accessor-with-action") {
                        version { strictly("1.0") }
                    }
                }
                (constraints) {
                    "api"("in-block:string-invoke:1.0")
                    "api"("in-block:string-invoke-with-action") {
                        version { strictly("1.0") }
                    }
                }
            }
            dependencies.constraints.api("direct:accessor:1.0")
            dependencies.constraints.api("direct:accessor-with-action") {
                version { strictly("1.0") }
            }
            (dependencies.constraints) {
                "api"("direct-block:string-invoke:1.0")
                "api"("direct-block:string-invoke-with-action") {
                    version { strictly("1.0") }
                }
            }

            repositories {
                ivy {
                    url = uri("${existing("repo").normalisedPath}")
                    patternLayout {
                        artifact("[organisation]/[module]-[revision].[ext]")
                    }
                }
            }
            """
        )

        build("dependencies", "--configuration", "api").apply {
            assertThat(
                output,
                containsMultiLineString(
                    """
                api - API dependencies for the 'main' feature. (n)
                +--- in-block:accessor (n)
                +--- in-block:accessor-with-action (n)
                +--- in-block:string-invoke (n)
                +--- in-block:string-invoke-with-action (n)
                +--- direct:accessor (n)
                +--- direct:accessor-with-action (n)
                +--- direct-block:string-invoke (n)
                \--- direct-block:string-invoke-with-action (n)
                """
                )
            )
        }

        listOf(
            "in-block:accessor",
            "in-block:accessor-with-action",
            "in-block:string-invoke",
            "in-block:string-invoke-with-action",
            "direct:accessor",
            "direct:accessor-with-action",
            "direct-block:string-invoke",
            "direct-block:string-invoke-with-action"
        ).forEach { dep ->
            build("dependencyInsight", "--configuration", "compileClasspath", "--dependency", dep).apply {
                assertThat(output, containsString("$dep:1.0 (by constraint)"))
            }
        }
    }

    @Test
    @Issue("https://github.com/gradle/gradle/issues/26602")
    fun `can use dependencyScope configuration provider in dependencies block`() {

        withFile("repo/in-block/accessor-1.0.jar")

        withBuildScript(
            """
            val foo = configurations.dependencyScope("foo")
            val bar = configurations.dependencyScope("bar") { }
            
            dependencies {
                foo("in-block:accessor:1.0")
                bar("in-block:accessor:1.0")
            }
            
            repositories {
                ivy {
                    url = uri("${existing("repo").normalisedPath}")
                    patternLayout {
                        artifact("[organisation]/[module]-[revision].[ext]")
                    }
                }
            }
            """
        )

        build("dependencies", "--configuration", "foo").apply {
            assertThat(
                output,
                containsMultiLineString(
                    """
                foo (n)
                \--- in-block:accessor:1.0 (n)
                """
                )
            )
        }
        build("dependencies", "--configuration", "bar").apply {
            assertThat(
                output,
                containsMultiLineString(
                    """
                bar (n)
                \--- in-block:accessor:1.0 (n)
                """
                )
            )
        }
    }

    @Test
    fun `dependencies block in build scripts configures a DependencyHandlerScope`() {

        withSettings(
            """
            rootProject.name = "root"
            include("lib")
            """
        )
        withBuildScriptIn("lib", """plugins { `java-library` }""")
        withBuildScript(
            """
            plugins {
                `java-library`
            }

            val myConf = configurations.create("myConf")

            dependencies {
                println("top-level receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                "implementation"("org:string-invoke:1")
                "implementation"("org:string-invoke-with-action:1") { isTransitive = false }
                implementation("org:accessor:1")
                implementation("org:accessor-with-action:1") { exclude(group = "x") }
                implementation(platform("org:platform:1"))
                implementation(project(":lib"))
                implementation(kotlin("stdlib"))
                myConf("org:configuration-invoke:1")
                configurations.implementation("org:configuration-provider-invoke:1")
                constraints {
                    println("constraints receiver is DependencyConstraintHandlerScope: ${'$'}{this is DependencyConstraintHandlerScope}")
                    "implementation"("org:constraint-string-invoke:1")
                    implementation("org:constraint-accessor:1")
                }
            }

            project.dependencies {
                println("explicit receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                "implementation"("org:explicit-receiver:1")
            }

            subprojects {
                plugins.withId("java-library") {
                    dependencies {
                        println("nested receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                        "implementation"("org:nested-string-invoke:1")
                    }
                }
            }

            allprojects {
                $printDeclaredDependenciesTask
            }
            """
        )

        build("printDeclared").apply {
            assertThat(output, containsString("top-level receiver is DependencyHandlerScope: true"))
            assertThat(output, containsString("constraints receiver is DependencyConstraintHandlerScope: true"))
            assertThat(output, containsString("explicit receiver is DependencyHandlerScope: true"))
            assertThat(output, containsString("nested receiver is DependencyHandlerScope: true"))
            listOf(
                ":implementation org:string-invoke:1",
                ":implementation org:string-invoke-with-action:1",
                ":implementation org:accessor:1",
                ":implementation org:accessor-with-action:1",
                ":implementation org:platform:1",
                ":implementation root:lib:unspecified",
                ":implementation org.jetbrains.kotlin:kotlin-stdlib:",
                ":implementation org:configuration-provider-invoke:1",
                ":implementation org:explicit-receiver:1",
                ":implementation constraint org:constraint-string-invoke:1",
                ":implementation constraint org:constraint-accessor:1",
                ":myConf org:configuration-invoke:1",
                ":lib:implementation org:nested-string-invoke:1",
            ).forEach {
                assertThat(output, containsString(it))
            }
        }
    }

    @Test
    fun `dependencies block in precompiled script plugins and compiled Kotlin plugins configures a DependencyHandlerScope`() {

        withKotlinBuildSrc()
        withFile(
            "buildSrc/src/main/kotlin/my-conventions.gradle.kts",
            """
            plugins { `java-library` }

            dependencies {
                println("precompiled script receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                "implementation"("org:precompiled-string-invoke:1")
                implementation("org:precompiled-accessor:1")
                constraints {
                    "implementation"("org:precompiled-constraint-string-invoke:1")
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
                    project.dependencies {
                        println("kotlin-dsl plugin receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                        "implementation"("org:kotlin-dsl-plugin-string-invoke:1")
                        add("implementation", "org:kotlin-dsl-plugin-add:1")
                    }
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
                    project.dependencies {
                        println("plain Kotlin plugin receiver is DependencyHandlerScope: ${'$'}{this is DependencyHandlerScope}")
                        "implementation"("org:plain-kotlin-plugin-string-invoke:1")
                        add("implementation", "org:plain-kotlin-plugin-add:1")
                    }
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
            """
        )
        withBuildScript(
            """
            plugins {
                id("my-conventions")
                id("plain-kotlin-plugin")
            }

            apply<my.KotlinDslPlugin>()

            $printDeclaredDependenciesTask
            """
        )

        build("printDeclared").apply {
            assertThat(output, containsString("precompiled script receiver is DependencyHandlerScope: true"))
            assertThat(output, containsString("kotlin-dsl plugin receiver is DependencyHandlerScope: true"))
            assertThat(output, containsString("plain Kotlin plugin receiver is DependencyHandlerScope: true"))
            listOf(
                ":implementation org:precompiled-string-invoke:1",
                ":implementation org:precompiled-accessor:1",
                ":implementation constraint org:precompiled-constraint-string-invoke:1",
                ":implementation org:kotlin-dsl-plugin-string-invoke:1",
                ":implementation org:kotlin-dsl-plugin-add:1",
                ":implementation org:plain-kotlin-plugin-string-invoke:1",
                ":implementation org:plain-kotlin-plugin-add:1",
            ).forEach {
                assertThat(output, containsString(it))
            }
        }
    }

    private
    val printDeclaredDependenciesTask =
        """
        tasks.register("printDeclared") {
            val declared = configurations.filter { it.name == "implementation" || it.name == "myConf" }.flatMap { conf ->
                val prefix = project.path.removeSuffix(":") + ":" + conf.name
                conf.dependencies.map { "${'$'}prefix ${'$'}{it.group}:${'$'}{it.name}:${'$'}{it.version}" } +
                    conf.dependencyConstraints.map { "${'$'}prefix constraint ${'$'}{it.group}:${'$'}{it.name}:${'$'}{it.version}" }
            }
            doLast { declared.forEach { println(it) } }
        }
        """
}
