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

import org.gradle.internal.exceptions.SolutionProvider;
import org.jspecify.annotations.NullMarked;

import java.util.List;

/**
 * Thrown when a custom entry of an HTML test report can't be rendered.
 */
@NullMarked
public final class CustomEntryRenderException extends GenericHtmlReportGenerationException implements SolutionProvider {
    private final List<String> solutions;

    public CustomEntryRenderException(String message, Throwable cause, List<String> solutions) {
        super(message, cause);
        this.solutions = solutions;
    }

    @Override
    public List<String> getSolutions() {
        return solutions;
    }
}
