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

import org.gradle.api.Incubating;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Describes a test result.
 * @since 0.9
 */
public interface TestResult {
    /**
     * The final status of a test.
     * @since 0.9
     */
    enum ResultType {
        /**
         * The test succeeded.
         *
         * @since 0.9
         */
        SUCCESS,
        /**
         * The test failed.
         *
         * @since 0.9
         */
        FAILURE,
        /**
         * The test was skipped.
         *
         * @since 0.9
         */
        SKIPPED
    }

    /**
     * Returns the type of result.  Generally one wants it to be SUCCESS!
     *
     * @return The result type.
     * @since 0.9
     */
    ResultType getResultType();

    /**
     * If the test failed with an exception, this will be the exception.  Some test frameworks do not fail without an
     * exception (JUnit), so in those cases this method will never return null.
     *
     * @return The exception, if any, logged for this test.  If none, a null is returned.
     * @since 0.9
     */
    @Nullable
    Throwable getException();

    /**
     * If the test failed with any exceptions, this will contain the exceptions and a description of the failure types.
     *
     * @return The failures, if any, logged for this test. If none, an empty list is returned.
     * @see #getExceptions()
     * @since 7.6
     */
    @Incubating
    List<TestFailure> getFailures();

    /**
     * If the test failed with any exceptions, this will contain the exceptions.  Some test frameworks do not fail
     * without an exception (JUnit), so in those cases this method will never return an empty list.
     *
     * @return The exceptions, if any, logged for this test. If none, an empty list is returned.
     * @since 0.9
     */
    List<Throwable> getExceptions();

    /**
     * If the test failed with assumption violation, this will contain the failure.
     *
     * @return the failure, if any, logged for this test. If none, null is returned.
     *
     * @since 8.14
     */
    @Incubating
    @Nullable
    TestFailure getAssumptionFailure();

    /**
     * Returns the time when this test started execution.
     *
     * @return The start time, in milliseconds since the epoch.
     * @since 0.9
     */
    long getStartTime();

    /**
     * Returns the time when this test completed execution.
     *
     * @return The end t ime, in milliseconds since the epoch.
     * @since 0.9
     */
    long getEndTime();

    /**
     * Returns the total number of atomic tests executed for this test. This will return 1 if this test is itself an
     * atomic test.
     *
     * @return The number of tests, possibly 0
     * @since 0.9
     */
    long getTestCount();

    /**
     * Returns the number of successful atomic tests executed for this test.
     *
     * @return The number of tests, possibly 0
     * @since 0.9
     */
    long getSuccessfulTestCount();

    /**
     * Returns the number of failed atomic tests executed for this test.
     *
     * @return The number of tests, possibly 0
     * @since 0.9
     */
    long getFailedTestCount();

    /**
     * Returns the number of skipped atomic tests executed for this test.
     *
     * @return The number of tests, possibly 0
     * @since 0.9
     */
    long getSkippedTestCount();

    /**
     * Returns whether this test execution happened when Gradle's built-in test retry ran tests again after failures.
     *
     * <p>Every test that is executed by a retry is reported as retried, including tests that did not fail before but are run again because they are retried together with a failed test, for example the other tests of the same class.
     * The first execution of a test is never reported as retried.</p>
     *
     * <p>This is only {@code true} for atomic tests, never for composite tests such as test classes or suites.
     * Tests that are run again by other means, such as by a test retry plugin, are not reported as retried.</p>
     *
     * @return whether this test execution is a retry
     * @since 9.10.0
     */
    @Incubating
    default boolean isRetried() {
        return false;
    }
}
