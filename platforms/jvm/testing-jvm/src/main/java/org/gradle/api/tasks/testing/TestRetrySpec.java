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

package org.gradle.api.tasks.testing;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;

/**
 * Configures retrying of failed tests for a {@link Test} task.
 *
 * @since 9.9.0
 */
@Incubating
public interface TestRetrySpec {

    /**
     * Whether tests that initially fail and then pass on retry should fail the task. Defaults to {@code false}.
     *
     * @since 9.9.0
     */
    @Input
    Property<Boolean> getFailOnPassedAfterRetry();

    /**
     * Whether tests that initially fail and then are skipped on retry should fail the task. Defaults to {@code true}.
     *
     * @since 9.9.0
     */
    @Input
    Property<Boolean> getFailOnSkippedAfterRetry();

    /**
     * The maximum number of times to retry an individual test. Defaults to {@code 0}, which disables retrying.
     *
     * @since 9.9.0
     */
    @Internal
    Property<Integer> getMaxRetries();

    /**
     * The maximum number of test failures that are allowed in a round before retrying is disabled. Defaults to {@code 0}, meaning no limit.
     *
     * @since 9.9.0
     */
    @Internal
    Property<Integer> getMaxFailures();

    /**
     * The filter for specifying which tests may be retried.
     *
     * @since 9.9.0
     */
    @Internal
    Filter getFilter();

    /**
     * Configures the filter for specifying which tests may be retried.
     *
     * @since 9.9.0
     */
    void filter(Action<? super Filter> action);

    /**
     * The criteria specifying which test classes must be retried as a whole unit.
     *
     * @since 9.9.0
     */
    @Internal
    ClassRetryCriteria getClassRetry();

    /**
     * Configures the criteria specifying which test classes must be retried as a whole unit.
     *
     * @since 9.9.0
     */
    void classRetry(Action<? super ClassRetryCriteria> action);

    /**
     * A filter for specifying which tests may be retried.
     *
     * @since 9.9.0
     */
    @Incubating
    interface Filter {
        /**
         * Patterns used to include tests based on their class name.
         *
         * @since 9.9.0
         */
        @Internal
        SetProperty<String> getIncludeClasses();

        /**
         * Patterns used to include tests based on their class level annotations.
         *
         * @since 9.9.0
         */
        @Internal
        SetProperty<String> getIncludeAnnotationClasses();

        /**
         * Patterns used to exclude tests based on their class name.
         *
         * @since 9.9.0
         */
        @Internal
        SetProperty<String> getExcludeClasses();

        /**
         * Patterns used to exclude tests based on their class level annotations.
         *
         * @since 9.9.0
         */
        @Internal
        SetProperty<String> getExcludeAnnotationClasses();
    }

    /**
     * Criteria specifying which test classes must be retried as a whole unit.
     *
     * @since 9.9.0
     */
    @Incubating
    interface ClassRetryCriteria {
        /**
         * Patterns used to include tests based on their class name.
         *
         * @since 9.9.0
         */
        @Internal
        SetProperty<String> getIncludeClasses();

        /**
         * Patterns used to include tests based on their class level annotations.
         *
         * @since 9.9.0
         */
        @Internal
        SetProperty<String> getIncludeAnnotationClasses();
    }
}
