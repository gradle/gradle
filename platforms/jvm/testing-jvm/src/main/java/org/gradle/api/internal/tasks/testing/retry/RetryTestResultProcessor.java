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

package org.gradle.api.internal.tasks.testing.retry;

import org.gradle.api.internal.tasks.testing.DefaultTestFailure;
import org.gradle.api.internal.tasks.testing.TestCompleteEvent;
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.TestStartEvent;
import org.gradle.api.tasks.testing.TestFailure;
import org.gradle.api.tasks.testing.TestMetadataEvent;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.api.tasks.testing.TestResult;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Collects the retry selectors of the tests that fail in one round of test execution.
 * All events are passed on as they are, except that in a retry round the completion of every atomic test is marked as retried, see {@link TestCompleteEvent#asRetried()}.
 * Every atomic test that runs in a retry round is marked, as tests that did not fail can run again with a failed test, for example when the whole class is retried.
 *
 * <p>The test workers decide whether and how a failed test is selected when it is retried, and say so in the {@link TestRetrySelector} of the failure.
 * This processor does not interpret the tests or their failures.</p>
 *
 * <p>This processor is not thread-safe. The events must be delivered one at a time, and the results must only be read when the round has completed.
 * The processor that runs the test workers ensures this: it delivers the events of all test workers through one actor, which it stops when the round completes.</p>
 */
public final class RetryTestResultProcessor implements TestResultProcessor {

    private final TestResultProcessor delegate;
    private final Map<FailedTest, TestRetrySelector> previousRoundFailedTests;
    private final boolean failOnSkippedAfterRetry;
    private final boolean retryRound;

    private final Map<Object, TestDescriptorInternal> runningTests = new HashMap<>();
    private final Map<FailedTest, TestRetrySelector> failedTests = new LinkedHashMap<>();
    private boolean hasNonRetryableFailures;

    /**
     * @param previousRoundFailedTests the tests that failed in the previous round, as collected by the processor of that round. Empty for the first round.
     * @param failOnSkippedAfterRetry whether a test that failed in the previous round and is skipped in this round counts as failed
     * @param retryRound whether this round retries the tests of a previous round, so the atomic tests that complete in it are marked as retried
     */
    public RetryTestResultProcessor(TestResultProcessor delegate, Map<FailedTest, TestRetrySelector> previousRoundFailedTests, boolean failOnSkippedAfterRetry, boolean retryRound) {
        this.delegate = delegate;
        this.previousRoundFailedTests = previousRoundFailedTests;
        this.failOnSkippedAfterRetry = failOnSkippedAfterRetry;
        this.retryRound = retryRound;
    }

    /**
     * The tests that failed in this round and can be retried, with the selectors that select them for the next round.
     */
    public Map<FailedTest, TestRetrySelector> getFailedTests() {
        return Collections.unmodifiableMap(failedTests);
    }

    /**
     * Whether a test failed that must not be retried, or something failed that is not a test, such as a test worker.
     * Such a failure is never resolved by a retry.
     */
    public boolean hasNonRetryableFailures() {
        return hasNonRetryableFailures;
    }

    @Override
    public void started(TestDescriptorInternal descriptor, TestStartEvent testStartEvent) {
        runningTests.put(descriptor.getId(), descriptor);
        delegate.started(descriptor, testStartEvent);
    }

    @Override
    public void completed(Object testId, TestCompleteEvent testCompleteEvent) {
        TestDescriptorInternal descriptor = runningTests.remove(testId);
        if (descriptor != null && failOnSkippedAfterRetry && testCompleteEvent.getResultType() == TestResult.ResultType.SKIPPED) {
            // A test that failed and is skipped when it is retried has not passed, so it is selected again
            FailedTest test = new FailedTest(descriptor);
            TestRetrySelector previousSelector = previousRoundFailedTests.get(test);
            if (previousSelector != null) {
                failedTests.put(test, previousSelector);
            }
        }
        if (retryRound && descriptor != null && !descriptor.isComposite()) {
            testCompleteEvent = testCompleteEvent.asRetried();
        }
        delegate.completed(testId, testCompleteEvent);
    }

    @Override
    public void output(Object testId, TestOutputEvent testOutputEvent) {
        delegate.output(testId, testOutputEvent);
    }

    @Override
    public void published(Object testId, TestMetadataEvent event) {
        delegate.published(testId, event);
    }

    @Override
    public void failure(Object testId, TestFailure result) {
        // Assumption failures are reported as failures of skipped tests and must not cause a retry.
        if (!result.getDetails().isAssumptionFailure()) {
            TestRetrySelector selector = result instanceof DefaultTestFailure ? ((DefaultTestFailure) result).getRetrySelector() : TestRetrySelector.notRetryable();
            TestDescriptorInternal descriptor = runningTests.get(testId);
            if (selector.isRetryable() && descriptor != null) {
                failedTests.put(new FailedTest(descriptor), selector);
            } else {
                hasNonRetryableFailures = true;
            }
        }
        delegate.failure(testId, result);
    }

    /**
     * A test that failed, identified by the names that it is reported with. A test keeps these names when it runs again.
     */
    public static final class FailedTest {
        @Nullable
        private final String className;
        private final String name;

        private FailedTest(TestDescriptorInternal descriptor) {
            this.className = descriptor.getClassName();
            this.name = descriptor.getName();
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (!(o instanceof FailedTest)) {
                return false;
            }
            FailedTest that = (FailedTest) o;
            return Objects.equals(className, that.className) && name.equals(that.name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(className, name);
        }

        @Override
        public String toString() {
            return className == null ? name : className + "." + name;
        }
    }
}
