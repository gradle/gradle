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

import groovy.lang.Closure;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.reporting.Report;
import org.gradle.api.tasks.testing.JUnitXmlReport;
import org.gradle.internal.state.ModelObjectView;
import org.gradle.util.internal.ConfigureUtil;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.io.File;

@NullMarked
public class JUnitXmlReportAdapter implements JUnitXmlReport, ModelObjectView {
    private final org.gradle.api.tasks.testing.reports.v2.JUnitXmlReport lazy;

    @Inject
    public JUnitXmlReportAdapter(org.gradle.api.tasks.testing.reports.v2.JUnitXmlReport lazy) {
        this.lazy = lazy;
    }

    @Override
    public boolean isOutputPerTestCase() {
        return lazy.getOutputPerTestCase().get();
    }

    @Override
    public void setOutputPerTestCase(boolean outputPerTestCase) {
        lazy.getOutputPerTestCase().set(outputPerTestCase);
    }

    @Override
    public Property<Boolean> getMergeReruns() {
        return lazy.getMergeReruns();
    }

    @Override
    public Property<Boolean> getIncludeSystemOutLog() {
        return lazy.getIncludeSystemOutLog();
    }

    @Override
    public Property<Boolean> getIncludeSystemErrLog() {
        return lazy.getIncludeSystemErrLog();
    }

    @Override
    public File getEntryPoint() {
        return lazy.getEntryPoint();
    }

    @Override
    public DirectoryProperty getOutputLocation() {
        return lazy.getOutputLocation();
    }

    @Override
    public OutputType getOutputType() {
        return lazy.getOutputType();
    }

    @Override
    public String getName() {
        return lazy.getName();
    }

    @Override
    public String getDisplayName() {
        return lazy.getDisplayName();
    }

    @Override
    public Property<Boolean> getRequired() {
        return lazy.getRequired();
    }

    @Override
    public Report configure(Closure configure) {
        return ConfigureUtil.configureSelf(configure, this);
    }

    @Override
    public String toString() {
        return lazy.toString();
    }
}
