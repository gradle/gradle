/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.api.plugins.quality;

import com.google.common.collect.Sets;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.provider.Property;
import org.gradle.api.resources.TextResource;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;

import java.io.File;
import java.util.Set;

/**
 * Configuration options for the CodeNarc plugin.
 *
 * @see CodeNarcPlugin
 * @since 1.0
 */
public abstract class CodeNarcExtension extends CodeQualityExtension {

    private static final Set<String> REPORT_FORMATS = Sets.newHashSet("xml", "html", "console", "text");

    private final Project project;

    private TextResource config;

    /**
     * Creates a new {@code CodeNarcExtension}.
     *
     * @since 2.2
     */
    @SuppressWarnings("this-escape")
    public CodeNarcExtension(Project project) {
        this.project = project;
        getMaxPriority1Violations().convention(0);
        getMaxPriority2Violations().convention(0);
        getMaxPriority3Violations().convention(0);
    }

    /**
     * The CodeNarc configuration to use. Replaces the {@code configFile} property.
     *
     * @since 2.2
     */
    @NotToBeReplacedByLazyProperty(because = "TextResource has no lazy replacement")
    public TextResource getConfig() {
        return config;
    }

    /**
     * The CodeNarc configuration to use. Replaces the {@code configFile} property.
     *
     * @since 2.2
     */
    public void setConfig(TextResource config) {
        this.config = config;
    }

    /**
     * The CodeNarc configuration file to use.
     * @since 1.0
     */
    @NotToBeReplacedByLazyProperty(because = "View of the config TextResource")
    public File getConfigFile() {
        return getConfig().asFile();
    }

    /**
     * The CodeNarc configuration file to use.
     * @since 1.0
     */
    public void setConfigFile(File file) {
        setConfig(project.getResources().getText().fromFile(file));
    }

    /**
     * The maximum number of priority 1 violations allowed before failing the build.
     * @since 1.7
     */
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getMaxPriority1Violations();

    /**
     * The maximum number of priority 1 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority1Violations(int maxPriority1Violations) {
        getMaxPriority1Violations().set(maxPriority1Violations);
    }

    /**
     * The maximum number of priority 2 violations allowed before failing the build.
     * @since 1.7
     */
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getMaxPriority2Violations();

    /**
     * The maximum number of priority 2 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority2Violations(int maxPriority2Violations) {
        getMaxPriority2Violations().set(maxPriority2Violations);
    }

    /**
     * The maximum number of priority 3 violations allowed before failing the build.
     * @since 1.7
     */
    @ReplacesEagerProperty(originalType = int.class)
    public abstract Property<Integer> getMaxPriority3Violations();

    /**
     * The maximum number of priority 3 violations allowed before failing the build.
     * @since 1.7
     */
    public void setMaxPriority3Violations(int maxPriority3Violations) {
        getMaxPriority3Violations().set(maxPriority3Violations);
    }

    /**
     * The format type of the CodeNarc report. One of <code>html</code>, <code>xml</code>, <code>text</code>, <code>console</code>.
     * @since 1.0
     */
    @ReplacesEagerProperty
    public abstract Property<String> getReportFormat();

    /**
     * The format type of the CodeNarc report. One of <code>html</code>, <code>xml</code>, <code>text</code>, <code>console</code>.
     * @since 1.0
     */
    public void setReportFormat(String reportFormat) {
        getReportFormat().set(validateReportFormat(reportFormat));
    }

    static String validateReportFormat(String reportFormat) {
        if (REPORT_FORMATS.contains(reportFormat)) {
            return reportFormat;
        } else {
            throw new InvalidUserDataException("'" + reportFormat + "' is not a valid codenarc report format");
        }
    }
}
