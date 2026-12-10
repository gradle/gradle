/*
 * Copyright 2023 the original author or authors.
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

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.fixtures.AbstractKotlinIntegrationTest
import org.gradle.test.fixtures.file.LeaksFileHandles
import org.gradle.util.internal.TextUtil.normaliseFileSeparators
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Test


@LeaksFileHandles("Kotlin Compiler Daemon working directory")
class PrecompiledScriptPluginAccessorsIntegrationTest : AbstractKotlinIntegrationTest() {

    @Test
    fun `accessors are available after script body change`() {

        withKotlinBuildSrc()
        val myPluginScript = withFile(
            "buildSrc/src/main/kotlin/my-plugin.gradle.kts",
            """
            plugins { base }

            base {
                archivesName.set("my")
            }

            println("base")
            """
        )

        withDefaultSettings()
        withBuildScript(
            """
            plugins {
                `my-plugin`
            }
            """
        )

        build("help").apply {
            assertThat(output, containsString("base"))
        }

        myPluginScript.appendText(
            """

            println("modified")
            """.trimIndent()
        )

        build("help").apply {
            assertThat(output, containsString("base"))
            assertThat(output, containsString("modified"))
            assertOutputContains(":buildSrc:generatePrecompiledScriptPluginAccessors UP-TO-DATE")
        }

        myPluginScript.writeText(
            """
            plugins { java }

            java {
                sourceCompatibility = JavaVersion.VERSION_11
            }

            println("schema-changed-java-plugin")
            """.trimIndent()
        )

        build("help").apply {
            assertTaskExecuted(":buildSrc:generatePrecompiledScriptPluginAccessors")
            assertThat(output, containsString("schema-changed-java-plugin"))
        }

        myPluginScript.writeText(
            """
            package my

            plugins { java }

            java {
                sourceCompatibility = JavaVersion.VERSION_11
            }

            println("package-changed")
            """.trimIndent()
        )
        withBuildScript(
            """
            plugins {
                id("my.my-plugin")
            }
            """
        )

        build("help").apply {
            assertTaskExecuted(":buildSrc:generatePrecompiledScriptPluginAccessors")
            assertThat(output, containsString("package-changed"))
        }
    }

    @Test
    fun `accessors are available after re-running tasks`() {

        withKotlinBuildSrc()
        withFile(
            "buildSrc/src/main/kotlin/my-plugin.gradle.kts",
            """
            plugins { base }

            base {
                archivesName.set("my")
            }
            """
        )

        withDefaultSettings()
        withBuildScript(
            """
            plugins {
                `my-plugin`
            }
            """
        )

        build("clean")

        build("clean", "--rerun-tasks")
    }

    @Test
    fun `accessors are available after registering plugin`() {
        withSettings(
            """
            $defaultSettingsScript

            include("consumer", "producer")

            dependencyResolutionManagement {
                $repositoriesBlock
            }
            """
        )

        withBuildScript(
            """
            plugins {
                `java-library`
            }

            dependencies {
                api(project(":consumer"))
            }
            """
        )

        withFolders {

            "consumer" {
                withFile(
                    "build.gradle.kts",
                    """
                    plugins {
                        id("org.gradle.kotlin.kotlin-dsl")
                    }

                    // Forces dependencies to be visible as jars
                    // so we get plugin spec accessors
                    ${forceJarsOnCompileClasspath()}

                    dependencies {
                        implementation(project(":producer"))
                    }
                    """
                )

                withFile(
                    "src/main/kotlin/consumer-plugin.gradle.kts",
                    """
                    plugins { `producer-plugin` }
                    """
                )
            }

            "producer" {
                withFile(
                    "build.gradle",
                    """
                    plugins {
                        id("java-library")
                        id("java-gradle-plugin")
                    }
                    """
                )
                withFile(
                    "src/main/java/producer/ProducerPlugin.java",
                    """
                    package producer;
                    public class ProducerPlugin {
                        // Using internal class to verify https://github.com/gradle/gradle/issues/17619
                        public static class Implementation implements ${nameOf<Plugin<*>>()}<${nameOf<Project>()}> {
                            @Override public void apply(${nameOf<Project>()} target) {}
                        }
                    }
                    """
                )
            }
        }

        buildAndFail("assemble").run {
            // Accessor is not available on the first run as the plugin hasn't been registered.
            assertTaskScheduled(
                ":consumer:generateExternalPluginSpecBuilders"
            )
        }

        existing("producer/build.gradle").run {
            appendText(
                """
                gradlePlugin {
                    plugins {
                        producer {
                            id = 'producer-plugin'
                            implementationClass = 'producer.ProducerPlugin${'$'}Implementation'
                        }
                    }
                }
                """
            )
        }

        // Accessor becomes available after registering the plugin.
        build("assemble").run {
            assertTaskScheduled(
                ":consumer:generateExternalPluginSpecBuilders"
            )
        }
    }

    private
    inline fun <reified T> nameOf() = T::class.qualifiedName

    @Test
    fun `accessors are available after renaming precompiled script plugin from project dependency`() {

        withSettings(
            """
            $defaultSettingsScript

            include("consumer", "producer")

            dependencyResolutionManagement {
                $repositoriesBlock
            }
            """
        )

        withBuildScript(
            """
            plugins {
                `java-library`
                `kotlin-dsl` apply false
            }

            dependencies {
                api(project(":consumer"))
            }
            """
        )

        withFolders {

            "consumer" {
                withFile(
                    "build.gradle.kts",
                    """
                    plugins {
                        id("org.gradle.kotlin.kotlin-dsl")
                    }

                    // Forces dependencies to be visible as jars
                    // to reproduce the failure that happens in forkingIntegTest.
                    // Incidentally, this also allows us to write `stable-producer-plugin`
                    // in the plugins block below instead of id("stable-producer-plugin").
                    ${forceJarsOnCompileClasspath()}

                    dependencies {
                        implementation(project(":producer"))
                    }
                    """
                )

                withFile(
                    "src/main/kotlin/consumer-plugin.gradle.kts",
                    """
                    plugins { `stable-producer-plugin` }
                    """
                )
            }

            "producer" {
                withFile(
                    "build.gradle.kts",
                    """
                    plugins { id("org.gradle.kotlin.kotlin-dsl") }
                    """
                )
                withFile("src/main/kotlin/changing-producer-plugin.gradle.kts")
                withFile(
                    "src/main/kotlin/stable-producer-plugin.gradle.kts",
                    """
                    println("*42*")
                    """
                )
            }
        }

        build("assemble").run {
            assertTaskScheduled(
                ":consumer:generateExternalPluginSpecBuilders"
            )
        }

        existing("producer/src/main/kotlin/changing-producer-plugin.gradle.kts").run {
            renameTo(resolveSibling("changed-producer-plugin.gradle.kts"))
        }

        build("assemble").run {
            assertTaskScheduled(
                ":consumer:generateExternalPluginSpecBuilders"
            )
        }
    }

    @Test
    fun `can use accessors for plugin declared as compileOnly dependency`() {

        withSettings(
            """
            $defaultSettingsScript

            include("producer")
            include("consumer")

            dependencyResolutionManagement {
                $repositoriesBlock
            }
            """
        )
        withBuildScript("""plugins { `kotlin-dsl` apply false }""")
        withFolders {
            "producer" {
                withFile(
                    "build.gradle.kts",
                    """plugins { id("org.gradle.kotlin.kotlin-dsl") }"""
                )
                withFile(
                    "src/main/kotlin/producer-plugin.gradle.kts",
                    """tasks.register("producerPluginTask")"""
                )
            }
            "consumer" {
                withFile(
                    "build.gradle.kts",
                    """
                    plugins { id("org.gradle.kotlin.kotlin-dsl") }
                    dependencies {
                        compileOnly(project(":producer"))
                    }
                    """
                )
                withFile(
                    "src/main/kotlin/consumer-plugin.gradle.kts",
                    """
                    plugins {
                        id("producer-plugin")
                    }
                    tasks.producerPluginTask {}
                    """
                )
            }
        }

        build("assemble")
    }

    @Test
    fun `plugin descriptor in a library cannot inject code into precompiled script plugins`() {
        assertInjectedCodeDoesNotRun(
            jarEntries = sequenceOf("META-INF/gradle-plugins/notes.properties" to injectingDescriptor),
            configuration = "compileOnly",
            pluginsBlock = ""
        )
    }

    @Test
    fun `plugin descriptor next to a working plugin cannot inject code into precompiled script plugins`() {
        assertInjectedCodeDoesNotRun(
            jarEntries = sequenceOf(
                "META-INF/gradle-plugins/com.example.real.properties" to "implementation-class=org.gradle.api.plugins.BasePlugin".toByteArray(),
                "META-INF/gradle-plugins/com.example.docs.properties" to injectingDescriptor
            ),
            configuration = "implementation",
            pluginsBlock = "plugins { com.example.real }"
        )
    }

    private
    val injectingDescriptor =
        "implementation-class=a.B]*/fun\\tprintln(message:Any?)=kotlin.io.println(\"INJECTED\")/**[a.B".toByteArray()

    private
    fun assertInjectedCodeDoesNotRun(jarEntries: Sequence<Pair<String, ByteArray>>, configuration: String, pluginsBlock: String) {
        val jar = withZip("library.jar", jarEntries)
        withDefaultSettingsIn("buildSrc")
        withBuildScriptIn(
            "buildSrc",
            """
            plugins { `kotlin-dsl` }
            $repositoriesBlock
            dependencies { $configuration(files("${normaliseFileSeparators(jar.absolutePath)}")) }
            """
        )
        withFile(
            "buildSrc/src/main/kotlin/my-plugin.gradle.kts",
            """
            $pluginsBlock
            println("my-plugin applied")
            """
        )
        withDefaultSettings()
        withBuildScript("""plugins { id("my-plugin") }""")

        build("help").apply {
            assertThat(output, not(containsString("INJECTED")))
            assertThat(output, containsString("my-plugin applied"))
            assertThat(output, containsString("Ignoring 1 plugin descriptor(s) with an invalid plugin id or implementation class in '${jar.absolutePath}'."))
        }
    }

    private
    fun forceJarsOnCompileClasspath() = """
        configurations {
            compileClasspath {
                attributes {
                    attribute(
                        LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                        named(LibraryElements.JAR)
                    )
                }
            }
        }
    """
}
