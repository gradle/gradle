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

package org.gradle.api.internal.tasks.testing;

import com.google.common.collect.ImmutableList;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.reporting.ConfigurableReport;
import org.gradle.api.reporting.DirectoryReport;
import org.gradle.api.reporting.Report;
import org.gradle.api.reporting.internal.DefaultReportContainer;
import org.gradle.api.reporting.internal.DelegatingReportContainer;
import org.gradle.api.tasks.testing.CustomHtmlReportEntries;
import org.gradle.api.tasks.testing.JUnitXmlReport;
import org.gradle.api.tasks.testing.TestTaskReports;
import org.gradle.internal.state.ModelObjectView;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;

/**
 * The eager reports of a test task, backed by the lazy reports. The HTML report is the same object in both.
 */
@NullMarked
public abstract class TestTaskReportsAdapter extends DelegatingReportContainer<Report> implements TestTaskReports, ModelObjectView {
    private final org.gradle.api.tasks.testing.reports.v2.TestTaskReports lazy;

    @Inject
    public TestTaskReportsAdapter(org.gradle.api.tasks.testing.reports.v2.TestTaskReports lazy, ObjectFactory objectFactory) {
        super(DefaultReportContainer.create(objectFactory, ConfigurableReport.class, factory -> ImmutableList.of(
            factory.instantiateReport(JUnitXmlReportAdapter.class, lazy.getJunitXml()),
            lazy.getHtml()
        )));
        this.lazy = lazy;
    }

    public org.gradle.api.tasks.testing.reports.v2.TestTaskReports lazy() {
        return lazy;
    }

    @Override
    public DirectoryReport getHtml() {
        return lazy.getHtml();
    }

    @Override
    public JUnitXmlReport getJunitXml() {
        return (JUnitXmlReport) getByName("junitXml");
    }

    @Override
    public CustomHtmlReportEntries getCustomHtmlReportEntries() {
        return lazy.getCustomHtmlReportEntries();
    }
}
