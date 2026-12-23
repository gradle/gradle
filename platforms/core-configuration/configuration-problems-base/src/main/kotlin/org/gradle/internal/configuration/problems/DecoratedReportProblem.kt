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

package org.gradle.internal.configuration.problems

import org.gradle.internal.problems.failure.Failure
import org.gradle.internal.problems.report.html.StackTracePart
import org.gradle.internal.problems.report.html.firstUserCodeFrame
import org.gradle.internal.problems.report.html.partitionedStackTrace


data class DecoratedReportProblem(
    val trace: PropertyTrace,
    val message: StructuredMessage,
    val failure: DecoratedFailure?,
    val docLink: String?,
    val kind: DiagnosticKind
)


data class DecoratedFailure(
    val summary: StructuredMessage?,
    val parts: List<StackTracePart>?
) {
    companion object {
        val MARKER = DecoratedFailure(null, null)
    }
}


class FailureDecorator {

    fun decorate(failure: Failure): DecoratedFailure {
        return DecoratedFailure(
            failure.firstUserCodeFrame()?.let(::exceptionSummaryFrom),
            failure.partitionedStackTrace()
        )
    }

    private
    fun exceptionSummaryFrom(frame: StackTraceElement) = StructuredMessage.build {
        text("at ")
        reference(frame.toString())
    }
}
