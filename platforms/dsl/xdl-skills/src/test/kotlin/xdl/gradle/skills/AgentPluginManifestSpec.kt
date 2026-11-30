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

package xdl.gradle.skills

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import java.io.File
import java.io.StringReader

private const val SCHEMA_URL = "https://agent-plugins.org/schemas/1.0.0/plugin.schema.json"

// The `name` rule of the Agent Plugins 1.0.0 `plugin.schema.json`, its `pattern`, `minLength` and `maxLength`.
private val NAME_REGEX = Regex("^(?!.*(?:--|\\.\\.))[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?\$")
private val NAME_LENGTH = 1..64

// The `properties` the Agent Plugins 1.0.0 schema allows, a closed set (`additionalProperties` is false).
// The 1.1.0 schema also allows `displayName`, which these manifests do not set.
private val ALLOWED_FIELDS = setOf(
    "\$schema", "name", "version", "description", "author",
    "homepage", "repository", "license", "keywords", "extensions",
)

// The version each plugin of this project declares, which both its manifests must match.
private val EXPECTED_VERSION = mapOf("xdl-gradle-lang" to "0.3.0")

// The plugins of XDL, whose version XDL's copy of this spec pins. Here their two manifests only agree.
private val XDL_PLUGINS = setOf("xdl-lang")

/**
 * The conformance of each plugin's root `plugin.json` to the Agent Plugins 1.0.0 standard, and its
 * agreement with the Claude manifest `.claude-plugin/plugin.json` it mirrors. A plugin directory
 * keeps both manifests and one `skills/` tree, so the two carry the same metadata.
 *
 * It reads the manifests of every plugin that `marketplace.json` lists, in the skills of the distribution, which
 * `assembleDistributionSkills` assembles under the `distributionSkillsRoot` system property. The marketplace names
 * `./xdl-lang`, which only that directory holds. XDL's `:agent-skills-tests` holds a copy of this spec for `xdl-lang`.
 *
 * Deliberate: it parses a manifest with Gson and not a JSON-Schema validator. The Agent Plugins
 * 1.0.0 `plugin.schema.json` is small, and a validator would add a dependency. It does not parse with `xdl.json.Json`
 * either, as XDL's copy does, since the stable contract does not cover `Json.Obj`, and a reference to it from here fails
 * the coverage check of `@StableContract`.
 */
class AgentPluginManifestSpec : FunSpec({

    val skillsRoot = File(
        System.getProperty("distributionSkillsRoot") ?: error("distributionSkillsRoot system property not set by the build"),
    )

    fun obj(f: File): JsonObject {
        val reader = JsonReader(StringReader(f.readText())).apply { strictness = Strictness.STRICT }
        val parsed = JsonParser.parseReader(reader)
        check(reader.peek() == JsonToken.END_DOCUMENT) { "${f.relativeTo(skillsRoot)} holds more than one JSON value" }
        return parsed.takeIf { it.isJsonObject }?.asJsonObject
            ?: error("${f.relativeTo(skillsRoot)} is not a JSON object")
    }

    // Each plugin's name and directory, from `plugins[]` in `marketplace.json`.
    val marketplace = obj(skillsRoot.resolve(".claude-plugin/marketplace.json"))
    val marketplacePlugins: List<Pair<String, File>> =
        (marketplace.get("plugins")?.takeIf { it.isJsonArray }?.asJsonArray ?: error("marketplace.json has no plugins[]"))
            .map { it.asJsonObject }
            .map { p ->
                val name = p.string("name") ?: error("a marketplace plugin has no name")
                val source = p.string("source") ?: error("plugin $name has no source")
                name to skillsRoot.resolve(source).normalize()
            }

    test("inventory: marketplace plugins == dirs carrying a Claude manifest") {
        val fromMarketplace = marketplacePlugins.map { it.second.name }.sorted()
        val fromDisk = (skillsRoot.listFiles() ?: emptyArray())
            .filter { it.resolve(".claude-plugin/plugin.json").isFile }
            .map { it.name }.sorted()
        println("agent-plugin manifest inventory: $fromMarketplace")
        // A plugin in only the marketplace, or only the directory tree, fails this assertion.
        // Every plugin appears in both.
        fromDisk shouldContainExactly fromMarketplace
    }

    marketplacePlugins.forEach { (name, dir) ->
        context("plugin '$name'") {
            val claude = obj(dir.resolve(".claude-plugin/plugin.json"))
            val rootFile = dir.resolve("plugin.json")

            test("has a root (agent-plugins) plugin.json") {
                withClue("expected an agent-plugins manifest at ${rootFile.relativeTo(skillsRoot)}") {
                    rootFile.isFile shouldBe true
                }
            }

            if (rootFile.isFile) {
                val root = obj(rootFile)

                test("\$schema targets agent-plugins v1.0.0") {
                    root.string("\$schema") shouldBe SCHEMA_URL
                }

                test("name equals the directory and the Claude name, and matches the schema rule") {
                    val n = root.string("name")
                    n.shouldNotBeNull()
                    n shouldBe dir.name
                    n shouldBe claude.string("name")
                    withClue("name '$n' must match the published plugin.schema.json pattern") {
                        NAME_REGEX.matches(n) shouldBe true
                    }
                    n.length shouldBeGreaterThanOrEqual NAME_LENGTH.first
                    (n.length <= NAME_LENGTH.last) shouldBe true
                }

                if (name in XDL_PLUGINS) {
                    test("version is the same in BOTH manifests (lockstep; XDL guards the value)") {
                        val version = root.string("version")
                        version.shouldNotBeNull()
                        claude.string("version") shouldBe version
                    }
                } else {
                    test("version is the intended value in BOTH manifests (lockstep + value guard)") {
                        val expected = EXPECTED_VERSION[name]
                            ?: error("no EXPECTED_VERSION pinned for plugin '$name'")
                        root.string("version") shouldBe expected
                        claude.string("version") shouldBe expected
                    }
                }

                test("description/keywords/author mirror the Claude manifest (anti-drift)") {
                    for (field in listOf("description", "keywords", "author")) {
                        withClue("field '$field' must match .claude-plugin/plugin.json") {
                            root.get(field)?.toString() shouldBe claude.get(field)?.toString()
                        }
                    }
                }

                test("manifest is closed: keys ⊆ allowed, \$schema present, no dependencies") {
                    val keys = root.keySet()
                    withClue("unexpected top-level key(s): ${keys - ALLOWED_FIELDS}") {
                        (keys - ALLOWED_FIELDS).isEmpty() shouldBe true
                    }
                    ("\$schema" in keys) shouldBe true
                    // `dependencies` belongs to the Claude manifest only, so the root manifest must not carry it.
                    ("dependencies" in keys) shouldBe false
                }
            }
        }
    }
})

/** The string at [key], or null when the key is absent or holds another value, as `stringOrNull` of `xdl.json.Json`. */
private fun JsonObject.string(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
