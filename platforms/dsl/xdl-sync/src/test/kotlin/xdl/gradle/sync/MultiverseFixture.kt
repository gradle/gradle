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

import xdl.lsp.manifest.BOOTSTRAP_OWNER
import xdl.lsp.manifest.FORMAT_VERSION
import xdl.lsp.manifest.KIND_BUILD_SCRIPTS
import xdl.lsp.manifest.KIND_PLUGIN_SOURCES
import xdl.lsp.manifest.ManifestLayout
import xdl.lsp.manifest.ROLE_CONFIG
import xdl.lsp.manifest.ROLE_DEFAULTS
import xdl.lsp.manifest.ROLE_LIBRARY
import xdl.lsp.manifest.ROLE_SOURCE
import xdl.lsp.manifest.SELECTOR_CONFIG_SCRIPTS
import xdl.lsp.manifest.SELECTOR_PLUGIN_SOURCES
import xdl.lsp.manifest.SETTINGS_FILE
import xdl.lsp.manifest.sha256Hex
import java.io.File
import java.nio.file.Files

/**
 * A new temporary directory, for a build.
 *
 * TODO: Delete the directory when its test ends. Today `deleteOnExit` deletes only an empty directory. A test that
 * writes a file into the directory leaves it behind, as most tests of `ShowSpec` and `GcSpec` do.
 */
internal fun createTempBuildDir(): File =
    Files.createTempDirectory("xdl-sync-test").toFile().apply { deleteOnExit() }

/**
 * Hand-written `.gradle/xdl/` trees in the layout that `sync` writes, for the tests of `show` and `gc`, which then run
 * with no Gradle build.
 *
 * Deliberate: the fixture writes the universe JSON as literal text, and does not encode it with `UniverseFiles`. A
 * fixture that used the writer would test the reader against its own encoder. The fixture takes the format version,
 * the vocabulary and the paths of [ManifestLayout] from `:xdl-lsp-manifest`, so that a change of one of them reaches
 * it.
 */
internal object MultiverseFixture {

    /** The path of the file of the bootstrap member, under `.gradle/xdl/`. */
    const val BOOTSTRAP_MEMBER = "bootstrap/settings-bootstrap.xdls"

    /**
     * A content address for the label [label], made from the label and not from the bytes of a file. It has the form
     * that the reader requires of each line of a manifest (`docs/specs/multiverse-manifest.md` §2).
     */
    fun address(label: String): String = sha256Hex(label.toByteArray()).take(16)

    /**
     * The path of [f], spelled as in a universe file (`docs/specs/multiverse-manifest.md` §5). Without this function,
     * the `\` of a Windows path would start an escape in the JSON text.
     *
     * Unlike the function of the same name in `MultiverseReadSpec` of the XDL repository, it does not render the path
     * with `xdl.json.Json`. `Json.Str` is not a `@StableContract` of the toolkit, which `checkXdlStableContractCoverage`
     * requires of the code that a test here references. The paths of the fixture hold no `"` and no control
     * character, the other characters that JSON escapes.
     */
    fun jsonPath(f: File): String = f.invariantSeparatorsPath

    fun universe(buildDir: File, label: String, json: String) {
        File(ManifestLayout.universesDir(buildDir), "${address(label)}.json").apply { parentFile.mkdirs(); writeText(json) }
    }

    fun manifest(buildDir: File, version: Int, labels: List<String>) {
        File(ManifestLayout.lspDir(buildDir), ManifestLayout.fileNameFor(version))
            .apply { parentFile.mkdirs(); writeText(labels.joinToString("\n", postfix = "\n") { address(it) }) }
    }

    fun member(buildDir: File, relativePath: String, content: String = "// schema\n"): File =
        File(ManifestLayout.xdlDir(buildDir), relativePath).apply { parentFile.mkdirs(); writeText(content) }

    fun bootstrapMemberJson(buildDir: File): String =
        """{ "documentName": "settings-bootstrap.xdls",
             "path": "${jsonPath(File(ManifestLayout.xdlDir(buildDir), BOOTSTRAP_MEMBER))}",
             "role": "$ROLE_LIBRARY", "readOnly": true, "owner": "$BOOTSTRAP_OWNER" }"""

    private fun selectorJson(
        kind: String,
        root: String,
        glob: List<String>,
        role: String,
        owningBuildPath: String? = null,
        owningProjectPath: String? = null,
    ): String = buildString {
        append("""{ "kind": "$kind", "root": "$root", """)
        append(""""glob": [${glob.joinToString(", ") { "\"$it\"" }}], "role": "$role"""")
        owningBuildPath?.let { append(""", "owningBuildPath": "$it"""") }
        owningProjectPath?.let { append(""", "owningProjectPath": "$it"""") }
        append(" }")
    }

    private fun universeJson(
        kind: String,
        buildPath: String,
        rootDir: String,
        project: String?,
        selectors: List<String>,
        members: List<String>,
    ): String = """
        {
          "formatVersion": $FORMAT_VERSION,
          "kind": "$kind",
          "build": { "path": "$buildPath", "rootDir": "$rootDir" },
          "project": ${project?.let { "\"$it\"" } ?: "null"},
          "selectors": [ ${selectors.joinToString(",\n")} ],
          "members": [ ${members.joinToString(",\n")} ]
        }
    """.trimIndent()

    /**
     * The multiverse of a root build that applies a plugin of the included build `build-logic`. It holds two of the
     * three universes of `sync-scenarios/02-included-build-logic.yaml`, with fewer selectors.
     */
    fun standard(): File {
        val dir = createTempBuildDir()
        member(dir, BOOTSTRAP_MEMBER)
        val srcDir = "${jsonPath(dir)}/build-logic/src/main/xdl"
        val bootstrap = bootstrapMemberJson(dir)

        universe(
            dir, "a1",
            universeJson(
                KIND_BUILD_SCRIPTS, ":", jsonPath(dir), null,
                selectors = listOf(
                    selectorJson(SELECTOR_CONFIG_SCRIPTS, jsonPath(dir), listOf("**/*.gradle.xdl"), ROLE_CONFIG),
                    selectorJson(SELECTOR_CONFIG_SCRIPTS, jsonPath(dir), listOf(SETTINGS_FILE), ROLE_DEFAULTS),
                    selectorJson(SELECTOR_PLUGIN_SOURCES, srcDir, listOf("*.xdls", "*.xdl"), ROLE_LIBRARY, ":build-logic", ":"),
                ),
                members = listOf(bootstrap),
            ),
        )
        universe(
            dir, "b2",
            universeJson(
                KIND_PLUGIN_SOURCES, ":build-logic", "${jsonPath(dir)}/build-logic", ":",
                selectors = listOf(selectorJson(SELECTOR_PLUGIN_SOURCES, srcDir, listOf("*.xdls", "*.xdl"), ROLE_SOURCE)),
                members = listOf(bootstrap),
            ),
        )
        manifest(dir, 1, listOf("a1", "b2"))
        return dir
    }
}
