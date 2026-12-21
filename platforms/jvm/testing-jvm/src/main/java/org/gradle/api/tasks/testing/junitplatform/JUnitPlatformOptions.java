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

import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The JUnit platform specific test options.
 *
 * @see <a href="https://junit.org/junit5/docs/current/user-guide">JUnit 5 User Guide</a>
 * @since 4.6
 */
public abstract class JUnitPlatformOptions extends TestFrameworkOptions {
    private Set<String> includeEngines = new LinkedHashSet<String>();

    private Set<String> excludeEngines = new LinkedHashSet<String>();

    private Set<String> includeTags = new LinkedHashSet<String>();

    private Set<String> excludeTags = new LinkedHashSet<String>();

    /**
     * Copies the options from the source options into the current one.
     * @since 8.0
     */
    public void copyFrom(JUnitPlatformOptions other) {
        replace(getIncludeEngines(), other.getIncludeEngines());
        replace(getExcludeEngines(), other.getExcludeEngines());
        replace(getIncludeTags(), other.getIncludeTags());
        replace(getExcludeTags(), other.getExcludeTags());
    }

    private static void replace(Set<String> target, Set<String> source) {
        target.clear();
        target.addAll(source);
    }

    /**
     * The set of engines to run with.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#launcher-api-engines-custom">Test Engine</a>
     * @since 4.6
     */
    public JUnitPlatformOptions includeEngines(String... includeEngines) {
        getIncludeEngines().addAll(Arrays.asList(includeEngines));
        return this;
    }

    /**
     * The set of tags to run with.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#writing-tests-tagging-and-filtering">Tagging and Filtering</a>
     * @since 4.6
     */
    public JUnitPlatformOptions includeTags(String... includeTags) {
        getIncludeTags().addAll(Arrays.asList(includeTags));
        return this;
    }

    /**
     * The set of engines to exclude.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#launcher-api-engines-custom">Test Engine</a>
     * @since 4.6
     */
    public JUnitPlatformOptions excludeEngines(String... excludeEngines) {
        getExcludeEngines().addAll(Arrays.asList(excludeEngines));
        return this;
    }

    /**
     * The set of tags to exclude.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#writing-tests-tagging-and-filtering">Tagging and Filtering</a>
     * @since 4.6
     */
    public JUnitPlatformOptions excludeTags(String... excludeTags) {
        getExcludeTags().addAll(Arrays.asList(excludeTags));
        return this;
    }

    /**
     * Returns the include engines.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    public Set<String> getIncludeEngines() {
        return includeEngines;
    }

    /**
     * Returns the include tags.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    public Set<String> getIncludeTags() {
        return includeTags;
    }

    /**
     * Sets the include engines.
     *
     * @since 4.6
     */
    public void setIncludeEngines(Set<String> includeEngines) {
        this.includeEngines = includeEngines;
    }

    /**
     * Returns the exclude engines.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    public Set<String> getExcludeEngines() {
        return excludeEngines;
    }

    /**
     * Sets the exclude engines.
     *
     * @since 4.6
     */
    public void setExcludeEngines(Set<String> excludeEngines) {
        this.excludeEngines = excludeEngines;
    }

    /**
     * Sets the include tags.
     *
     * @since 4.6
     */
    public void setIncludeTags(Set<String> includeTags) {
        this.includeTags = includeTags;
    }

    /**
     * Returns the exclude tags.
     *
     * @since 4.6
     */
    @Input
    @ToBeReplacedByLazyProperty
    public Set<String> getExcludeTags() {
        return excludeTags;
    }

    /**
     * Sets the exclude tags.
     *
     * @since 4.6
     */
    public void setExcludeTags(Set<String> excludeTags) {
        this.excludeTags = excludeTags;
    }
}
