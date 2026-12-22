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

package org.gradle.internal.reflect.validation

import org.gradle.api.problems.internal.ProblemInternal
import org.gradle.internal.reflect.DefaultTypeValidationContext
import org.gradle.util.TestUtil
import spock.lang.Issue
import spock.lang.Specification

import static org.gradle.internal.reflect.validation.TypeValidationProblemRenderer.renderMinimalInformationAbout
import static org.gradle.util.internal.TextUtil.normaliseLineSeparators

@Issue("https://github.com/gradle/gradle/issues/39461")
class TypeValidationProblemRendererTest extends Specification {

    def "keeps the case of a solution"() {
        given:
        def problem = problemWithSolutions("gradlew help --task test")

        expect:
        render(problem) == """A test problem.

Possible solution: gradlew help --task test."""
    }

    def "keeps the case of each solution"() {
        given:
        def problem = problemWithSolutions("gradlew help --task test", "Remove the annotation")

        expect:
        render(problem) == """A test problem.

Possible solutions:
  1. gradlew help --task test.
  2. Remove the annotation."""
    }

    def "keeps the case of the details"() {
        given:
        def problem = problemWithDetails("gradlew help --task test is not allowed")

        expect:
        render(problem) == """A test problem.

Reason: gradlew help --task test is not allowed."""
    }

    private static ProblemInternal problemWithDetails(String details) {
        def problems = TestUtil.problemsService()
        def context = DefaultTypeValidationContext.withoutRootType(false, problems)
        context.visitTypeError { TypeAwareProblemBuilder problem ->
            problem.id(problem.gradleGroup.pluginValidation.problemId("Test problem")).contextualLabel("A test problem").details(details)
        }
        return context.errors.first()
    }

    private static ProblemInternal problemWithSolutions(String... solutions) {
        def problems = TestUtil.problemsService()
        def context = DefaultTypeValidationContext.withoutRootType(false, problems)
        context.visitTypeError { TypeAwareProblemBuilder problem ->
            problem.id(problem.gradleGroup.pluginValidation.problemId("Test problem")).contextualLabel("A test problem")
            solutions.each { problem.solution(it) }
        }
        return context.errors.first()
    }

    private static String render(ProblemInternal problem) {
        normaliseLineSeparators(renderMinimalInformationAbout(problem, false))
    }
}
