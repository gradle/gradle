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

import gradlebuild.xdl.xdlStableContractConsumerVariant
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/**
 * Exposes the classes and the Kotlin and Java sources of every source set of an XDL project to the coverage check of
 * `@StableContract`, which `gradlebuild.xdl-stable-contract-coverage` registers. A project whose code references a class
 * of the XDL toolkit applies it, and so does a project whose classes in a package `xdl.*` another consumer references.
 *
 * The variant is one directory, which holds `<source set>/classes` and `<source set>/sources` for each source set. The
 * check reads the source set of each file from its path: a source set named `main` is main code, and any other is test
 * code (`docs/specs/stable-contract.md` of the XDL repository, §3.2). The directory is a copy, and not the directories of
 * each source set as artifacts of their own, since a resolved artifact names no source set.
 */

plugins {
    java
}

val consumerFilesDir = layout.buildDirectory.dir("xdl-stable-contract/consumer")

val consumerFiles = tasks.register<Sync>("xdlStableContractConsumerFiles") {
    description = "Collects the classes and the sources of each source set for the coverage check of @StableContract"
    into(consumerFilesDir)
}

// Each source set configures the task when it is added, so that one that a plugin applied later adds is collected too.
sourceSets.configureEach {
    val sourceSet = this
    consumerFiles {
        into("${sourceSet.name}/classes") {
            from(sourceSet.output.classesDirs)
        }
        into("${sourceSet.name}/sources") {
            from(sourceSet.java.sourceDirectories)
            include("**/*.java", "**/*.kt")
            // The Kotlin source directories of a source set include its Java source directories, and either spec may
            // copy them first.
            duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        }
    }
}

plugins.withId("org.jetbrains.kotlin.jvm") {
    the<KotlinJvmProjectExtension>().sourceSets.configureEach {
        val kotlinSourceSet = this
        consumerFiles {
            into("${kotlinSourceSet.name}/sources") {
                from(kotlinSourceSet.kotlin.sourceDirectories)
                include("**/*.java", "**/*.kt")
                duplicatesStrategy = DuplicatesStrategy.EXCLUDE
            }
        }
    }
}

configurations.consumable("xdlStableContractConsumerElements") {
    description = "The classes and the sources of each source set, for the coverage check of @StableContract"
    attributes { xdlStableContractConsumerVariant(objects) }
    outgoing.artifact(consumerFilesDir) {
        builtBy(consumerFiles)
    }
}
