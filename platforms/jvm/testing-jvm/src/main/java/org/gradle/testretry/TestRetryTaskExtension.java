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

package org.gradle.testretry;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.testing.Test;
import org.jspecify.annotations.NullMarked;

/**
 * Allows configuring test retry mechanics.
 * <p>
 * Every {@link Test} task has this configuration, available as {@link Test#getRetry()}.
 * Failed tests are retried for tasks that use JUnit 4, JUnit Platform or TestNG.
 * <p>
 * Applying the deprecated {@code org.gradle.test-retry} plugin additionally registers this configuration as the task extension named 'retry'.
 *
 * @since 9.10.0
 */
@Incubating
@NullMarked
public interface TestRetryTaskExtension {

    /**
     * The name of the task extension that this configuration is registered as when the deprecated {@code org.gradle.test-retry} plugin is applied.
     *
     * @since 9.10.0
     */
    String NAME = "retry";

    /**
     * Whether tests that initially fail and then pass on retry should fail the task.
     * <p>
     * This setting defaults to {@code false},
     * which results in the task not failing if all tests pass on retry.
     * <p>
     * This setting has no effect if {@link Test#getIgnoreFailures()} is set to true.
     *
     * @return whether tests that initially fails and then pass on retry should fail the task
     * @since 9.10.0
     */
    @Input
    Property<Boolean> getFailOnPassedAfterRetry();

    /**
     * Whether tests that initially fail and then are skipped on retry should fail the task.
     * <p>
     * This setting defaults to {@code true},
     * which results in the task failing if any of tests skip on retry.
     * <p>
     * This setting has no effect if {@link Test#getIgnoreFailures()} is set to true.
     *
     * @return whether tests that initially fails and then are skipped on retry should fail the task
     * @since 9.10.0
     */
    @Input
    Property<Boolean> getFailOnSkippedAfterRetry();

    /**
     * The maximum number of times to retry an individual test.
     * <p>
     * This setting defaults to {@code 0}, which results in no retries.
     * Any value less than 1 disables retrying.
     *
     * @return the maximum number of times to retry an individual test
     * @since 9.10.0
     */
    @Internal
    Property<Integer> getMaxRetries();

    /**
     * The maximum number of test failures that are allowed before retrying is disabled.
     * <p>
     * The count applies to each round of test execution.
     * For example, if maxFailures is 5 and 4 tests initially fail and then 3 again on retry,
     * this will not be considered too many failures and retrying will continue (if maxRetries {@literal >} 1).
     * If 5 or more tests were to fail initially then no retry would be attempted.
     * <p>
     * This setting defaults to {@code 0}, which results in no limit.
     * Any value less than 1 results in no limit.
     *
     * @return the maximum number of test failures that are allowed before retrying is disabled
     * @since 9.10.0
     */
    @Internal
    Property<Integer> getMaxFailures();

    /**
     * The filter for specifying which tests may be retried.
     *
     * @since 9.10.0
     */
    @Nested
    Filter getFilter();

    /**
     * The filter for specifying which tests may be retried.
     *
     * @since 9.10.0
     */
    default void filter(Action<? super Filter> action) {
        action.execute(getFilter());
    }

    /**
     * A filter for specifying which tests may be retried.
     * <p>
     * By default, all tests are eligible for retrying.
     *
     * @since 9.10.0
     */
    @Incubating
    interface Filter {

        /**
         * The patterns used to include tests based on their class name.
         * <p>
         * The pattern string matches against qualified class names.
         * It may contain '*' characters, which match zero or more of any character.
         * <p>
         * A class name only has to match one pattern to be included.
         * <p>
         * If no patterns are specified, all classes (that also meet other configured filters) will be included.
         *
         * @since 9.10.0
         */
        @Internal
        SetProperty<String> getIncludeClasses();

        /**
         * The patterns used to include tests based on their class level annotations.
         * <p>
         * The pattern string matches against the qualified class names of a test class's annotations.
         * It may contain '*' characters, which match zero or more of any character.
         * <p>
         * A class need only have one annotation matching any of the patterns to be included.
         * <p>
         * Annotations present on super classes that are {@code @Inherited} are considered when inspecting subclasses.
         * <p>
         * If no patterns are specified, all classes (that also meet other configured filters) will be included.
         *
         * @since 9.10.0
         */
        @Internal
        SetProperty<String> getIncludeAnnotationClasses();

        /**
         * The patterns used to exclude tests based on their class name.
         * <p>
         * The pattern string matches against qualified class names.
         * It may contain '*' characters, which match zero or more of any character.
         * <p>
         * A class name only has to match one pattern to be excluded.
         * <p>
         * If no patterns are specified, all classes (that also meet other configured filters) will be included.
         *
         * @since 9.10.0
         */
        @Internal
        SetProperty<String> getExcludeClasses();

        /**
         * The patterns used to exclude tests based on their class level annotations.
         * <p>
         * The pattern string matches against the qualified class names of a test class's annotations.
         * It may contain '*' characters, which match zero or more of any character.
         * <p>
         * A class need only have one annotation matching any of the patterns to be excluded.
         * <p>
         * Annotations present on super classes that are {@code @Inherited} are considered when inspecting subclasses.
         * <p>
         * If no patterns are specified, all classes (that also meet other configured filters) will be included.
         *
         * @since 9.10.0
         */
        @Internal
        SetProperty<String> getExcludeAnnotationClasses();

    }

    /**
     * The set of criteria specifying which test classes must be retried as a whole unit
     * if retries are enabled and the test class passes the configured {@linkplain TestRetryTaskExtension#getFilter filter}.
     *
     * @since 9.10.0
     */
    @Nested
    ClassRetryCriteria getClassRetry();

    /**
     * The set of criteria specifying which test classes must be retried as a whole unit
     * if retries are enabled and the test class passes the configured {@linkplain TestRetryTaskExtension#getFilter filter}.
     *
     * @since 9.10.0
     */
    default void classRetry(Action<? super ClassRetryCriteria> action) {
        action.execute(getClassRetry());
    }

    /**
     * The set of criteria specifying which test classes must be retried as a whole unit
     * if retries are enabled and the test class passes the configured {@linkplain TestRetryTaskExtension#getFilter filter}.
     *
     * @since 9.10.0
     */
    @Incubating
    interface ClassRetryCriteria {

        /**
         * The patterns used to include tests based on their class name.
         * <p>
         * The pattern string matches against qualified class names.
         * It may contain '*' characters, which match zero or more of any character.
         * <p>
         * A class name only has to match one pattern to be included.
         *
         * @since 9.10.0
         */
        @Internal
        SetProperty<String> getIncludeClasses();

        /**
         * The patterns used to include tests based on their class level annotations.
         * <p>
         * The pattern string matches against the qualified class names of a test class's annotations.
         * It may contain '*' characters, which match zero or more of any character.
         * <p>
         * A class need only have one annotation matching any of the patterns to be included.
         * <p>
         * Annotations present on super classes that are {@code @Inherited} are considered when inspecting subclasses.
         * <p>
         * In projects that apply a JVM plugin, this initially contains the annotations
         * {@code spock.lang.Stepwise}, {@code com.gradle.develocity.testing.annotations.ClassRetry} and {@code com.gradle.enterprise.testing.annotations.ClassRetry}.
         * Adding a pattern keeps them, setting the patterns replaces them.
         *
         * @since 9.10.0
         */
        @Internal
        SetProperty<String> getIncludeAnnotationClasses();

    }

}
