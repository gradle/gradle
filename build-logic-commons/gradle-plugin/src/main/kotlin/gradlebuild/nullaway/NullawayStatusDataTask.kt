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

package gradlebuild.nullaway

import com.google.gson.GsonBuilder
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault


/**
 * Writes the NullAway status of this project for [NullawayStatusReportTask] to aggregate.
 */
@DisableCachingByDefault(because = "Not worth caching")
internal abstract class NullawayStatusDataTask : DefaultTask() {
    /** The build tree path of this project, which identifies it in the aggregated report. */
    @get:Input
    abstract val projectPath: Property<String>

    /**
     * The directory of this project relative to the settings directory, with `/` as separator.
     * The report derives the architecture module of the project from it.
     */
    @get:Input
    abstract val projectDir: Property<String>

    /** Whether NullAway checks the main source set of this project. */
    @get:Input
    abstract val nullawayEnabled: Property<Boolean>

    /**
     * Build tree paths of the projects of this build that are on the compile classpath of the main source set,
     * directly or transitively, and carry the NullAway attribute.
     * The report follows these edges to compute which projects block which.
     */
    @get:Input
    abstract val compileDependencies: ListProperty<String>

    /** The JSON file to write [NullawayProjectData] to. */
    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    init {
        description = "Collects the NullAway status of this project. Run `:nullawayStatus` in the root project to get the report for all projects."
    }

    @TaskAction
    fun action() {
        val data = NullawayProjectData(
            path = projectPath.get(),
            projectDir = projectDir.get(),
            nullawayEnabled = nullawayEnabled.get(),
            compileDependencies = compileDependencies.get(),
        )
        outputFile.get().asFile.writeText(gson.toJson(data))
    }
}


private val gson = GsonBuilder().setPrettyPrinting().create()
