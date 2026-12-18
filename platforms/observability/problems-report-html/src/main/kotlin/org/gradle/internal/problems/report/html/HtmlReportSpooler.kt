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

package org.gradle.internal.problems.report.html

import org.gradle.api.internal.file.temp.TemporaryFileProvider
import org.gradle.api.logging.Logger
import org.gradle.api.logging.Logging.getLogger
import org.gradle.internal.concurrent.ExecutorFactory
import org.gradle.internal.concurrent.ManagedExecutor
import org.gradle.internal.extensions.stdlib.capitalized
import org.gradle.internal.hash.Hashing
import org.gradle.internal.hash.HashingOutputStream
import org.gradle.problems.internal.report.HtmlReportWriter
import org.gradle.problems.internal.report.model.JsReportDiagnostic
import org.gradle.problems.internal.report.model.JsReportSummary
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract


private
val logger: Logger = getLogger(HtmlReportSpooler::class.java)


/**
 * The files of a written report: the html report, and the JSON file with the same data.
 */
data class ReportFiles(val html: File, val json: File) {
    val formats: Map<String, File>
        get() = mapOf("html" to html, "json" to json)
}


/**
 * Writes diagnostics to an HTML report, and to a JSON file with the same data.
 *
 * Diagnostics are written to temporary spool files on a background thread as they arrive.
 * [writeReportFileTo] completes the files and moves them to their final location.
 * Nothing is written when no diagnostic arrives.
 */
class HtmlReportSpooler(
    private val executorFactory: ExecutorFactory,
    private val temporaryFileProvider: TemporaryFileProvider,
    private val reportContext: String,
    private val reportFileName: String,
    private val distinctReports: Boolean = true // true if every build should have its separate report, false if the previous report should be overwritten
) : Closeable {

    sealed class State {

        open fun onDiagnostic(problem: JsReportDiagnostic): State =
            illegalState()

        /**
         * Writes the report files to the given [outputDirectory] if and only if
         * there are diagnostics to report.
         *
         * @return a pair with the new [State] and the written [ReportFiles], which will be `null` when there are no diagnostics.
         */
        open fun commitReportTo(
            outputDirectory: File,
            summary: JsReportSummary
        ): Pair<State, ReportFiles?> =
            illegalState()

        open fun close(): State =
            illegalState()

        private
        fun illegalState(): Nothing =
            error("Operation is not valid in ${javaClass.simpleName} state.")

        class Idle(
            private val onFirstDiagnostic: (problem: JsReportDiagnostic) -> State
        ) : State() {

            /**
             * There's nothing to write, return null.
             */
            override fun commitReportTo(
                outputDirectory: File,
                summary: JsReportSummary
            ): Pair<State, ReportFiles?> =
                this to null

            override fun onDiagnostic(problem: JsReportDiagnostic): State =
                onFirstDiagnostic(problem)

            override fun close(): State =
                this
        }

        class Spooling(
            spoolFileProvider: TemporaryFileProvider,
            private val reportFileName: String,
            val executor: ManagedExecutor,
            private val distinctReports: Boolean
        ) : State() {

            private
            val spoolFile = spoolFileProvider.createTemporaryFile(reportFileName, ".html")

            private
            val hashingStream = HashingOutputStream(Hashing.md5(), spoolFile.outputStream().buffered())

            private
            val writer = HtmlReportWriter(hashingStream.writer())

            private
            val jsonSpoolFile = spoolFileProvider.createTemporaryFile(reportFileName, ".json")

            private
            val jsonWriter = JsonReportWriter(jsonSpoolFile.outputStream().buffered().writer())

            init {
                executor.submit {
                    writer.beginHtmlReport()
                    jsonWriter.beginReport()
                }
            }

            override fun onDiagnostic(problem: JsReportDiagnostic): State {
                executor.submit {
                    writer.writeDiagnostic(problem)
                    jsonWriter.writeDiagnostic(problem)
                }
                return this
            }

            override fun commitReportTo(
                outputDirectory: File,
                summary: JsReportSummary
            ): Pair<State, ReportFiles?> {

                val reportFiles = try {
                    executor
                        .submit(Callable {
                            closeHtmlReport(summary)
                            closeJsonReport(summary)
                            moveSpoolFilesTo(outputDirectory)
                        })
                        .get(30, TimeUnit.SECONDS)
                } finally {
                    executor.shutdownAndAwaitTermination()
                }
                return Closed to reportFiles
            }

            override fun close(): State {
                if (executor.isShutdown) {
                    writer.close()
                    jsonWriter.close()
                } else {
                    executor.submit {
                        writer.close()
                        jsonWriter.close()
                    }
                    executor.shutdown()
                }
                return Closed
            }

            private
            fun closeHtmlReport(summary: JsReportSummary) {
                writer.endHtmlReport(summary)
                writer.close()
            }

            private
            fun closeJsonReport(summary: JsReportSummary) {
                jsonWriter.endReport(summary)
                jsonWriter.close()
            }

            private
            fun ManagedExecutor.shutdownAndAwaitTermination() {
                shutdown()
                if (!awaitTermination(1, TimeUnit.SECONDS)) {
                    val unfinishedTasks = shutdownNow()
                    logger.warn(
                        "${reportFileName.capitalized()} is taking too long to write... "
                            + "The build might finish before the report has been completely written."
                    )
                    logger.info("Unfinished tasks: {}", unfinishedTasks)
                }
            }

            private
            fun moveSpoolFilesTo(outputDirectory: File): ReportFiles {
                val reportDir = getReportDirectory(outputDirectory)
                val reportFile = moveSpoolFileTo(spoolFile, reportDir, "$reportFileName.html")
                val jsonReportFile = moveSpoolFileTo(jsonSpoolFile, reportDir, "$reportFileName.json")
                return ReportFiles(reportFile, jsonReportFile)
            }

            private
            fun moveSpoolFileTo(spoolFile: File, reportDir: File, fileName: String): File {
                val reportFile = reportDir.resolve(fileName)
                if (distinctReports) {
                    if (!reportFile.exists()) {
                        moveFileToOutput(spoolFile, reportDir, reportFile)
                    }
                } else {
                    moveFileToOutput(spoolFile, reportDir, reportFile)
                }
                return reportFile
            }

            private fun getReportDirectory(outputDirectory: File) =
                if (distinctReports)
                    outputDirectory.resolve(reportHash())
                else
                    outputDirectory

            private
            fun moveFileToOutput(spoolFile: File, reportDir: File, reportFile: File) {
                if (!reportDir.exists()) {
                    require(reportDir.mkdirs()) {
                        "Could not create $reportFileName directory '$reportDir'"
                    }
                }
                Files.move(spoolFile.toPath(), reportFile.toPath(), REPLACE_EXISTING)
            }

            private
            fun reportHash() =
                hashingStream.hash().toCompactString()
        }

        object Closed : State() {
            override fun close(): State = this
        }
    }

    private
    val stateLock = Any()

    private
    var state: State = State.Idle { problem ->
        State.Spooling(
            temporaryFileProvider,
            reportFileName,
            executorFactory.create("${reportContext.capitalized()} writer", 1),
            distinctReports
        ).onDiagnostic(problem)
    }

    fun onDiagnostic(diagnostic: JsReportDiagnostic) {
        modifyState {
            onDiagnostic(diagnostic)
        }
    }

    /**
     * Writes the report files to [outputDirectory].
     *
     * The html file is laid out in such a way as to allow extracting the pure JSON model,
     * see [HtmlReportWriter].
     *
     * When there is nothing to report and every build overwrites the previous report, a JSON file
     * left by an earlier build is deleted.
     *
     * @return the written report files, or `null` when there were no diagnostics to report.
     */
    fun writeReportFileTo(outputDirectory: File, summary: JsReportSummary): ReportFiles? {
        var reportFiles: ReportFiles?
        modifyState {
            val (newState, outputFiles) = commitReportTo(outputDirectory, summary)
            reportFiles = outputFiles
            newState
        }
        if (reportFiles == null && !distinctReports) {
            Files.deleteIfExists(outputDirectory.resolve("$reportFileName.json").toPath())
        }
        return reportFiles
    }

    override fun close() {
        modifyState {
            close()
        }
    }

    @OptIn(ExperimentalContracts::class)
    private
    inline fun modifyState(f: State.() -> State) {
        contract {
            callsInPlace(f, kotlin.contracts.InvocationKind.EXACTLY_ONCE)
        }
        synchronized(stateLock) {
            state = state.f()
        }
    }
}
