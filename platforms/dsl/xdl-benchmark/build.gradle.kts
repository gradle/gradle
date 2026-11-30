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

// Deliberate: the scenarios and their facades are in `src/main/`, and not in `src/jmh/` with the benchmarks. The
// specs of `src/test/` check the scenarios, and `src/jmh/` is not on the classpath of the test source set.
plugins {
    id("gradlebuild.internal.kotlin")
    id("gradlebuild.jmh")
    id("gradlebuild.xdl-stable-contract-consumer")
}

description = "The JMH benchmarks of the dispatch of reactions of the XDL (.gradle.xdl) scripting language, with their scenarios and a profiling program (prototype)"

dependencies {
    // `ProviderFactory`, which the `from` of a facade takes.
    api(projects.coreApi)
    // The types of the facades, of the reactions and of their carriers.
    api(projects.xdlApi)
    // The dispatch that the benchmarks measure, `ReactionDispatcher` and `ReactionRegistry`, and the
    // `ReflectiveFacadeBinder` of a Gradle build.
    api(projects.xdlRuntime)

    // `DefaultProviderFactory`, with which `ReactionScenario.providers` builds one.
    implementation(projects.modelCore)

    implementation(libs.kotlinStdlib)
    // The parser of the configuration of a scenario.
    implementation(libs.xdlData)
    // The registry and the evaluation of a scenario, and the `QName` that a binder takes.
    implementation(libs.xdlEval)
    // `SourceMap`, which the evaluation of a scenario takes with its configuration.
    implementation(libs.xdlText)

    testImplementation(testLibs.kotestRunnerJunit5)
    testImplementation(testLibs.kotestAssertionsCore)
    testImplementation(enforcedPlatform(testLibs.junitBom)) {
        because("kotest asks for JUnit 5.13, above the version this build pins for its test fixtures")
    }
}
