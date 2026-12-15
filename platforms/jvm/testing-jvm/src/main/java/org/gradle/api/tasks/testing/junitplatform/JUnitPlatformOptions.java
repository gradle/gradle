/*
 * Copyright 2018 the original author or authors.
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

package org.gradle.api.tasks.testing.junitplatform;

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
 * The JUnit platform specific test options.
 *
 * @see <a href="https://junit.org/junit5/docs/current/user-guide">JUnit 5 User Guide</a>
 * @since 4.6
 */
public abstract class JUnitPlatformOptions extends TestFrameworkOptions {

    // The task attaches the parameters object of its own options. Options that nobody attached create a detached one on first use.
    @Nullable
    private JUnitPlatformOptionsParameters parameters;

    // Read through @BackedByLazyProperty
    private JUnitPlatformOptionsParameters getParameters() {
        JUnitPlatformOptionsParameters current = parameters;
        if (current == null) {
            current = DetachedParameters.create(JUnitPlatformOptionsParameters.class);
            parameters = current;
        }
        return current;
    }

    // Called reflectively by TestFrameworkOptionsSupport
    @SuppressWarnings("unused")
    private void attach(JUnitPlatformOptionsParameters target) {
        JUnitPlatformOptionsParameters previous = parameters;
        if (previous == target) {
            return;
        }
        if (previous != null) {
            ParametersAttachSupport.transferExplicitValues(previous, target, JUnitPlatformOptionsParameters.class);
        }
        parameters = target;
    }

    /**
     * Copies the options from the source options into the current one.
     * @since 8.0
     */
    public void copyFrom(JUnitPlatformOptions other) {
        JUnitPlatformOptionsParameters source = other.getParameters();
        JUnitPlatformOptionsParameters target = getParameters();
        if (source != target) {
            target.getIncludeEngines().set(source.getIncludeEngines().get());
            target.getExcludeEngines().set(source.getExcludeEngines().get());
            target.getIncludeTags().set(source.getIncludeTags().get());
            target.getExcludeTags().set(source.getExcludeTags().get());
        }
    }

    /**
     * The set of engines to run with.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#launcher-api-engines-custom">Test Engine</a>
     * @since 4.6
     */
    public JUnitPlatformOptions includeEngines(String... includeEngines) {
        EagerPropertySupport.appendAll(getParameters().getIncludeEngines(), Arrays.asList(includeEngines));
        return this;
    }

    /**
     * The set of tags to run with.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#writing-tests-tagging-and-filtering">Tagging and Filtering</a>
     * @since 4.6
     */
    public JUnitPlatformOptions includeTags(String... includeTags) {
        EagerPropertySupport.appendAll(getParameters().getIncludeTags(), Arrays.asList(includeTags));
        return this;
    }

    /**
     * The set of engines to exclude.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#launcher-api-engines-custom">Test Engine</a>
     * @since 4.6
     */
    public JUnitPlatformOptions excludeEngines(String... excludeEngines) {
        EagerPropertySupport.appendAll(getParameters().getExcludeEngines(), Arrays.asList(excludeEngines));
        return this;
    }

    /**
     * The set of tags to exclude.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#writing-tests-tagging-and-filtering">Tagging and Filtering</a>
     * @since 4.6
     */
    public JUnitPlatformOptions excludeTags(String... excludeTags) {
        EagerPropertySupport.appendAll(getParameters().getExcludeTags(), Arrays.asList(excludeTags));
        return this;
    }

    /**
     * Returns the include engines.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.includeEngines")
    public Set<String> getIncludeEngines() {
        return EagerPropertySupport.conventionKeepingViewOrNull(getParameters().getIncludeEngines());
    }

    /**
     * Returns the include tags.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.includeTags")
    public Set<String> getIncludeTags() {
        return EagerPropertySupport.conventionKeepingViewOrNull(getParameters().getIncludeTags());
    }

    /**
     * Sets the include engines.
     *
     * @since 4.6
     */
    public void setIncludeEngines(Set<String> includeEngines) {
        EagerPropertySupport.setEager(getParameters().getIncludeEngines(), includeEngines);
    }

    /**
     * Returns the exclude engines.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.excludeEngines")
    public Set<String> getExcludeEngines() {
        return EagerPropertySupport.conventionKeepingViewOrNull(getParameters().getExcludeEngines());
    }

    /**
     * Sets the exclude engines.
     *
     * @since 4.6
     */
    public void setExcludeEngines(Set<String> excludeEngines) {
        EagerPropertySupport.setEager(getParameters().getExcludeEngines(), excludeEngines);
    }

    /**
     * Sets the include tags.
     *
     * @since 4.6
     */
    public void setIncludeTags(Set<String> includeTags) {
        EagerPropertySupport.setEager(getParameters().getIncludeTags(), includeTags);
    }

    /**
     * Returns the exclude tags.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.excludeTags")
    public Set<String> getExcludeTags() {
        return EagerPropertySupport.conventionKeepingViewOrNull(getParameters().getExcludeTags());
    }

    /**
     * Sets the exclude tags.
     *
     * @since 4.6
     */
    public void setExcludeTags(Set<String> excludeTags) {
        EagerPropertySupport.setEager(getParameters().getExcludeTags(), excludeTags);
    }
}
