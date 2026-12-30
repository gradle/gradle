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

import org.gradle.integtests.fixtures.executer.ExecutionResult
import org.gradle.kotlin.dsl.fixtures.AbstractKotlinIntegrationTest
import org.gradle.kotlin.dsl.fixtures.clickableUrlFor
import org.junit.Test
import spock.lang.Issue
import java.io.File

@Issue("https://github.com/gradle/gradle/issues/39225")
class UnusedReturnValueCheckerIntegrationTest : AbstractKotlinIntegrationTest() {

    @Test
    fun `reports unused return values in project script`() {
        val script = withBuildScript(scriptWithUnusedReturnValues)

        build("help").assertUnusedReturnValuesIn(script)
    }

    @Test
    fun `reports unused return values in settings script`() {
        val script = withSettings(scriptWithUnusedReturnValues)

        build("help").assertUnusedReturnValuesIn(script)
    }

    @Test
    fun `reports unused return values in init script`() {
        val script = withFile("my-init.gradle.kts", scriptWithUnusedReturnValues)

        build("help", "-I", script.name).assertUnusedReturnValuesIn(script)
    }

    @Test
    fun `reports unused return values in precompiled script plugin`() {
        withKotlinDslPlugin()
        withPrecompiledKotlinScript("my-plugin.gradle.kts", scriptWithUnusedReturnValues)

        compileKotlin().apply {
            assertOutputContains("$UNUSED_RETURN_VALUE of 'replace'.")
            assertOutputContains("$UNUSED_RETURN_VALUE of 'uppercase'.")
        }
    }

    @Test
    fun `does not report unused return value of unmarked functions or discarded values`() {
        withBuildScript(
            """
            fun unmarked(): String = "value"

            unmarked()
            val _ = "a-b".replace("-", "_")
            """
        )

        build("help").assertNotOutput(UNUSED_RETURN_VALUE)
    }

    @Test
    @Issue("https://github.com/gradle/gradle/issues/9367")
    fun `reports container element delegate providers that are not used as a delegate`() {
        // TODO: remove when the delegated property deprecations are reverted, see https://github.com/gradle/gradle/pull/40392
        executer.noDeprecationChecks()

        assertReportsUnusedReturnValues(
            statements = listOf("existing", "registering", "getting").flatMap { function ->
                listOf(
                    "tasks.$function",
                    "tasks.$function { }",
                    "tasks.$function(Task::class)",
                    "tasks.$function(Task::class) { }",
                    "configurations.$function { }",
                    "configurations { $function { } }",
                ).map { statement -> function to statement }
            }
        )
    }

    @Test
    @Issue("https://github.com/gradle/gradle/issues/9367")
    fun `does not report container element delegates or eager and lazy container functions`() {
        withBuildScript(
            """
            val a by tasks.registering { }
            val b by tasks.registering(Task::class)
            tasks.register<Task>("c")
            tasks.register<Task>("d") { }
            val help by tasks.existing { }
            val tasksTask = tasks.named<Task>("tasks") { }
            tasks.named<Task>("help")
            tasks.named<Task>("help") { }
            tasks.named("help", Task::class) { }
            tasks.getByName<Task>("help")
            tasks.getByName<Task>("help") { }
            tasks.withType<Copy> { }
            tasks["help"]
            tasks {
                "help" { }
                "help"(Task::class) { }
                "help"(Task::class)
            }
            """.trimIndent()
        )
        // TODO: remove when the delegated property deprecations are reverted, see https://github.com/gradle/gradle/pull/40392
        executer.noDeprecationChecks()

        build("help").assertNotOutput(UNUSED_RETURN_VALUE)
    }

    @Test
    @Issue("https://github.com/gradle/gradle/issues/9367")
    fun `reports live collections, providers and file collections that are not used`() {
        assertReportsUnusedReturnValues(
            preamble = """
                val provider = providers.provider { "a" }
                val files: FileCollection = files()
                val tree: FileTree = fileTree("src")
            """.trimIndent(),
            statements = listOf(
                "withType" to "tasks.withType<Copy>()",
                "withType" to "tasks.withType(Copy::class.java)",
                "withType" to "tasks { withType<Copy>() }",
                "withType" to "tasks { withType(Copy::class.java) }",
                "withType" to "configurations.withType<Configuration>()",
                "withType" to "plugins.withType<BasePlugin>()",
                "matching" to "tasks.matching { true }",
                "matching" to "tasks { matching { true } }",
                "matching" to "configurations.matching { true }",
                "matching" to "plugins.matching { true }",
                "named" to "tasks.named { true }",
                "named" to "configurations.named { true }",
                "map" to "provider.map { it }",
                "flatMap" to "provider.flatMap { provider }",
                "filter" to "provider.filter { true }",
                "zip" to "provider.zip(provider) { a, b -> a + b }",
                "orElse" to "provider.orElse(\"b\")",
                "orElse" to "provider.orElse(provider)",
                "plus" to "files.plus(files)",
                "minus" to "files.minus(files)",
                "filter" to "files.filter { true }",
                "matching" to "tree.matching { include(\"a\") }",
                "plus" to "tree.plus(tree)",
            )
        )
    }

    @Test
    @Issue("https://github.com/gradle/gradle/issues/9367")
    fun `does not report Java API functions that are useful as statements`() {
        withBuildScript(
            """
            tasks.register("a")
            tasks.register("b", Copy::class.java)
            tasks.register("c") { }
            tasks.named("a")
            tasks.named("a") { }
            tasks.getByName("a")
            tasks.withType(Copy::class.java) { }
            configurations.create("d")
            configurations.register("e")
            configurations.maybeCreate("e")
            fileTree("src").visit { }
            """.trimIndent()
        )

        build("help").assertNotOutput(UNUSED_RETURN_VALUE)
    }

    /**
     * Compiles a build script with the [statements], and asserts that the function of each one is reported.
     *
     * @param statements the name of the function to be reported, and the statement that calls it
     * @param preamble the lines before the statements
     */
    private
    fun assertReportsUnusedReturnValues(statements: List<Pair<String, String>>, preamble: String = "") {
        val script = withBuildScript((listOf(preamble) + statements.map { it.second }).joinToString("\n"))
        val firstLine = preamble.lines().size + 1

        build("help").apply {
            statements.forEachIndexed { index, (function, statement) ->
                assertUnusedReturnValue(script, "${firstLine + index}:${statement.indexOf(function) + 1}", function)
            }
        }
    }

    companion object {

        private
        val scriptWithUnusedReturnValues =
            """
            "a-b".replace("-", "_")
            "a-b".uppercase()
            """.trimIndent()

        private
        const val UNUSED_RETURN_VALUE = "Unused return value"

        private
        fun ExecutionResult.assertUnusedReturnValuesIn(script: File) {
            assertUnusedReturnValue(script, "1:7", "replace")
            assertUnusedReturnValue(script, "2:7", "uppercase")
        }

        private
        fun ExecutionResult.assertUnusedReturnValue(script: File, position: String, name: String) {
            assertOutputContains("w: ${clickableUrlFor(script)}:$position: $UNUSED_RETURN_VALUE of '$name'.")
        }
    }
}
