/*
 * Copyright 2020 the original author or authors.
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

package gradlebuild.jmh.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import javax.inject.Inject


@DisableCachingByDefault(because = "Not made cacheable, yet")
abstract class JmhHTMLReport : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val csv: RegularFileProperty

    @get:Classpath
    abstract val webJars: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val destination: DirectoryProperty

    @get:Inject
    abstract val archiveOperations: ArchiveOperations

    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @TaskAction
    fun render() {
        var first = true
        val benchmarks = mutableMapOf<String, MutableList<Pair<String, Int>>>().withDefault { mutableListOf() }
        csv.get().asFile.forEachLine { line ->
            if (first) {
                first = false
            } else {
                val tokens = line.replace("\"", "").split(",")

                val (benchmark, _, _, _, score) = tokens.subList(0, 5)
                val (_, _, accessor) = tokens.subList(5, tokens.size)
                val name = benchToScenarioName(benchmark)
                val benchmarksValue = benchmarks.getValue(name)
                benchmarksValue.add(Pair(accessor.replace("FileMetadataAccessor", ""), score.toDouble().toInt()))
                benchmarks[name] = benchmarksValue
            }
        }

        val outputCsv = destination.file("data.csv").get().asFile
        outputCsv.parentFile.mkdirs()
        val tested = mutableSetOf<String>()
        benchmarks.forEach { (_, values) ->
            values.forEach {
                tested.add(it.first)
            }
        }
        outputCsv.printWriter().use { writer ->
            writer.print("Scenario,${tested.joinToString(",")}\n")
            benchmarks.forEach { (benchmark, values) ->
                writer.print(benchmark)
                tested.forEach { test ->
                    writer.print(",${values.find { it.first == test }!!.second}")
                }
                writer.print("\n")
            }
        }

        val outputHtml = destination.file("index.html").get().asFile
        outputHtml.writeText(htmlFileContent)

        fileSystemOperations.copy {
            from(webJars.map { archiveOperations.zipTree(it) }) {
                include("**/d3.min.js")
                eachFile { path = name }
                includeEmptyDirs = false
            }
            into(destination)
        }
    }

    private
    fun benchToScenarioName(benchmark: String) = benchmark.substring(benchmark.lastIndexOf(".") + 1)

    private
    val htmlFileContent = """
        <!DOCTYPE html>
        <meta charset="utf-8">
        <style>
        #chart {
            font: 12px sans-serif;
        }
        </style>
        <svg id="chart"></svg>
        <script src="d3.min.js"></script>
        <script>
        d3.csv("data.csv").then(function (data) {
            const series = data.columns.slice(1);
            const margin = {top: 20, right: 20, bottom: 60, left: 60};
            const width = Math.max(640, data.length * 120);
            const height = 340;
            const bottom = height - margin.bottom;

            const x = d3.scaleBand(data.map(d => d.Scenario), [margin.left, width - margin.right]).padding(0.3);
            const xSeries = d3.scaleBand(series, [0, x.bandwidth()]);
            const y = d3.scaleLinear([0, d3.max(data, d => d3.max(series, s => +d[s]))], [bottom, margin.top]).nice();
            const color = d3.scaleOrdinal(series, d3.schemeCategory10);

            const svg = d3.select("#chart").attr("width", width).attr("height", height);

            svg.selectAll(".scenario")
                .data(data)
                .join("g")
                .attr("class", "scenario")
                .attr("transform", d => "translate(" + x(d.Scenario) + ",0)")
                .selectAll("rect")
                .data(d => series.map(s => ({name: s, score: +d[s]})))
                .join("rect")
                .attr("x", d => xSeries(d.name))
                .attr("y", d => y(d.score))
                .attr("width", xSeries.bandwidth())
                .attr("height", d => bottom - y(d.score))
                .attr("fill", d => color(d.name))
                .append("title")
                .text(d => d.name + ": " + d3.format(",")(d.score) + " ops/s");

            svg.append("g").attr("transform", "translate(0," + bottom + ")").call(d3.axisBottom(x));
            svg.append("g").attr("transform", "translate(" + margin.left + ",0)").call(d3.axisLeft(y).tickFormat(d3.format("~s")));
            svg.append("text").attr("x", margin.left + 8).attr("y", margin.top).text("ops/s");

            let legendX = margin.left;
            series.forEach(s => {
                const item = svg.append("g").attr("transform", "translate(" + legendX + "," + (height - 20) + ")");
                item.append("rect").attr("width", 10).attr("height", 10).attr("fill", color(s));
                item.append("text").attr("x", 15).attr("y", 9).text(s);
                legendX += item.node().getBBox().width + 20;
            });
        });
        </script>
    """.trimIndent()
}
