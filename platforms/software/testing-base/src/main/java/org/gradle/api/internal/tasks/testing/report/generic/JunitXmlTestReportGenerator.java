/*
 * Copyright 2025 the original author or authors.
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

import org.gradle.api.internal.tasks.testing.GeneratedTestReport;
import org.gradle.api.internal.tasks.testing.TestReportGenerator;
import org.gradle.api.internal.tasks.testing.junit.result.Binary2JUnitXmlReportGenerator;
import org.gradle.api.internal.tasks.testing.junit.result.JUnitXmlResultOptions;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResult;
import org.gradle.api.internal.tasks.testing.results.serializable.SerializableTestResultStore;
import org.gradle.api.model.ObjectFactory;
import org.gradle.internal.UncheckedException;

import javax.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Generates a JUnit XML report based on test results based on binary results from {@link SerializableTestResultStore}.
 *
 * <p>
 * This assumes a specific structure of tests from the {@code Test} task, and will not include the intermediate nodes as not all
 * JUnit XML consumers allow them.
 * </p>
 *
 * <p>
 * The root results are recorded into `index.html`, and then each parent tells its children to generate starting at `{childName}/index.html`.
 */
public abstract class JunitXmlTestReportGenerator implements TestReportGenerator {
    private final ObjectFactory objectFactory;
    private final SerializableTestResult.Codec resultCodec;
    private final Path reportsDirectory;
    private final JUnitXmlResultOptions xmlResultOptions;

    @Inject
    public JunitXmlTestReportGenerator(
        ObjectFactory objectFactory,
        SerializableTestResult.Codec resultCodec,
        Path reportsDirectory,
        JUnitXmlResultOptions xmlResultOptions
    ) {
        this.objectFactory = objectFactory;
        this.resultCodec = resultCodec;
        this.reportsDirectory = reportsDirectory;
        this.xmlResultOptions = xmlResultOptions;
    }

    @Override
    public GeneratedTestReport generate(List<Path> resultsDirectories) {
        try {
            Files.createDirectories(reportsDirectory);
        } catch (IOException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }

        if (resultsDirectories.isEmpty()) {
            return new GeneratedTestReport(GeneratedTestReport.Kind.JUNIT_XML, reportsDirectory);
        }
        if (resultsDirectories.size() > 1) {
            throw new IllegalArgumentException("JunitXmlTestReportGenerator can only generate a report from a single results directory. Found: " + resultsDirectories);
        }

        TestTreeModelResultsProvider.useResultsFrom(
            new SerializableTestResultStore(resultsDirectories.get(0), resultCodec),
            resultsProvider ->
                objectFactory.newInstance(
                    Binary2JUnitXmlReportGenerator.class,
                    reportsDirectory.toFile(), resultsProvider, xmlResultOptions
                ).generate()
        );
        return new GeneratedTestReport(GeneratedTestReport.Kind.JUNIT_XML, reportsDirectory);
    }
}
