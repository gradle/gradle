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

import org.gradle.internal.problems.failure.DefaultFailureFactory
import org.gradle.internal.problems.failure.Failure
import spock.lang.Specification

class FailureReportMappingTest extends Specification {

    def failureFactory = DefaultFailureFactory.withDefaultClassifier()

    def "summary points at the first user code frame"() {
        given:
        def failure = failureFor(
            new StackTraceElement("org.gradle.internal.Foo", "run", "Foo.java", 10),
            new StackTraceElement("Build_gradle", "run", "build.gradle", 7),
            new StackTraceElement("org.gradle.internal.Bar", "run", "Bar.java", 20)
        )

        when:
        def error = FailureReportMappingKt.toJsError(failure)

        then:
        error.summary*.text == ["at ", null]
        error.summary*.name == [null, "Build_gradle.run(build.gradle:7)"]
    }

    def "summary is absent when no frame is user code"() {
        given:
        def failure = failureFor(new StackTraceElement("org.gradle.internal.Foo", "run", "Foo.java", 10))

        expect:
        FailureReportMappingKt.toJsError(failure).summary == null
    }

    def "stack trace is split into internal and user code parts"() {
        given:
        def failure = failureFor(
            new StackTraceElement("org.gradle.internal.Foo", "run", "Foo.java", 10),
            new StackTraceElement("Build_gradle", "run", "build.gradle", 7),
            new StackTraceElement("org.gradle.internal.Bar", "run", "Bar.java", 20)
        )

        when:
        def parts = StackTracePartKt.partitionedStackTrace(failure)

        then:
        parts*.internal == [false, true, false, true]
        parts[0].text.startsWith("java.lang.RuntimeException: boom")
        parts[1].text.contains("org.gradle.internal.Foo.run(Foo.java:10)")
        parts[2].text.contains("Build_gradle.run(build.gradle:7)")
        parts[3].text.contains("org.gradle.internal.Bar.run(Bar.java:20)")
    }

    private Failure failureFor(StackTraceElement... stack) {
        def throwable = new RuntimeException("boom")
        throwable.stackTrace = stack
        failureFactory.create(throwable)
    }
}
