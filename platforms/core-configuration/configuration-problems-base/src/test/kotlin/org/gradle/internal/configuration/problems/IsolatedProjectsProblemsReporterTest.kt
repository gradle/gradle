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

package org.gradle.internal.configuration.problems

import org.gradle.api.Action
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread


class IsolatedProjectsProblemsReporterTest {

    private val recorded = mutableListOf<PropertyProblem>()

    private val reporter = DefaultIsolatedProjectsProblemsReporter(StubProblemFactory, recordingListener(recorded))

    @Test
    fun `report forwards the built problem to the listener`() {
        val problem = newProblem("boom")

        reporter.report { problem }

        assertEquals(1, recorded.size)
        assertSame(problem, recorded.single())
    }

    @Test
    fun `report is suppressed inside an ignoring scope and the problem construction is avoided`() {
        var problemBuilt = false
        reporter.runIgnoringProblemsOnCurrentThread {
            reporter.report {
                problemBuilt = true
                newProblem("ignored")
            }
        }

        assertEquals(emptyList<PropertyProblem>(), recorded)
        assertFalse(problemBuilt, "problem should not be constructed when ignoring")
    }

    @Test
    fun `report works again after the ignoring scope exits`() {
        reporter.runIgnoringProblemsOnCurrentThread {
            reporter.report { newProblem("ignored") }
        }
        val after = newProblem("after")
        reporter.report { after }

        assertEquals(listOf(after), recorded)
    }

    @Test
    fun `nested ignoring scopes still suppress until the outermost exits`() {
        reporter.runIgnoringProblemsOnCurrentThread {
            reporter.runIgnoringProblemsOnCurrentThread {
                reporter.report { newProblem("inner") }
            }
            // still inside outer scope
            reporter.report { newProblem("outer") }
        }
        val after = newProblem("after")
        reporter.report { after }

        assertEquals(listOf(after), recorded)
    }

    @Test
    fun `report works again after an ignoring scope exits via exception`() {
        assertThrows(RuntimeException::class.java) {
            reporter.runIgnoringProblemsOnCurrentThread {
                throw RuntimeException("boom")
            }
        }

        val after = newProblem("after")
        reporter.report { after }

        assertEquals(listOf(after), recorded)
    }

    @Test
    fun `ignoring on one thread does not affect other threads`() {
        val threadCount = 3
        val latch = CountDownLatch(threadCount)
        val results = Collections.synchronizedList(mutableListOf<PropertyProblem>())
        val sharedReporter = DefaultIsolatedProjectsProblemsReporter(StubProblemFactory, recordingListener(results))

        val ignoringThread = thread {
            sharedReporter.runIgnoringProblemsOnCurrentThread {
                latch.countDown()
                latch.await()
                sharedReporter.report { newProblem("ignored") }
            }
        }
        val reportingThreads = (1..2).map {
            thread {
                latch.countDown()
                latch.await()
                sharedReporter.report { newProblem("from-thread-$it") }
            }
        }

        (reportingThreads + ignoringThread).forEach(Thread::join)

        assertEquals(2, results.size)
    }

    private fun recordingListener(into: MutableList<PropertyProblem>): IsolatedProjectsProblemsListener =
        object : IsolatedProjectsProblemsListener {
            override fun onIsolatedProjectsProblem(problem: PropertyProblem) {
                into += problem
            }
        }

    private fun newProblem(message: String): PropertyProblem =
        PropertyProblem(
            PropertyTrace.Unknown,
            "Problem",
            StructuredMessage.Builder().text(message).build()
        )

    private object StubProblemFactory : ProblemFactory {
        override fun locationForCaller(consumer: String?): PropertyTrace = PropertyTrace.Unknown

        override fun problem(
            name: String,
            message: StructuredMessage,
            exception: Throwable?,
            documentationSection: DocumentationSection?,
            getStackTrace: Boolean
        ): PropertyProblem = PropertyProblem(PropertyTrace.Unknown, name, message, exception, null, documentationSection)

        override fun problem(name: String, consumer: String?, message: Action<StructuredMessage.Builder>): ProblemFactory.Builder =
            throw UnsupportedOperationException("not used in tests")
    }
}
