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

import io.kotest.core.spec.style.FunSpec
import xdl.eval.NamedSchema
import xdl.gradleplugin.internal.Scenario
import xdl.gradleplugin.internal.ScenarioLoader

/**
 * The compilation by javac of the whole output of each codegen scenario that generates. [CodegenGoldenSpec] compares
 * the text of an output, which a golden can hold in a form that is not Java.
 *
 * The output compiles as one source set, since a file's supertypes, its `permits` clause and the arity of its `from`
 * calls refer to other files. The library set of a scenario ([generatedSets]) compiles with it.
 */
class GoldenCompileSpec : FunSpec({
    ScenarioLoader.loadAll()
        // A scenario of `errors:` generates nothing, and `CodegenGoldenSpec` checks its message.
        .filter { it.expectedErrors == null }
        .forEach { scenario ->
            test(scenario.displayId) {
                val outputs = generatedSets(scenario).filter { it.javaFiles.isNotEmpty() }
                // A scenario may generate no file, such as a schema of transparent aliases only.
                if (outputs.isNotEmpty()) compileFacades(*outputs.toTypedArray())
            }
        }
})

/**
 * The outputs of the source set of [scenario], and of its library set, unless it has none or another build built the
 * library ([Scenario.prebuiltImports]).
 * It generates each set with the other in its lookup universe, so that both resolve against the universe that the
 * registry builds. In that universe, a library type may refer to a type of the source set.
 */
internal fun generatedSets(scenario: Scenario): List<CodegenOutput> {
    val sources = scenario.schemas.map { NamedSchema(it.documentName, it.source) }
    val imports = scenario.importedSchemas.map { NamedSchema(it.documentName, it.source) }
    // The bootstrap is in the lookup universe of both sets, and no build generates it.
    val bootstrap = scenario.bootstrapSchemas
    return buildList {
        add(
            Codegen.generate(
                sources, bootstrap + imports, scenario.configs,
                scenario.dependencyDescriptors.keys, scenario.dependencyDescriptorDocs,
            ),
        )
        if (imports.isNotEmpty() && !scenario.prebuiltImports) add(Codegen.generate(imports, bootstrap + sources))
    }
}
