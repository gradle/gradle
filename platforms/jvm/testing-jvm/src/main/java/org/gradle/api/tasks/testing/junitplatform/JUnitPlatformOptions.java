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

import org.gradle.api.internal.provider.CollectionPropertyInternal;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

/**
 * The JUnit platform specific test options.
 *
 * @see <a href="https://junit.org/junit5/docs/current/user-guide">JUnit 5 User Guide</a>
 * @since 4.6
 */
public abstract class JUnitPlatformOptions extends TestFrameworkOptions {

    /**
     * Creates the JUnit Platform options.
     *
     * @since 4.6
     */
    @SuppressWarnings("this-escape")
    public JUnitPlatformOptions() {
        getIncludeEngines().convention(Collections.emptySet());
        getExcludeEngines().convention(Collections.emptySet());
        getIncludeTags().convention(Collections.emptySet());
        getExcludeTags().convention(Collections.emptySet());
    }

    /**
     * Copies the options from the source options into the current one.
     * @since 8.0
     */
    public void copyFrom(JUnitPlatformOptions other) {
        getIncludeEngines().set(other.getIncludeEngines().get());
        getExcludeEngines().set(other.getExcludeEngines().get());
        getIncludeTags().set(other.getIncludeTags().get());
        getExcludeTags().set(other.getExcludeTags().get());
    }

    /**
     * The set of engines to run with.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#launcher-api-engines-custom">Test Engine</a>
     * @since 4.6
     */
    public JUnitPlatformOptions includeEngines(String... includeEngines) {
        appendAll(getIncludeEngines(), includeEngines);
        return this;
    }

    /**
     * The set of tags to run with.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#writing-tests-tagging-and-filtering">Tagging and Filtering</a>
     * @since 4.6
     */
    public JUnitPlatformOptions includeTags(String... includeTags) {
        appendAll(getIncludeTags(), includeTags);
        return this;
    }

    /**
     * The set of engines to exclude.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#launcher-api-engines-custom">Test Engine</a>
     * @since 4.6
     */
    public JUnitPlatformOptions excludeEngines(String... excludeEngines) {
        appendAll(getExcludeEngines(), excludeEngines);
        return this;
    }

    /**
     * The set of tags to exclude.
     *
     * @see <a href="https://junit.org/junit5/docs/current/user-guide/#writing-tests-tagging-and-filtering">Tagging and Filtering</a>
     * @since 4.6
     */
    public JUnitPlatformOptions excludeTags(String... excludeTags) {
        appendAll(getExcludeTags(), excludeTags);
        return this;
    }

    /**
     * Returns the include engines.
     *
     * @since 4.6
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getIncludeEngines();

    /**
     * Returns the include tags.
     *
     * @since 4.6
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getIncludeTags();

    /**
     * Sets the include engines.
     *
     * @since 4.6
     */
    public void setIncludeEngines(Set<String> includeEngines) {
        getIncludeEngines().set(includeEngines);
    }

    /**
     * Returns the exclude engines.
     *
     * @since 4.6
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getExcludeEngines();

    /**
     * Sets the exclude engines.
     *
     * @since 4.6
     */
    public void setExcludeEngines(Set<String> excludeEngines) {
        getExcludeEngines().set(excludeEngines);
    }

    /**
     * Sets the include tags.
     *
     * @since 4.6
     */
    public void setIncludeTags(Set<String> includeTags) {
        getIncludeTags().set(includeTags);
    }

    /**
     * Returns the exclude tags.
     *
     * @since 4.6
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getExcludeTags();

    /**
     * Sets the exclude tags.
     *
     * @since 4.6
     */
    public void setExcludeTags(Set<String> excludeTags) {
        getExcludeTags().set(excludeTags);
    }

    @SuppressWarnings("unchecked")
    private static void appendAll(SetProperty<String> property, String... values) {
        ((CollectionPropertyInternal<String, ?>) property).appendAll(Arrays.asList(values));
    }
}
