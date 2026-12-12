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

plugins {
    id("gradlebuild.internal.kotlin")
    id("gradlebuild.xdl-stable-contract-consumer")
}

description = "The server extension of the XDL language server for Gradle builds, which the server finds with ServiceLoader: the class-name completion of a ClassRef slot, and the class fields of the visual editor's model (prototype)"

dependencies {
    // The completion items of LSP4J, which `GradleServerExtension` marks.
    api(libs.lsp4j)
    api(libs.kotlinStdlib)
    // The extension point, `ServerExtension`, and the `ValueCompletion` that the server passes to it.
    api(libs.xdlLsp)
    // `SchemaIndex` and `SchemaDecls`, which find the declaration of a property and resolve a name in a schema.
    api(libs.xdlLspCore)
    // `ClassRefSlotsProvider`, which `ClassRefSlotsAdapter` implements to mark the class fields of the model.
    api(libs.xdlLspPlanner)
    // `ClassRefSlots`, which `ClassRefSlotsAdapter` returns.
    api(libs.xdlEditorCore)

    // The `JsonObject` of the marker in the data of a completion item, and the `Either` of its text edit.
    implementation(libs.gson)
    implementation(libs.lsp4jJsonrpc)
    // The `ClassRef` of the model, which `ClassRefSlotsAdapter` answers with.
    implementation(libs.xdlEditorModel)
    // `SchemaRegistry` with its scopes, and the resolved property and type that a completion position holds.
    implementation(libs.xdlEval)
    // The syntax tree of a schema, in which `ClassRefs` reads the type that a property is declared with.
    implementation(libs.xdlSchema)

    // `ExtensionFixture`, which drives the coordinator in process with `GradleServerExtension` or with
    // `PlannerServerExtension`.
    testImplementation(testFixtures(libs.xdlLsp))
    testImplementation(testLibs.kotestRunnerJunit5)
    testImplementation(testLibs.kotestAssertionsCore)
    testImplementation(enforcedPlatform(testLibs.junitBom)) {
        because("kotest asks for JUnit 5.13, above the version this build pins for its test fixtures")
    }
}
