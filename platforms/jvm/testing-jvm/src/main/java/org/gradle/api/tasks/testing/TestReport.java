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

package org.gradle.api.tasks.testing;

import org.gradle.api.DefaultTask;
import org.gradle.api.Incubating;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.internal.tasks.testing.report.generic.DefaultCustomHtmlReportEntries;
import org.gradle.api.internal.tasks.testing.report.generic.GenericHtmlTestReportGenerator;
import org.gradle.api.internal.tasks.testing.report.generic.IsolatedCustomEntry;
import org.gradle.api.internal.tasks.testing.report.generic.MetadataRendererRegistry;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor;
import org.gradle.internal.instrumentation.api.annotations.ReplacedDeprecation;
import org.gradle.internal.instrumentation.api.annotations.ReplacedDeprecation.RemovedIn;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.gradle.internal.operations.BuildOperationExecutor;
import org.gradle.internal.operations.BuildOperationRunner;
import org.gradle.work.DisableCachingByDefault;

import javax.inject.Inject;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor.AccessorType.GETTER;
import static org.gradle.internal.instrumentation.api.annotations.ReplacedAccessor.AccessorType.SETTER;

/**
 * Generates an HTML test report from the results of one or more {@link Test} tasks.
 * @since 1.4
 */
@DisableCachingByDefault(because = "Not made cacheable, yet")
public abstract class TestReport extends DefaultTask {

    @Inject
    protected abstract ObjectFactory getObjectFactory();

    // Method kept for binary compatibility remove in Gradle 10
    @SuppressWarnings("unused")
    @Inject
    @Deprecated
    protected abstract BuildOperationRunner getBuildOperationRunner();

    // Method kept for binary compatibility remove in Gradle 10
    @SuppressWarnings("unused")
    @Inject
    @Deprecated
    protected abstract BuildOperationExecutor getBuildOperationExecutor();

    // Method kept for binary compatibility remove in Gradle 10
    /**
     * Returns the metadata renderer registry.
     *
     * @since 8.13
     */
    @SuppressWarnings("unused")
    @Deprecated
    @Internal
    protected MetadataRendererRegistry getMetadataRendererRegistry() {
        return new MetadataRendererRegistry();
    }

    /**
     * Returns the directory to write the HTML report to.
     *
     * @since 7.4
     */
    @OutputDirectory
    @ReplacesEagerProperty(
        replacedAccessors = {
            @ReplacedAccessor(value = GETTER, name = "getDestinationDir"),
            @ReplacedAccessor(value = SETTER, name = "setDestinationDir")
        },
        deprecation = @ReplacedDeprecation(removedIn = RemovedIn.GRADLE9)
    )
    public DirectoryProperty getDestinationDirectory() {
        return getParameters().getDestinationDirectory();
    }

    /**
     * Returns the set of binary test results to include in the report.
     *
     * @since 7.4
     */
    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.NONE)
    public ConfigurableFileCollection getTestResults() {
        return getParameters().getTestResults();
    }

    /**
     * The custom entries of the HTML report.
     *
     * @return the custom entries
     * @since 9.10.0
     */
    @Incubating
    @Nested
    public CustomHtmlReportEntries getCustomHtmlReportEntries() {
        return getParameters().getCustomHtmlReportEntries();
    }

    /**
     * The configurable state of this task, in its lazy form.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public abstract TestReportParameters getParameters();

    @TaskAction
    void generateReport() {
        try {
            List<Path> resultDirsAsPaths = new ArrayList<>(getTestResults().getFiles().size());
            for (File resultDir : getTestResults().getFiles()) {
                if (!resultDir.exists()) {
                    continue;
                }
                resultDirsAsPaths.add(resultDir.toPath());
            }

            Path reportsDir = getDestinationDirectory().get().getAsFile().toPath();
            List<IsolatedCustomEntry> customEntries = ((DefaultCustomHtmlReportEntries) getCustomHtmlReportEntries()).isolate();
            getObjectFactory().newInstance(GenericHtmlTestReportGenerator.class, reportsDir, customEntries).generate(resultDirsAsPaths);
        } catch (Exception e) {
            throw new RuntimeException("Could not write test report for results in " + getTestResults().getFiles(), e);
        }
    }

}
