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

package org.gradle.problems.internal.services

import org.gradle.api.problems.AdditionalData
import org.gradle.api.problems.ProblemGroup
import org.gradle.api.problems.ProblemId
import org.gradle.api.problems.Severity
import org.gradle.api.problems.internal.DefaultDeprecationData
import org.gradle.api.problems.internal.DefaultProblem
import org.gradle.api.problems.internal.DefaultProblemDefinition
import org.gradle.api.problems.internal.DeprecationData
import org.gradle.api.problems.internal.ProblemInternal
import org.gradle.internal.deprecation.Documentation
import spock.lang.Specification

class ProblemCounterTest extends Specification {

    def "counts nothing before it is started"() {
        given:
        def counter = new ProblemCounter(false)

        when:
        counter.count(problem(Severity.ERROR))
        counter.count(problem(Severity.WARNING))

        then:
        counter.failures == 0
        counter.warnings == 0
    }

    def "counts a problem with severity #severity as a #expected"() {
        given:
        def counter = new ProblemCounter(false)
        counter.start()

        when:
        counter.count(problem(severity))

        then:
        [failures: counter.failures, warnings: counter.warnings] == counts

        where:
        severity         | expected  | counts
        Severity.ERROR   | "failure" | [failures: 1, warnings: 0]
        Severity.WARNING | "warning" | [failures: 0, warnings: 1]
    }

    def "counts a deprecation as a #expected when deprecations #description"() {
        given:
        def counter = new ProblemCounter(deprecationsFailBuild)
        counter.start()

        when:
        counter.count(problem(Severity.WARNING, new DefaultDeprecationData(DeprecationData.Type.USER_CODE_DIRECT)))

        then:
        [failures: counter.failures, warnings: counter.warnings] == counts

        where:
        deprecationsFailBuild | description              | expected  | counts
        false                 | "do not fail the build"  | "warning" | [failures: 0, warnings: 1]
        true                  | "fail the build"         | "failure" | [failures: 1, warnings: 0]
    }

    def "counts a problem that is not a deprecation by its severity when deprecations fail the build"() {
        given:
        def counter = new ProblemCounter(true)
        counter.start()

        when:
        counter.count(problem(Severity.WARNING))

        then:
        counter.failures == 0
        counter.warnings == 1
    }

    def "adds up the problems it counts"() {
        given:
        def counter = new ProblemCounter(false)
        counter.start()

        when:
        2.times { counter.count(problem(Severity.ERROR)) }
        3.times { counter.count(problem(Severity.WARNING)) }

        then:
        counter.failures == 2
        counter.warnings == 3
    }

    static ProblemInternal problem(Severity severity, AdditionalData additionalData = null) {
        new DefaultProblem(
            new DefaultProblemDefinition(
                ProblemId.create("name", "Display name", ProblemGroup.create("group", "Group")),
                severity,
                Documentation.userManual("id")
            ),
            null,
            [],
            [],
            [],
            "details",
            null,
            additionalData,
            false
        )
    }
}
