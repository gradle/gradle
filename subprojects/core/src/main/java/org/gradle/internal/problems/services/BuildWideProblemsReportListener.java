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

package org.gradle.internal.problems.services;

import org.gradle.api.problems.internal.ProblemCounts;
import org.gradle.api.problems.internal.ProblemsReportListener;
import org.gradle.internal.buildevents.BuildWideReports;
import org.gradle.internal.buildevents.WrittenReport;

import java.io.File;
import java.util.Map;

/**
 * Adds the problems report to the {@link BuildWideReports}.
 */
public class BuildWideProblemsReportListener implements ProblemsReportListener {
    private final BuildWideReports buildWideReports;
    private final ProblemCounts problemCounts;

    public BuildWideProblemsReportListener(BuildWideReports buildWideReports, ProblemCounts problemCounts) {
        this.buildWideReports = buildWideReports;
        this.problemCounts = problemCounts;
    }

    @Override
    public void reportWritten(Map<String, File> formats) {
        buildWideReports.add(new WrittenReport("Problems", null, problemCounts.getFailures() > 0, true, formats));
    }
}
