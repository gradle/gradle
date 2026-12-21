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

package org.gradle.api.tasks.testing.reports.v2;

import org.gradle.api.Incubating;
import org.gradle.api.reporting.DirectoryReport;
import org.gradle.api.reporting.Report;
import org.gradle.api.reporting.ReportContainer;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.testing.CustomHtmlReportEntries;

/**
 * The reports of a test task.
 *
 * @since 10.0.0
 */
@Incubating
public interface TestTaskReports extends ReportContainer<Report> {

    /**
     * The HTML report.
     *
     * @since 10.0.0
     */
    @Internal
    DirectoryReport getHtml();

    /**
     * The JUnit XML report.
     *
     * @since 10.0.0
     */
    @Internal
    JUnitXmlReport getJunitXml();

    /**
     * The custom entries of the HTML report.
     *
     * @since 10.0.0
     */
    @Nested
    CustomHtmlReportEntries getCustomHtmlReportEntries();
}
