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

package org.gradle.api.internal.tasks.testing.report.generic;

import org.gradle.api.internal.DocumentationRegistry;
import org.gradle.api.problems.Problem;
import org.gradle.api.problems.ProblemId;
import org.gradle.api.problems.Problems;
import org.jspecify.annotations.NullMarked;

import java.util.List;

/**
 * Reports user errors of custom test report entries as problems.
 */
@NullMarked
public enum CustomEntryProblems {
    INVALID_ENTRY_NAME("Invalid custom test report entry name"),
    DUPLICATE_ENTRY_NAME("Duplicate custom test report entry name"),
    REGISTRATION_FAILED("Custom test report entry cannot be registered"),
    CUSTOM_TEST_REPORTER("Custom test report entries cannot be used with a custom TestReporter"),
    RENDERING_FAILED("Custom test report entry cannot be rendered");

    private static final String DOCUMENTATION = new DocumentationRegistry().getDocumentationFor(
        "test_reporting_api",
        "sec:custom_test_report_entries"
    );

    private final String problemName;

    CustomEntryProblems(String problemName) {
        this.problemName = problemName;
    }

    /**
     * Reports a problem for the given exception, labeled with the given message, and throws the exception.
     * Callers should still use {@code throw} on the result, so the control flow is visible at the call site.
     */
    public static RuntimeException createFailure(
        Problems problems,
        Exception exception,
        CustomEntryProblems problem,
        String contextualLabel,
        List<String> solutions
    ) {
        return problems.getReporter().throwing(exception, createProblem(problems, problem, contextualLabel, solutions));
    }

    /**
     * Creates a problem without reporting it.
     */
    public static Problem createProblem(
        Problems problems,
        CustomEntryProblems problem,
        String contextualLabel,
        List<String> solutions
    ) {
        ProblemId id = problems.getGroups().getVerification().getTesting().problemId(problem.problemName);
        return problems.getReporter().create(id, spec -> {
            spec.contextualLabel(contextualLabel).documentedAt(DOCUMENTATION);
            for (String solution : solutions) {
                spec.solution(solution);
            }
        });
    }
}
