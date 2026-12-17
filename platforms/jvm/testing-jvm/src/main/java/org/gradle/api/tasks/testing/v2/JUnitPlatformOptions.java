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

package org.gradle.api.tasks.testing.v2;

import org.gradle.api.Incubating;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.TestFrameworkOptions;

/**
 * The options of the JUnit Platform.
 *
 * @since 10.0.0
 */
@Incubating
public abstract class JUnitPlatformOptions extends TestFrameworkOptions {

    /**
     * The engines to run the tests with.
     *
     * @since 10.0.0
     */
    @Input
    public abstract SetProperty<String> getIncludeEngines();

    /**
     * The engines not to run the tests with.
     *
     * @since 10.0.0
     */
    @Input
    public abstract SetProperty<String> getExcludeEngines();

    /**
     * The tags of the tests to run.
     *
     * @since 10.0.0
     */
    @Input
    public abstract SetProperty<String> getIncludeTags();

    /**
     * The tags of the tests not to run.
     *
     * @since 10.0.0
     */
    @Input
    public abstract SetProperty<String> getExcludeTags();

    /**
     * Adds engines to run the tests with.
     *
     * @since 10.0.0
     */
    public void includeEngines(String... engines) {
        getIncludeEngines().addAll(engines);
    }

    /**
     * Adds engines not to run the tests with.
     *
     * @since 10.0.0
     */
    public void excludeEngines(String... engines) {
        getExcludeEngines().addAll(engines);
    }

    /**
     * Adds tags of the tests to run.
     *
     * @since 10.0.0
     */
    public void includeTags(String... tags) {
        getIncludeTags().addAll(tags);
    }

    /**
     * Adds tags of the tests not to run.
     *
     * @since 10.0.0
     */
    public void excludeTags(String... tags) {
        getExcludeTags().addAll(tags);
    }
}
