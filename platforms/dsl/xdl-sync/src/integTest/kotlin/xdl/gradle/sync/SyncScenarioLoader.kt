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

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File

/**
 * The loader of the scenarios of `sync-scenarios/`, in the order of their file names. A file is a YAML list, and each
 * item is a scenario with the keys `name`, `files`, `expected` and, optionally, `jars` ([SyncScenario]).
 */
internal object SyncScenarioLoader {
    private const val ROOT = "sync-scenarios"

    fun loadAll(): List<SyncScenario> {
        val dir = javaClass.classLoader.getResource(ROOT)?.toURI()?.let(::File) ?: return emptyList()
        return (dir.listFiles { f -> f.name.endsWith(".yaml") } ?: emptyArray())
            .sortedBy { it.name }
            .flatMap { parse(it.name, it.readText()) }
    }

    // The casts read the values of a scenario in the shapes of the scenario file, which the YAML loader does not check.
    @Suppress("UNCHECKED_CAST")
    private fun parse(file: String, text: String): List<SyncScenario> {
        val entries = Yaml(SafeConstructor(LoaderOptions())).load<List<Map<String, Any?>>>(text)
        return entries.map { entry ->
            SyncScenario(
                file = file,
                name = entry["name"] as String,
                files = (entry["files"] as List<Map<String, Any?>>).map {
                    SyncScenario.FileEntry(it["path"] as String, it["content"] as String)
                },
                jars = (entry["jars"] as List<Map<String, Any?>>?).orEmpty().map { jar ->
                    SyncScenario.JarSpec(
                        path = jar["path"] as String,
                        entries = (jar["entries"] as List<Map<String, Any?>>).map {
                            SyncScenario.FileEntry(it["path"] as String, it["content"] as String)
                        },
                    )
                },
                expected = (entry["expected"] as String).trimEnd(),
            )
        }
    }
}
