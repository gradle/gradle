/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.tasks.testing.junit;

import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.ParametersAttachSupport;
import org.gradle.api.internal.tasks.testing.DetachedParameters;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Set;

/**
 * The JUnit specific test options.
 * @since 0.7
 */
public abstract class JUnitOptions extends TestFrameworkOptions {

    // The task attaches the parameters object of its own options. Options that nobody attached create a detached one on first use.
    @Nullable
    private JUnitOptionsParameters parameters;

    // Read through @BackedByLazyProperty
    private JUnitOptionsParameters getParameters() {
        JUnitOptionsParameters current = parameters;
        if (current == null) {
            current = DetachedParameters.create(JUnitOptionsParameters.class);
            parameters = current;
        }
        return current;
    }

    // Called reflectively by TestFrameworkOptionsSupport
    @SuppressWarnings("unused")
    private void attach(JUnitOptionsParameters target) {
        JUnitOptionsParameters previous = parameters;
        if (previous == target) {
            return;
        }
        if (previous != null) {
            ParametersAttachSupport.transferExplicitValues(previous, target, JUnitOptionsParameters.class);
        }
        parameters = target;
    }

    /**
     * Copies the options from the source options into the current one.
     * @since 8.0
     */
    public void copyFrom(JUnitOptions other) {
        JUnitOptionsParameters source = other.getParameters();
        JUnitOptionsParameters target = getParameters();
        if (source != target) {
            target.getIncludeCategories().set(source.getIncludeCategories().get());
            target.getExcludeCategories().set(source.getExcludeCategories().get());
        }
    }

    /**
     * Include categories.
     *
     * @since 1.6
     */
    public JUnitOptions includeCategories(String... includeCategories) {
        EagerPropertySupport.appendAll(getParameters().getIncludeCategories(), Arrays.asList(includeCategories));
        return this;
    }

    /**
     * Exclude categories.
     *
     * @since 1.6
     */
    public JUnitOptions excludeCategories(String... excludeCategories) {
        EagerPropertySupport.appendAll(getParameters().getExcludeCategories(), Arrays.asList(excludeCategories));
        return this;
    }

    /**
     * The set of categories to run.
     * @since 1.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.includeCategories")
    public Set<String> getIncludeCategories() {
        return EagerPropertySupport.conventionKeepingViewOrNull(getParameters().getIncludeCategories());
    }

    /**
     * The set of categories to run.
     * @since 1.6
     */
    public void setIncludeCategories(Set<String> includeCategories) {
        EagerPropertySupport.setEager(getParameters().getIncludeCategories(), includeCategories);
    }

    /**
     * The set of categories to exclude.
     * @since 1.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.excludeCategories")
    public Set<String> getExcludeCategories() {
        return EagerPropertySupport.conventionKeepingViewOrNull(getParameters().getExcludeCategories());
    }

    /**
     * The set of categories to exclude.
     * @since 1.6
     */
    public void setExcludeCategories(Set<String> excludeCategories) {
        EagerPropertySupport.setEager(getParameters().getExcludeCategories(), excludeCategories);
    }
}
