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

import com.google.common.collect.ImmutableList;
import org.gradle.api.GradleException;
import org.gradle.internal.exceptions.SolutionProvider;
import org.jspecify.annotations.NullMarked;

import java.util.List;

/**
 * Thrown when the HTML of a custom test report entry could break out of the entry.
 *
 * @see ContainmentCheckingAppendable
 */
@NullMarked
public final class TestReportEntryContainmentException extends GradleException implements SolutionProvider {
    private final List<String> solutions;

    private TestReportEntryContainmentException(String message, String... solutions) {
        super(message);
        this.solutions = ImmutableList.copyOf(solutions);
    }

    @Override
    public List<String> getSolutions() {
        return solutions;
    }

    static TestReportEntryContainmentException templateTag(String tag) {
        return new TestReportEntryContainmentException(
            String.format(
                "The HTML of a custom test report entry must not contain <template> tags, as they could break out of the entry. Found '%s'.",
                tag
            ),
            "Remove the <template> tags from the HTML of the entry.",
            "Escape the <template> tags as &lt;template&gt; to show them as text."
        );
    }

    static TestReportEntryContainmentException unclosedComment(String commentStart) {
        return new TestReportEntryContainmentException(
            String.format(
                "The HTML of a custom test report entry must not end inside a comment, as it would hide the end of the entry. The unclosed comment starts with '%s'.",
                commentStart
            ),
            "Close the comment with -->.",
            "Escape the start of the comment as &lt;!-- to show it as text."
        );
    }
}
