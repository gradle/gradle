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

package org.gradle.api.internal.tasks.testing.testng;

import org.gradle.api.file.ProjectLayout;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.testing.testng.TestNGOptions;
import org.gradle.internal.state.ModelObjectView;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.io.StringWriter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The eager TestNG options, backed by the lazy options.
 *
 * <p>The suite XML builder stays in this object. The lazy options read the XML from its writer.</p>
 */
@NullMarked
public abstract class TestNGOptionsAdapter extends TestNGOptions implements ModelObjectView {
    private final org.gradle.api.tasks.testing.v2.TestNGOptions lazy;
    private final ProviderFactory providers;

    @Inject
    public TestNGOptionsAdapter(ProjectLayout projectLayout, ProviderFactory providers, org.gradle.api.tasks.testing.v2.TestNGOptions lazy) {
        super(projectLayout);
        this.lazy = lazy;
        this.providers = providers;
    }

    @Override
    @SuppressWarnings("ConstantValue")
    public Property<Integer> getSuiteThreadPoolSize() {
        if (lazy == null) {
            // Called by the constructor of TestNGOptions to set a convention, which the lazy options already have
            return new DefaultProperty<>(PropertyHost.NO_OP, Integer.class);
        }
        return lazy.getSuiteThreadPoolSize();
    }

    @Override
    public @Nullable File getOutputDirectory() {
        return lazy.getOutputDirectory().getAsFile().getOrNull();
    }

    @Override
    public void setOutputDirectory(@Nullable File outputDirectory) {
        // Without a value, the convention applies again, as with the convention mapping of the eager options
        lazy.getOutputDirectory().fileValue(outputDirectory);
    }

    @Override
    public Set<String> getIncludeGroups() {
        return EagerViews.get(lazy.getIncludeGroups());
    }

    @Override
    public void setIncludeGroups(Set<String> includeGroups) {
        lazy.getIncludeGroups().set(new LinkedHashSet<>(includeGroups));
    }

    @Override
    public Set<String> getExcludeGroups() {
        return EagerViews.get(lazy.getExcludeGroups());
    }

    @Override
    public void setExcludeGroups(Set<String> excludeGroups) {
        lazy.getExcludeGroups().set(new LinkedHashSet<>(excludeGroups));
    }

    @Override
    public String getConfigFailurePolicy() {
        return lazy.getConfigFailurePolicy().get();
    }

    @Override
    public void setConfigFailurePolicy(String configFailurePolicy) {
        EagerViews.set(lazy.getConfigFailurePolicy(), configFailurePolicy);
    }

    @Override
    public Set<String> getListeners() {
        return EagerViews.get(lazy.getListeners());
    }

    @Override
    public void setListeners(Set<String> listeners) {
        lazy.getListeners().set(new LinkedHashSet<>(listeners));
    }

    @Override
    public @Nullable String getParallel() {
        return lazy.getParallel().getOrNull();
    }

    @Override
    public void setParallel(@Nullable String parallel) {
        EagerViews.set(lazy.getParallel(), parallel);
    }

    @Override
    public int getThreadCount() {
        return lazy.getThreadCount().get();
    }

    @Override
    public void setThreadCount(int threadCount) {
        lazy.getThreadCount().set(threadCount);
    }

    @Override
    @Internal
    public boolean getUseDefaultListeners() {
        return lazy.getUseDefaultListeners().get();
    }

    @Override
    @Internal
    public boolean isUseDefaultListeners() {
        return lazy.getUseDefaultListeners().get();
    }

    @Override
    public void setUseDefaultListeners(boolean useDefaultListeners) {
        lazy.getUseDefaultListeners().set(useDefaultListeners);
    }

    @Override
    public @Nullable String getThreadPoolFactoryClass() {
        return lazy.getThreadPoolFactoryClass().getOrNull();
    }

    @Override
    public void setThreadPoolFactoryClass(@Nullable String threadPoolFactoryClass) {
        EagerViews.set(lazy.getThreadPoolFactoryClass(), threadPoolFactoryClass);
    }

    @Override
    public String getSuiteName() {
        return lazy.getSuiteName().get();
    }

    @Override
    public void setSuiteName(String suiteName) {
        EagerViews.set(lazy.getSuiteName(), suiteName);
    }

    @Override
    public String getTestName() {
        return lazy.getTestName().get();
    }

    @Override
    public void setTestName(String testName) {
        EagerViews.set(lazy.getTestName(), testName);
    }

    @Override
    public List<File> getSuiteXmlFiles() {
        // A collection property without a convention always has a value
        return Objects.requireNonNull(EagerViews.get(lazy.getSuiteXmlFiles()));
    }

    @Override
    public void setSuiteXmlFiles(List<File> suiteXmlFiles) {
        EagerViews.set(lazy.getSuiteXmlFiles(), suiteXmlFiles);
    }

    @Override
    @Internal
    public boolean getPreserveOrder() {
        return lazy.getPreserveOrder().get();
    }

    @Override
    @Internal
    public boolean isPreserveOrder() {
        return lazy.getPreserveOrder().get();
    }

    @Override
    public void setPreserveOrder(boolean preserveOrder) {
        lazy.getPreserveOrder().set(preserveOrder);
    }

    @Override
    @Internal
    public boolean getGroupByInstances() {
        return lazy.getGroupByInstances().get();
    }

    @Override
    @Internal
    public boolean isGroupByInstances() {
        return lazy.getGroupByInstances().get();
    }

    @Override
    public void setGroupByInstances(boolean groupByInstances) {
        lazy.getGroupByInstances().set(groupByInstances);
    }

    @Override
    protected @Nullable String getSuiteXml() {
        return lazy.getSuiteXml().getOrNull();
    }

    @Override
    @Internal
    public @Nullable StringWriter getSuiteXmlWriter() {
        return super.getSuiteXmlWriter();
    }

    @Override
    public void setSuiteXmlWriter(@Nullable StringWriter suiteXmlWriter) {
        super.setSuiteXmlWriter(suiteXmlWriter);
        readSuiteXmlFrom(suiteXmlWriter, lazy.getSuiteXml(), providers);
    }

    /**
     * Reads the suite XML lazily, so that what a builder writes after this call is included.
     */
    public static void readSuiteXmlFrom(@Nullable StringWriter suiteXmlWriter, Property<String> suiteXml, ProviderFactory providers) {
        if (suiteXmlWriter == null) {
            suiteXml.unset();
        } else {
            suiteXml.set(providers.provider(suiteXmlWriter::toString));
        }
    }
}
