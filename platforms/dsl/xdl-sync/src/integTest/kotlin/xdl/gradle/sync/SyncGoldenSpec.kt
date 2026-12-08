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

package xdl.gradle.sync

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import xdl.lsp.manifest.ManifestLayout
import java.io.File
import java.nio.file.Files

/**
 * The universes that `sync` writes for each scenario of `sync-scenarios/` (`platforms/dsl/docs/xdl/xdl-gradle-sync.md`
 * §7). The test runs the program in-process, with the distribution under test ([DistributionUnderTest]), whose model
 * builders the build action requests.
 */
class SyncGoldenSpec : FunSpec({
    val distro = DistributionUnderTest.installation

    beforeSpec {
        DistributionUnderTest.useIntegrationTestUserHome()
        DistributionUnderTest.useOwnDaemonRegistry()
    }
    afterSpec { DistributionUnderTest.stopDaemons() }

    SyncScenarioLoader.loadAll().forEach { scenario ->
        test("${scenario.file}: ${scenario.name}") {
            val buildDir = Files.createTempDirectory("xdl-sync").toFile()
            try {
                scenario.files.forEach { entry ->
                    File(buildDir, entry.path).apply { parentFile.mkdirs(); writeText(entry.content) }
                }
                scenario.jars.forEach { jar ->
                    val jarFile = File(buildDir, jar.path).apply { parentFile.mkdirs() }
                    java.util.jar.JarOutputStream(jarFile.outputStream()).use { out ->
                        jar.entries.forEach { e ->
                            out.putNextEntry(java.util.jar.JarEntry(e.path))
                            out.write(e.content.toByteArray())
                            out.closeEntry()
                        }
                    }
                }
                // The sync runs with isolated projects on, so that an access of a model builder to another project
                // fails the test. The test writes the `gradle.properties` that turns them on into each build of the
                // scenario, each a directory with a settings script.
                scenario.files
                    .filter { it.path.substringAfterLast('/').startsWith("settings.gradle") }
                    .map { File(buildDir, it.path).parentFile }
                    .distinct()
                    .forEach(::enableIsolatedProjects)
                val out = StringBuilder()
                val err = StringBuilder()
                val code = runSync(
                    arrayOf("sync", buildDir.absolutePath, "--gradle-installation", distro.absolutePath),
                    out, err,
                )
                withClue("exit=$code\n--- gradle output ---\n$err") { code shouldBe 0 }
                dumpUniverses(buildDir) shouldBe scenario.expected
            } finally {
                buildDir.deleteRecursively()
            }
        }
    }
})

internal fun enableIsolatedProjects(buildDir: File) {
    File(buildDir, "gradle.properties").writeText("org.gradle.unsafe.isolated-projects=true\n")
}

/** The universes of the latest manifest under [buildDir], as the `expected` text of a scenario writes them. */
internal fun dumpUniverses(buildDir: File): String {
    val lspDir = ManifestLayout.lspDir(buildDir)
    val manifest = ManifestLayout.latest(lspDir)
        ?: error("no multiverse manifest written under ${lspDir.path}")
    val yaml = Yaml(SafeConstructor(LoaderOptions()))

    val universes = manifest.readLines().filter { it.isNotBlank() }.map { address ->
        yaml.load<Map<String, Any?>>(File(ManifestLayout.universesDir(buildDir), "$address.json").readText())
    }
    return universes
        .sortedWith(compareBy({ it["kind"] as String }, { buildPathOf(it) }, { it["project"] as String? ?: "" }))
        .joinToString("\n") { renderUniverse(it, buildDir) }
        .trimEnd()
}

// The casts read the values of a universe file in the shapes of `docs/specs/multiverse-manifest.md` §4, which the YAML
// loader does not check.
@Suppress("UNCHECKED_CAST")
internal fun buildPathOf(universe: Map<String, Any?>): String =
    (universe["build"] as Map<String, Any?>)["path"] as String

// The casts read the values of a universe file in the shapes of `docs/specs/multiverse-manifest.md` §4, which the YAML
// loader does not check.
@Suppress("UNCHECKED_CAST")
internal fun renderUniverse(universe: Map<String, Any?>, buildDir: File): String = buildString {
    val build = universe["build"] as Map<String, Any?>
    append("universe ").append(universe["kind"])
        .append(" build=").append(build["path"])
        .append(" project=").append(universe["project"] as String? ?: "-")
        .append(" rootDir=").append(norm(build["rootDir"] as String, buildDir)).append('\n')
    (universe["selectors"] as List<Map<String, Any?>>).forEach { selector ->
        append("  selector ").append(selector["kind"])
            .append(' ').append(norm(selector["root"] as String, buildDir))
            .append(' ').append((selector["glob"] as List<*>).joinToString(","))
            .append(" role=").append(selector["role"])
        (selector["owningBuildPath"] as String?)?.let { append(" owningBuild=").append(it) }
        (selector["owningProjectPath"] as String?)?.let { append(" owningProject=").append(it) }
        append('\n')
    }
    (universe["members"] as List<Map<String, Any?>>).forEach { member ->
        append("  member ").append(member["documentName"])
            .append(" role=").append(member["role"])
            .append(" readOnly=").append(member["readOnly"])
            .append(" owner=").append((member["owner"] as String?)?.let { norm(it, buildDir) } ?: "-")
            .append(" path=").append(norm(member["path"] as String, buildDir))
        (member["buildPath"] as String?)?.let { append(" owningBuild=").append(it) }
        (member["projectPath"] as String?)?.let { append(" owningProject=").append(it) }
        // For the members that carry these fields, see `docs/specs/multiverse-manifest.md` §4.3.
        (member["kind"] as String?)?.let { append(" kind=").append(it) }
        (member["pluginId"] as String?)?.let { append(" pluginId=").append(it) }
        append('\n')
    }
    // The dump keeps the order of the entries, which the writer gives them (`docs/specs/multiverse-manifest.md` §5).
    //
    // Deliberate: the dump writes the id and the `dependsOn` of each entry, and not its `defaults` text. A scenario
    // asserts which plugins contribute defaults and what each declares in `dependsOn`, and not their rules.
    (universe["pluginDefaults"] as List<Map<String, Any?>>?)?.forEach { pd ->
        val dependsOn = (pd["dependsOn"] as List<*>).joinToString(",")
        append("  pluginDefault ").append(pd["pluginId"])
            .append(" dependsOn=").append(dependsOn.ifEmpty { "-" })
            .append('\n')
    }
}.trimEnd()

// A universe file spells each path with `/` (`docs/specs/multiverse-manifest.md` §5), and so does the dump. On
// Windows, the `\` of `buildDir.path` would match no path of the file.
internal fun norm(path: String, buildDir: File): String =
    path.replace(buildDir.canonicalFile.invariantSeparatorsPath, "<buildDir>")
        .replace(buildDir.absoluteFile.invariantSeparatorsPath, "<buildDir>")
