/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.testng;

import org.gradle.api.Action;
import org.gradle.api.internal.tasks.testing.TestFramework;
import org.gradle.api.internal.tasks.testing.WorkerTestDefinitionProcessorFactory;
import org.gradle.api.internal.tasks.testing.detection.ClassFileExtractionManager;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.reporting.DirectoryReport;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.testing.TestFilter;
import org.gradle.api.tasks.testing.testng.TestNGOptions;
import org.gradle.internal.ErroringAction;
import org.gradle.internal.Factory;
import org.gradle.internal.IoActions;
import org.gradle.internal.scan.UsedByScanPlugin;
import org.gradle.process.internal.worker.WorkerProcessBuilder;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

@UsedByScanPlugin("test-retry")
public abstract class TestNGTestFramework implements TestFramework {
    private TestNGDetector detector;
    private final DefaultTestFilter filter;
    private final Factory<File> testTaskTemporaryDir;
    private final Provider<Boolean> dryRun;
    private final DirectoryReport html;
    private final org.gradle.api.tasks.testing.v2.TestNGOptions lazyOptions;
    private transient @Nullable TestNGOptions options;

    @SuppressWarnings("this-escape")
    @Inject
    public TestNGTestFramework(DefaultTestFilter filter, Factory<File> testTaskTemporaryDir, Provider<Boolean> dryRun, DirectoryReport html) {
        this.filter = filter;
        this.testTaskTemporaryDir = testTaskTemporaryDir;
        this.detector = new TestNGDetector(new ClassFileExtractionManager(testTaskTemporaryDir));
        this.dryRun = dryRun;
        this.html = html;
        this.lazyOptions = getObjectFactory().newInstance(org.gradle.api.tasks.testing.v2.TestNGOptions.class);
        getLazyOptions().getOutputDirectory().convention(html.getOutputLocation().getLocationOnly());
    }

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    @UsedByScanPlugin("test-retry")
    @Override
    public TestFramework copyWithFilters(TestFilter newTestFilters) {
        TestNGTestFramework newTestFramework = getObjectFactory().newInstance(TestNGTestFramework.class, newTestFilters, testTaskTemporaryDir, dryRun, html);
        newTestFramework.getOptions().copyFrom(getOptions());

        return newTestFramework;
    }

    @Override
    public WorkerTestDefinitionProcessorFactory<?> getProcessorFactory() {
        org.gradle.api.tasks.testing.v2.TestNGOptions options = getLazyOptions();
        List<File> suiteFiles = suites(options.getSuiteXmlFiles().get(), options.getSuiteXml().getOrNull(), testTaskTemporaryDir.create());
        TestNGSpec spec = toSpec(options, filter);
        return new TestNgTestDefinitionProcessorFactory(options.getOutputDirectory().getAsFile().getOrNull(), spec, suiteFiles);
    }

    private TestNGSpec toSpec(org.gradle.api.tasks.testing.v2.TestNGOptions options, DefaultTestFilter filter) {
        return new TestNGSpec(filter.toSpec(),
            options.getSuiteName().get(), options.getTestName().get(), options.getParallel().getOrNull(), options.getThreadCount().get(), options.getSuiteThreadPoolSize().get(),
            options.getUseDefaultListeners().get(), options.getThreadPoolFactoryClass().getOrNull(),
            new LinkedHashSet<>(options.getIncludeGroups().get()), new LinkedHashSet<>(options.getExcludeGroups().get()), new LinkedHashSet<>(options.getListeners().get()),
            options.getConfigFailurePolicy().get(), options.getPreserveOrder().get(), options.getGroupByInstances().get(), dryRun.get()
        );
    }

    /**
     * The given suite files, and a file with the given suite XML when there is one.
     */
    public static List<File> suites(List<File> suiteXmlFiles, @Nullable String suiteXml, File testSuitesDir) {
        List<File> suites = new ArrayList<>(suiteXmlFiles);
        if (suiteXml != null) {
            File buildSuiteXml = new File(testSuitesDir.getAbsolutePath(), "build-suite.xml");
            if (buildSuiteXml.exists() && !buildSuiteXml.delete()) {
                throw new RuntimeException("failed to remove already existing build-suite.xml file");
            }
            IoActions.writeTextFile(buildSuiteXml, new ErroringAction<BufferedWriter>() {
                @Override
                protected void doExecute(BufferedWriter writer) throws Exception {
                    writer.write("<!DOCTYPE suite SYSTEM \"http://testng.org/testng-1.0.dtd\">");
                    writer.newLine();
                    writer.write(suiteXml);
                }
            });
            suites.add(buildSuiteXml);
        }
        return suites;
    }

    @Override
    public Action<WorkerProcessBuilder> getWorkerConfigurationAction() {
        return workerProcessBuilder -> workerProcessBuilder.sharedPackages("org.testng");
    }

    @Override
    @Nested
    public TestNGOptions getOptions() {
        if (options == null) {
            options = getObjectFactory().newInstance(TestNGOptionsAdapter.class, getLazyOptions());
        }
        return options;
    }

    @Override
    @Internal
    public org.gradle.api.tasks.testing.v2.TestNGOptions getLazyOptions() {
        return lazyOptions;
    }

    @Override
    public TestNGDetector getDetector() {
        return detector;
    }

    @Override
    public int getAdditionalReportEntrySkipLevels() {
        // Skip `suiteName` and `testName`
        return 2;
    }

    @Override
    public void close() throws IOException {
        // Clear expensive state from the test framework to avoid holding on to memory
        // This should probably be a part of the test task and managed there.
        detector = null;
    }

    @Override
    public String getDisplayName() {
        return "TestNG";
    }
}
