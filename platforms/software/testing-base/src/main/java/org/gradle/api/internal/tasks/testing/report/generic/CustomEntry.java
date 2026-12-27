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

import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.testing.TestReportEntryContributor;
import org.gradle.api.tasks.testing.TestReportEntryContributorParameters;
import org.jspecify.annotations.NullMarked;

/**
 * A registered custom entry of an HTML test report. The parameters of its contributor aren't isolated yet, so they can
 * be tracked as inputs of a task.
 */
@NullMarked
public final class CustomEntry {
    private final String entryName;
    private final Class<? extends TestReportEntryContributor<?>> contributorType;
    private final TestReportEntryContributorParameters parameters;

    CustomEntry(
        String entryName,
        Class<? extends TestReportEntryContributor<?>> contributorType,
        TestReportEntryContributorParameters parameters
    ) {
        this.entryName = entryName;
        this.contributorType = contributorType;
        this.parameters = parameters;
    }

    @Input
    public String getEntryName() {
        return entryName;
    }

    @Input
    public Class<? extends TestReportEntryContributor<?>> getContributorType() {
        return contributorType;
    }

    @Nested
    public TestReportEntryContributorParameters getParameters() {
        return parameters;
    }
}
