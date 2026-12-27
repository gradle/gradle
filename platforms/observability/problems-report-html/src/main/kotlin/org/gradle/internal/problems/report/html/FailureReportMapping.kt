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

import org.gradle.internal.problems.failure.Failure
import org.gradle.internal.problems.failure.StackTraceRelevance
import org.gradle.problems.internal.report.model.JsError
import org.gradle.problems.internal.report.model.JsMessageFragment
import org.gradle.problems.internal.report.model.JsStackTracePart


/**
 * Maps a failure to the error model of the HTML report.
 *
 * The summary points at the first user code frame, and the stack trace is split into internal and user code parts.
 */
fun Failure.toJsError(): JsError = JsError(
    summary = firstUserCodeFrame()?.let { frame ->
        listOf(JsMessageFragment(text = "at "), JsMessageFragment(name = frame.toString()))
    },
    parts = partitionedStackTrace().map { part -> part.toJsStackTracePart() },
)


fun StackTracePart.toJsStackTracePart(): JsStackTracePart =
    if (isInternal) JsStackTracePart(internalText = text)
    else JsStackTracePart(text = text)


/**
 * The first stack frame of this failure that belongs to user code, or `null` if there is none.
 */
fun Failure.firstUserCodeFrame(): StackTraceElement? {
    stackTrace.forEachIndexed { index, element ->
        if (getStackTraceRelevance(index).isUserCode()) {
            return element
        }
    }
    return null
}


internal
fun StackTraceRelevance.isUserCode() = this == StackTraceRelevance.USER_CODE
