/*
 * Copyright 2024 the original author or authors.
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
    id("dev.detekt")
}

detekt {
    // enable all default rules
    buildUponDefaultConfig = true

    // customize some of the rules, until we can fix the offending cases
    config.convention(project.isolated.rootProject.projectDirectory.file("gradle/detekt.yml"))

    // also check the project build file
    source.from(project.buildFile)
}

// kotlin-analysis-api brings in vulnerable versions of these
versionCatalogs.find("buildLibs").ifPresent { buildLibs ->
    dependencies {
        constraints {
            "detekt"(buildLibs.findLibrary("guava").get())
            "detekt"(buildLibs.findLibrary("opentelemetryApi").get())
        }
    }
}

// org.lz4:lz4-java is abandoned and has unfixed CVEs; at.yawk.lz4 is its maintained drop-in fork
versionCatalogs.find("testLibs").flatMap { it.findLibrary("lz4") }.ifPresent { lz4 ->
    val lz4Fork = lz4.get()
    configurations.named("detekt") {
        resolutionStrategy.dependencySubstitution {
            substitute(module("org.lz4:lz4-java"))
                .using(module("${lz4Fork.group}:${lz4Fork.name}:${lz4Fork.versionConstraint.requiredVersion}"))
        }
    }
}

pluginManager.withPlugin("gradlebuild.code-quality") {
    tasks {
        named("codeQuality") {
            dependsOn(detekt)
        }
    }
}

