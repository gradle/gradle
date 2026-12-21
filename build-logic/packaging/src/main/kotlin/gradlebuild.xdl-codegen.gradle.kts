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

import gradlebuild.configureAsRuntimeJarClasspath
import gradlebuild.xdl.GenerateXdlSources

/**
 * Generates the Java facades and carriers of an XDL ecosystem module and packs its schemas, without
 * applying `xdl-gradle-plugin`: build-logic stays free of any XDL dependency, so the plugin can be a
 * project of this build. The `xdlCodegen` task runs the generator from the `xdlCodegenGenerator`
 * configuration (the project `:xdl-plugins`) in a worker; see [GenerateXdlSources].
 *
 * The wiring is the plugin's own on a Java project (`XdlGradlePlugin.wireJavaProject`): the task
 * reads `src/main/xdl/` and writes `build/generated/xdl/`, whose `java` and `resources`
 * subdirectories join the `main` source set; the runtime classpath gives the imported schemas;
 * the Gradle API is added to `compileOnly`, here `:core-api` where the plugin adds `gradleApi()`;
 * and `compileJava` and `javadoc` default to UTF-8, the charset of the generated files. The task
 * name and the output layout are what `publishGeneratedXdlSources` and
 * `excludeGeneratedXdlSourcesFromChecks` rely on.
 */

plugins {
    java
}

val xdlCodegenGenerator = configurations.dependencyScope("xdlCodegenGenerator")
val xdlCodegenGeneratorClasspath = configurations.resolvable("xdlCodegenGeneratorClasspath") {
    extendsFrom(xdlCodegenGenerator)
    configureAsRuntimeJarClasspath(objects)
}

dependencies {
    // The generator's entry point reads no Gradle class, so the worker gets the plugin, the runtime and
    // the API of the integration with the XDL toolkit and the Kotlin standard library they bring, and no
    // other project of this build: those would rerun the task on every change to them.
    xdlCodegenGenerator(project(":xdl-plugins")) {
        exclude(group = "org.gradle")
    }
    xdlCodegenGenerator(project(":xdl-runtime")) {
        exclude(group = "org.gradle")
    }
    xdlCodegenGenerator(project(":xdl-api")) {
        isTransitive = false
    }
    // The generated facades and carriers reference org.gradle.api.provider.Provider, ProviderFactory,
    // Plugin and Settings, and the hand-written model types of the schema libraries use the same
    // public API (e.g. DirectoryProperty). `xdl-gradle-plugin` adds gradleApi() to every Java project
    // it is applied to; the schema libraries have no other source of these types.
    "compileOnly"(project(":core-api"))
}

val xdlCodegen = tasks.register<GenerateXdlSources>("xdlCodegen") {
    description = "Generates Java facade interfaces from xdl schemas"
    group = "build"
    schemasDir = layout.projectDirectory.dir("src/main/xdl")
    outputDir = layout.buildDirectory.dir("generated/xdl")
    generatorClasspath.from(xdlCodegenGeneratorClasspath)
    dependencyClasspath.from(configurations.runtimeClasspath)
}

sourceSets.main {
    java.srcDir(xdlCodegen.flatMap { it.outputDir.dir("java") })
    resources.srcDir(xdlCodegen.flatMap { it.outputDir.dir("resources") })
}

// An unset encoding is the platform's, US-ASCII in a POSIX locale: javac then reports each `—` or `…`
// of a generated doc comment as an unmappable character, and javadoc fails on it.
// A plain set, not a default only as the plugin does: `options.encoding` changes type between the Gradle
// that runs this build and the one it builds, so it cannot be read. A build script's own setting runs
// later and still wins.
tasks.compileJava {
    options.encoding = Charsets.UTF_8.name()
}
tasks.javadoc {
    options.encoding = Charsets.UTF_8.name()
}
