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

import com.google.gson.Gson
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.options.Option
import java.io.File

/**
 * Aggregates the NullAway status of all projects into a CSV report and prints a summary with a link to it.
 * With [selectedProject] set, prints the status of that project instead of the summary. The CSV report still covers all projects.
 */
@UntrackedTask(because = "Prints the report to the console, so it must run every time")
internal abstract class NullawayStatusReportTask : DefaultTask() {

    /**
     * The JSON files produced by [NullawayStatusDataTask], one per project.
     *
     * The files are all named the same and live in per-project build directories, so only their contents matter.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val projectData: ConfigurableFileCollection

    /**
     * The path of the project to print the status of, instead of the summary for all projects. Set by `--project`.
     */
    @get:Input
    @get:Optional
    @get:Option(option = "project", description = "Prints the NullAway status of the given project instead of the summary, e.g. `--project :core`.")
    abstract val selectedProject: Property<String>

    /** The CSV report file, written on every run. */
    @get:OutputFile
    abstract val csvReportFile: RegularFileProperty

    enum class Status {
        ENABLED, READY, BLOCKED
    }

    data class Row(val module: String, val project: String, val status: Status, val blocks: Int, val blockedBy: Int)

    @TaskAction
    fun action() {
        val projects = readProjects()
        // Projects with NullAway disabled that are reachable through compile dependencies, transitively.
        val blockers = projects.mapValues { (_, project) -> transitiveBlockers(project, projects) }
        val rows = computeRows(projects, blockers)

        // Write the full report first, so it is available even if the selected project is not found.
        val reportFile = csvReportFile.get().asFile
        reportFile.bufferedWriter().use { output ->
            writeAsCsv(rows, output)
        }

        when (val selected = selectedProject.orNull) {
            null -> printSummary(rows)
            else -> printProjectStatus(selected, rows, blockers)
        }

        println("Full report: ${reportFile.toURI()}")
    }

    private fun readProjects(): Map<String, NullawayProjectData> {
        val gson = Gson()
        val projects = mutableMapOf<String, NullawayProjectData>()
        projectData.files.forEach { file ->
            val data = readProjectData(gson, file)
            if (projects.put(data.path, data) != null) {
                throw GradleException("NullAway status data of ${data.path} is reported more than once.")
            }
        }
        if (projects.isEmpty()) {
            throw GradleException("No NullAway status data was collected.")
        }

        // Every project that carries the NullAway attribute applies the plugin producing the data, so it must be there.
        val missing = projects.values.flatMapTo(mutableSetOf()) { it.compileDependencies } - projects.keys
        if (missing.isNotEmpty()) {
            throw GradleException("NullAway status data is missing for projects: ${missing.sorted().joinToString(", ")}")
        }
        return projects
    }

    private fun readProjectData(gson: Gson, file: File): NullawayProjectData = file.reader().use { gson.fromJson(it, NullawayProjectData::class.java) }

    private fun computeRows(projects: Map<String, NullawayProjectData>, blockers: Map<String, Set<String>>): List<Row> {
        val blockedCount = mutableMapOf<String, Int>()
        // How many times we see each project in the list of blockers.
        blockers.values.forEach { projectBlockers ->
            projectBlockers.forEach { blockedCount.merge(it, 1, Int::plus) }
        }

        return projects.values.map { project ->
            val projectBlockers = blockers.getValue(project.path)
            Row(
                module = moduleOf(project.projectDir),
                project = project.path,
                status = when {
                    project.nullawayEnabled -> Status.ENABLED
                    projectBlockers.isEmpty() -> Status.READY
                    else -> Status.BLOCKED
                },
                blocks = blockedCount[project.path] ?: 0,
                blockedBy = projectBlockers.size,
            )
        }.sortedWith(compareBy(Row::module, Row::project))
    }

    private fun transitiveBlockers(project: NullawayProjectData, projects: Map<String, NullawayProjectData>): Set<String> {
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque(project.compileDependencies)
        while (queue.isNotEmpty()) {
            val dependency = queue.removeFirst()
            if (dependency != project.path && visited.add(dependency)) {
                queue.addAll(projects.getValue(dependency).compileDependencies)
            }
        }
        return visited.filterTo(mutableSetOf()) { !projects.getValue(it).nullawayEnabled }
    }

    /**
     * Derives the architecture module from the project directory: `platforms/<module>/<project>`.
     * Projects outside `platforms` use their top-level directory instead.
     */
    private fun moduleOf(projectDir: String): String {
        val segments = projectDir.split('/')
        return when {
            segments.size > 2 && segments[0] == "platforms" -> segments[1]
            segments[0] == "subprojects" -> "unassigned"
            else -> segments[0]
        }
    }

    private fun writeAsCsv(rows: List<Row>, output: Appendable) = output.run {
        appendLine("module,project,status,blocks,blockedBy")
        rows.forEach { appendLine("${it.module},${it.project},${it.status},${it.blocks},${it.blockedBy}") }
    }

    private fun printSummary(rows: List<Row>) {
        val byStatus = rows.groupBy { it.status }
        fun count(status: Status) = byStatus[status].orEmpty().size

        val delimiter = "=".repeat(72)
        println(delimiter)
        println("Collected NullAway status of ${rows.size} ${projectS(rows.size)}:")
        println("  ${Status.ENABLED}: ${count(Status.ENABLED)}")
        println("  ${Status.READY}: ${count(Status.READY)} (all compile dependencies have NullAway enabled)")
        println("  ${Status.BLOCKED}: ${count(Status.BLOCKED)} (waiting for dependencies)")

        val ready = byStatus[Status.READY].orEmpty()
        when {
            ready.isNotEmpty() -> {
                println()
                println("Projects ready to be worked on:")
                val moduleWidth = ready.maxOf { it.module.length }
                val projectWidth = ready.maxOf { it.project.length }
                ready.sortedWith(compareByDescending<Row> { it.blocks }.thenBy { it.module }.thenBy { it.project }).forEach {
                    println("  * ${it.module.padEnd(moduleWidth)}  ${it.project.padEnd(projectWidth)}  blocks ${it.blocks}")
                }
            }
            count(Status.ENABLED) == rows.size -> println("All projects have NullAway enabled.")
        }
        println(delimiter)
    }

    private fun printProjectStatus(selected: String, rows: List<Row>, blockers: Map<String, Set<String>>) {
        val path = if (selected.startsWith(":")) selected else ":$selected"
        val rowsByProject = rows.associateBy { it.project }
        val row = rowsByProject[path]
            ?: throw GradleException("No NullAway status was collected for project '$path'. Only Java library projects report it.")

        when (row.status) {
            Status.ENABLED -> println("NullAway is enabled in $path.")
            Status.READY -> println("NullAway is not enabled in $path, but all its compile dependencies have it enabled, so it is ready to be worked on.")
            Status.BLOCKED -> {
                val projectBlockers = blockers.getValue(path).map { rowsByProject.getValue(it) }
                println("NullAway is not enabled in $path. It is blocked by ${projectBlockers.size} ${projectS(projectBlockers.size)}:")
                val width = projectBlockers.maxOf { it.project.length }
                projectBlockers.sortedWith(compareBy<Row> { it.blockedBy }.thenBy { it.project }).forEach {
                    val status = if (it.status == Status.READY) "${Status.READY}" else "blocked by ${it.blockedBy}"
                    println("  * ${it.project.padEnd(width)}  $status")
                }
            }
        }

        if (row.blocks > 0) {
            println("It blocks ${row.blocks} ${projectS(row.blocks)}.")
        }
    }

    private fun projectS(num: Int) = if (num == 1) "project" else "projects"
}
