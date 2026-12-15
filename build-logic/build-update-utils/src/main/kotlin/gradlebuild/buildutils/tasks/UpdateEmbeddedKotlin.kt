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

package gradlebuild.buildutils.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.options.Option
import org.gradle.process.ExecOperations
import org.gradle.util.internal.VersionNumber
import org.jetbrains.annotations.VisibleForTesting
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject


/**
 * Sets the version of the embedded Kotlin everywhere needed (best effort).
 * Prints the known steps that need manual changes.
 */
@UntrackedTask(because = "Changes the sources of the build")
abstract class UpdateEmbeddedKotlin : DefaultTask() {

    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:Input
    @get:Option(option = "kotlin-version", description = "The new version of the embedded Kotlin.")
    abstract val kotlinVersion: Property<String>

    @get:Input
    @get:Optional
    @get:Option(
        option = "kotlin-dsl-language-version",
        description = "The Kotlin language version of the Kotlin DSL for the compatibility matrix. The default is the value of the last row."
    )
    abstract val kotlinDslLanguageVersion: Property<String>

    @get:Input
    @get:Optional
    @get:Option(
        option = "bump-kotlin-dsl-plugins-minor",
        description = "Moves the next version of the kotlin-dsl plugins to a new minor version."
    )
    abstract val bumpKotlinDslPluginsMinor: Property<Boolean>

    @get:Inject
    protected
    abstract val execOperations: ExecOperations

    @TaskAction
    fun action() {
        val newKotlin = kotlinVersion.get()
        val oldKotlin = update(SHARED_VERSIONS) { text ->
            val old = sharedVersion(text, "kotlin")
            replaceSharedVersion(text, "kotlin", newKotlin) to old
        }

        val pluginsVersion = update(KOTLIN_DSL_PLUGINS_BUILD_SCRIPT) { text ->
            val current = portalVersion(text)
            val next = if (bumpKotlinDslPluginsMinor.getOrElse(false)) nextMinorVersion(current) else current
            replacePortalVersion(text, next) to next
        }
        update(VERSION_CATALOG) { text ->
            replaceCatalogVersion(text, "kotlinDslPlugins", pluginsVersion) to Unit
        }

        val gradleVersion = file(VERSION_FILE).readText().trim()
        update(EMBEDDED_KOTLIN_VERSIONS) { text ->
            updateEmbeddedKotlinVersions(text, newKotlin, gradleVersion, kotlinDslLanguageVersion.orNull) to Unit
        }

        update(KOTLIN_TEST_TOOLCHAIN) { text ->
            replaceRequired(text, "DEFAULT_VERSION = \"$oldKotlin\"", "DEFAULT_VERSION = \"$newKotlin\"") to Unit
        }
        update(JVM_TEST_SUITE) { text ->
            replaceRequired(text, "Defaults to version {@code $oldKotlin}", "Defaults to version {@code $newKotlin}") to Unit
        }
        update(INIT_TEMPLATE_VERSIONS) { text ->
            replaceInitTemplateKotlinVersion(text, newKotlin) to Unit
        }

        val suspectReplacements = if (oldKotlin == newKotlin) emptyList() else updateDocumentation(oldKotlin, newKotlin)
        val leftovers = if (oldKotlin == newKotlin) emptyList() else gitGrep("-n", oldKotlin, listOf(".") + SCAN_EXCLUDES.map { ":(exclude)$it" })

        logger.quiet(report(oldKotlin, newKotlin, pluginsVersion, suspectReplacements, leftovers))
    }

    private
    fun updateDocumentation(oldKotlin: String, newKotlin: String): List<String> =
        gitGrep("-l", oldKotlin, DOCUMENTATION_PATHS).flatMap { path ->
            val file = file(path)
            val lines = file.readText().split("\n")
            file.writeText(lines.joinToString("\n") { it.replace(oldKotlin, newKotlin) })
            lines.withIndex()
                .filter { (_, line) -> line.contains(oldKotlin) && !line.contains("kotlin", ignoreCase = true) }
                .map { (index, line) -> "$path:${index + 1}: ${line.trim()}" }
        }

    private
    fun gitGrep(mode: String, text: String, paths: List<String>): List<String> {
        val output = ByteArrayOutputStream()
        execOperations.exec {
            workingDir = rootDirectory.get().asFile
            commandLine(listOf("git", "grep", mode, "-I", "-F", "-e", text, "--") + paths)
            standardOutput = output
            // git grep exits with 1 when it finds nothing
            isIgnoreExitValue = true
        }
        return output.toString(Charsets.UTF_8).lines().filter { it.isNotBlank() }
    }

    private
    fun <T> update(path: String, transform: (String) -> Pair<String, T>): T {
        val file = file(path)
        val (text, result) = try {
            transform(file.readText())
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Cannot update '$path': ${e.message}", e)
        }
        file.writeText(text)
        return result
    }

    private
    fun file(path: String): File =
        rootDirectory.file(path).get().asFile

    companion object {
        const val VERSION_FILE = "version.txt"
        const val VERSION_CATALOG = "gradle/dependency-management/distribution.versions.toml"
        const val SHARED_VERSIONS = "gradle/dependency-management/shared-versions.properties"
        const val EMBEDDED_KOTLIN_VERSIONS = "gradle/dependency-management/embedded-kotlin-versions.csv"
        const val KOTLIN_DSL_PLUGINS_BUILD_SCRIPT = "platforms/dsl/kotlin-dsl-plugins/build.gradle.kts"
        const val KOTLIN_TEST_TOOLCHAIN = "platforms/jvm/plugins-jvm-test-suite/src/main/java/org/gradle/api/testing/toolchains/internal/KotlinTestTestToolchain.java"
        const val JVM_TEST_SUITE = "platforms/jvm/plugins-jvm-test-suite/src/main/java/org/gradle/api/plugins/jvm/JvmTestSuite.java"
        const val INIT_TEMPLATE_VERSIONS = "platforms/software/build-init/src/main/resources/org/gradle/buildinit/tasks/templates/library-versions.properties"
        const val UPGRADE_GUIDES = "platforms/documentation/docs/src/docs/userguide/releases/upgrading"
        const val KOTLIN_GRADLE_PLUGIN_VERSIONS = "testing/internal-distribution-testing/src/main/groovy/org/gradle/integtests/fixtures/versions/KotlinGradlePluginVersions.groovy"

        /**
         * The documentation that shows the version of the embedded Kotlin. Each occurrence of the old version in it is replaced.
         */
        val DOCUMENTATION_PATHS = listOf(
            "platforms/documentation/docs/src/snippets",
            "platforms/documentation/docs/snippets.md",
            "platforms/documentation/docs/src/docs/rules/snippets.md",
            "platforms/documentation/docs/src/docs/userguide/reference/dependency-management/centralizing-dependencies/version_catalogs.adoc",
        )

        /**
         * Places where the old version stays: the history, and the files that other tasks own.
         */
        val SCAN_EXCLUDES = listOf(
            "platforms/documentation/docs/src/docs/userguide/releases",
            "platforms/documentation/docs/src/docs/release",
            EMBEDDED_KOTLIN_VERSIONS,
            "gradle/dependency-management/kotlin-versions.properties",
        )

        private
        val portalVersionRegex = Regex("""(?m)^val portalVersion = "([^"]+)"$""")

        private
        val initTemplateKotlinVersionRegex = Regex("""(?m)^kotlin=.*$""")

        @VisibleForTesting
        @JvmStatic
        fun catalogVersion(catalog: String, name: String): String =
            requireNotNull(catalogVersionRegex(name).find(catalog)) { "no version '$name'" }.groupValues[1]

        @VisibleForTesting
        @JvmStatic
        fun replaceCatalogVersion(catalog: String, name: String, version: String): String {
            catalogVersion(catalog, name)
            return catalogVersionRegex(name).replaceFirst(catalog, Regex.escapeReplacement("$name = \"$version!!\""))
        }

        private
        fun catalogVersionRegex(name: String) =
            Regex("""(?m)^${Regex.escape(name)} = "([^"!]+)!!"$""")

        @VisibleForTesting
        @JvmStatic
        fun sharedVersion(properties: String, name: String): String =
            requireNotNull(sharedVersionRegex(name).find(properties)) { "no version '$name'" }.groupValues[1]

        @VisibleForTesting
        @JvmStatic
        fun replaceSharedVersion(properties: String, name: String, version: String): String {
            sharedVersion(properties, name)
            return sharedVersionRegex(name).replaceFirst(properties, Regex.escapeReplacement("$name=$version!!"))
        }

        private
        fun sharedVersionRegex(name: String) =
            Regex("""(?m)^${Regex.escape(name)}=([^!\s]+)!!$""")

        @VisibleForTesting
        @JvmStatic
        fun portalVersion(buildScript: String): String =
            requireNotNull(portalVersionRegex.find(buildScript)) { "no portalVersion" }.groupValues[1]

        @VisibleForTesting
        @JvmStatic
        fun replacePortalVersion(buildScript: String, version: String): String {
            portalVersion(buildScript)
            return portalVersionRegex.replaceFirst(buildScript, Regex.escapeReplacement("val portalVersion = \"$version\""))
        }

        @VisibleForTesting
        @JvmStatic
        fun replaceInitTemplateKotlinVersion(properties: String, version: String): String {
            require(initTemplateKotlinVersionRegex.containsMatchIn(properties)) { "no kotlin version" }
            return initTemplateKotlinVersionRegex.replaceFirst(properties, Regex.escapeReplacement("kotlin=$version"))
        }

        @VisibleForTesting
        @JvmStatic
        fun nextMinorVersion(version: String): String {
            val parts = version.split(".")
            require(parts.size == 3 && parts.all { it.toIntOrNull() != null }) { "'$version' is not a major.minor.patch version" }
            return "${parts[0]}.${parts[1].toInt() + 1}.0"
        }

        /**
         * Sets the Kotlin version of the row of the given Gradle version. Adds the row if the last row is for an older Gradle version.
         */
        @VisibleForTesting
        @JvmStatic
        fun updateEmbeddedKotlinVersions(csv: String, kotlinVersion: String, gradleVersion: String, languageVersion: String?): String {
            val rows = csv.trimEnd('\n').split("\n")
            val last = rows.last().split(",")
            require(rows.size > 1 && last.size == 3) { "no row with three columns at the end" }
            val row = listOf(kotlinVersion, gradleVersion, languageVersion ?: last[2]).joinToString(",")
            val kept = if (last[1] == gradleVersion) rows.dropLast(1) else rows
            return (kept + row).joinToString("\n", postfix = "\n")
        }

        @VisibleForTesting
        @JvmStatic
        fun replaceRequired(text: String, old: String, new: String): String {
            require(text.contains(old)) { "no '$old'" }
            return text.replace(old, new)
        }

        @VisibleForTesting
        @JvmStatic
        fun isNewMinor(oldKotlin: String, newKotlin: String): Boolean {
            val old = VersionNumber.parse(oldKotlin)
            val new = VersionNumber.parse(newKotlin)
            return old.major != new.major || old.minor != new.minor
        }

        @VisibleForTesting
        @JvmStatic
        fun report(oldKotlin: String, newKotlin: String, pluginsVersion: String, suspectReplacements: List<String>, leftovers: List<String>): String =
            buildString {
                appendLine("Updated the embedded Kotlin from $oldKotlin to $newKotlin.")
                appendLine("The built distribution now expects the kotlin-dsl plugins $pluginsVersion.")
                appendLine()
                appendLine("Do these steps by hand:")
                remainingSteps(oldKotlin, newKotlin, pluginsVersion).forEach { appendLine("  - $it") }
                if (suspectReplacements.isNotEmpty()) {
                    appendLine()
                    appendLine("These lines had $oldKotlin and do not name Kotlin. They now have $newKotlin. Make sure that this is correct:")
                    suspectReplacements.forEach { appendLine("  $it") }
                }
                if (leftovers.isNotEmpty()) {
                    appendLine()
                    appendLine("These lines still have $oldKotlin. Update the ones that are about the embedded Kotlin:")
                    leftovers.forEach { appendLine("  $it") }
                }
            }.trimEnd()

        private
        fun remainingSteps(oldKotlin: String, newKotlin: String, pluginsVersion: String): List<String> =
            buildList {
                add("Describe the upgrade in the upgrade guide, in $UPGRADE_GUIDES.")
                if (isNewMinor(oldKotlin, newKotlin)) {
                    add("Update the JDK limits in $KOTLIN_GRADLE_PLUGIN_VERSIONS.")
                    add("Decide on new Kotlin language versions for the build and for the Kotlin DSL. If the one of the Kotlin DSL changes, set it in $EMBEDDED_KOTLIN_VERSIONS.")
                }
                add("Run CI. Only Gradleception must fail, because the kotlin-dsl plugins $pluginsVersion are not published.")
                add("Publish the kotlin-dsl plugins $pluginsVersion. Then set portalVersion in $KOTLIN_DSL_PLUGINS_BUILD_SCRIPT to the next patch version.")
            }
    }
}
