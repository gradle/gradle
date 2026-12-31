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

package org.gradle.internal.problems.report.html

import kotlinx.serialization.json.Json
import org.gradle.problems.internal.report.model.JsReportDiagnostic
import org.gradle.problems.internal.report.model.JsReportSummary
import java.io.Writer


/**
 * Writes the data of a report as a JSON file, with the same model that the html report embeds:
 * `{"diagnostics": [...], "summary": {...}}`.
 *
 * This layout is internal and can change in any release.
 */
internal
class JsonReportWriter(private val writer: Writer) {

    private
    val json = Json

    private
    var hasDiagnostics = false

    fun beginReport() {
        writer.appendLine("""{"diagnostics":[""")
    }

    fun writeDiagnostic(diagnostic: JsReportDiagnostic) {
        if (hasDiagnostics) {
            writer.appendLine(",")
        }
        writer.append(diagnostic.toJson(json))
        hasDiagnostics = true
    }

    fun endReport(summary: JsReportSummary) {
        if (hasDiagnostics) {
            writer.appendLine()
        }
        writer.append("""],"summary":""")
        writer.append(summary.toJson(json))
        writer.appendLine("}")
    }

    fun close() {
        writer.close()
    }
}
