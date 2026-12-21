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
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.jspecify.annotations.Nullable;

/**
 * Selects the tests to run by their names.
 *
 * @since 10.0.0
 */
@Incubating
public interface TestFilter {

    /**
     * The patterns of the test names to run. Classes and methods are supported, '*' matches any characters.
     *
     * @since 10.0.0
     */
    @Input
    SetProperty<String> getIncludePatterns();

    /**
     * The patterns of the test names not to run.
     *
     * @since 10.0.0
     */
    @Input
    SetProperty<String> getExcludePatterns();

    /**
     * Whether the task fails when no test matches the patterns. Defaults to true.
     *
     * @since 10.0.0
     */
    @Input
    Property<Boolean> getFailOnNoMatchingTests();

    /**
     * Adds a pattern to {@link #getIncludePatterns()}.
     *
     * @since 10.0.0
     */
    void includeTestsMatching(String testNamePattern);

    /**
     * Adds a pattern to {@link #getExcludePatterns()}.
     *
     * @since 10.0.0
     */
    void excludeTestsMatching(String testNamePattern);

    /**
     * Includes a test class, or one method of it.
     *
     * @since 10.0.0
     */
    void includeTest(String className, @Nullable String methodName);

    /**
     * Excludes a test class, or one method of it.
     *
     * @since 10.0.0
     */
    void excludeTest(String className, @Nullable String methodName);
}
