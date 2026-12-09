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
import org.gradle.internal.problems.failure.FailurePrinter
import org.gradle.internal.problems.failure.FailurePrinterListener
import org.gradle.internal.problems.failure.StackTraceRelevance


/**
 * A run of consecutive stack trace lines that are either all internal or all user code.
 */
data class StackTracePart(
    val isInternal: Boolean,
    val text: String
)


/**
 * The printed stack trace of this failure, split into parts of internal and user code frames.
 */
fun Failure.partitionedStackTrace(): List<StackTracePart> {
    val stringBuilder = StringBuilder()
    val listener = PartitioningFailurePrinterListener(stringBuilder)
    FailurePrinter.print(stringBuilder, this, listener)
    return listener.parts
}


private
class PartitioningFailurePrinterListener(
    private val buffer: StringBuilder
) : FailurePrinterListener {

    private
    var lastIsInternal: Boolean? = null

    val parts = mutableListOf<StackTracePart>()

    override fun beforeFrames() {
        cutPart(false)
    }

    override fun beforeFrame(element: StackTraceElement, relevance: StackTraceRelevance) {
        val lastIsInternal = lastIsInternal
        val curIsInternal = !relevance.isUserCode()
        if (lastIsInternal != null && lastIsInternal != curIsInternal) {
            cutPart(lastIsInternal)
        }
        this.lastIsInternal = curIsInternal
    }

    override fun afterFrames() {
        val lastIsInternal = lastIsInternal ?: return
        cutPart(lastIsInternal)
        this.lastIsInternal = null
    }

    private
    fun cutPart(isInternal: Boolean) {
        val text = drainBuffer()
        parts += StackTracePart(isInternal, text)
    }

    private
    fun drainBuffer(): String = buffer.toString().also { buffer.setLength(0) }
}
