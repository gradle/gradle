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

package xdl.gradleplugin

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import xdl.eval.NamedSchema
import xdl.gradleplugin.internal.Scenario
import xdl.gradleplugin.internal.ScenarioLoader
import java.io.File

/**
 * The output of [Codegen.generate] for each golden scenario of [ScenarioLoader], compared with the expectation of the
 * scenario. In the regeneration mode ([ScenarioLoader.regen]), the spec writes the output instead.
 */
class CodegenGoldenSpec : FunSpec({
    ScenarioLoader.loadAll().forEach { scenario ->
        test(scenario.displayId) {
            if (ScenarioLoader.regen) dumpScenario(scenario) else runScenario(scenario)
        }
    }
})

private fun Scenario.generate(): CodegenOutput = Codegen.generate(
    schemas.map { NamedSchema(it.documentName, it.source) },
    bootstrapSchemas + importedSchemas.map { NamedSchema(it.documentName, it.source) },
    configs,
    dependencyDescriptors.keys,
    dependencyDescriptorDocs,
)

private fun runScenario(scenario: Scenario) {
    if (scenario.expectedErrors != null) {
        val ex = shouldThrow<CodegenException> { scenario.generate() }
        ex.message!!.trim() shouldBe scenario.expectedErrors.trim()
        return
    }

    val output = scenario.generate()

    if (scenario.expectedWarnings != null) {
        withClue("codegen warnings") { output.warnings shouldBe scenario.expectedWarnings }
    }

    if (scenario.expectedJava != null) {
        // An inline scenario asserts only the files that it lists, the files of its topic. A realistic one asserts
        // the whole output.
        for ((path, expected) in scenario.expectedJava) {
            val actual = output.javaFiles[path]
                ?: error("scenario expected $path but codegen didn't produce it. Produced: ${output.javaFiles.keys.sorted()}")
            withClue("java file: $path") {
                actual.trim() shouldBe expected.trim()
            }
        }
        if (scenario.tier == ScenarioLoader.REALISTIC_TIER) {
            output.javaFiles.keys.sorted() shouldBe scenario.expectedJava.keys.sorted()
        }
    }
}

/**
 * Writes the output of [scenario], or its error, under `build/regen/<tier>/<file>/<name>/`, for a maintainer to copy
 * into the scenario.
 */
private fun dumpScenario(scenario: Scenario) {
    val dir = File("build/regen/${scenario.tier}/${scenario.file}/${scenario.name.replace(Regex("[^A-Za-z0-9._-]+"), "_")}")
    dir.mkdirs()
    val result = runCatching { scenario.generate() }
    val output = result.getOrElse { ex ->
        File(dir, "ERROR.txt").writeText((ex as? CodegenException)?.message ?: ex.toString())
        return
    }
    for ((path, content) in output.javaFiles) File(dir, "java/$path").apply { parentFile.mkdirs(); writeText(content) }
    if (output.warnings.isNotEmpty()) File(dir, "WARNINGS.txt").writeText(output.warnings.joinToString("\n", postfix = "\n"))
}
