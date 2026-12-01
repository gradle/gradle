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

import org.gradle.api.internal.tasks.testing.TestCompleteEvent;
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.TestStartEvent;
import org.gradle.api.tasks.testing.TestFailure;
import org.gradle.api.tasks.testing.TestMetadataEvent;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.api.tasks.testing.TestResult;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * SPIKE: port of the external plugin's {@code RetryTestResultProcessor}, reduced to what JUnit / JUnit Platform need.
 * Skipped: TestNG and Spock specifics, annotation based filters, synthetic "passed" events for lifecycle failures.
 */
final class RetryTestResultProcessor implements TestResultProcessor {

    static final Set<String> LIFECYCLE_FAILURE_TEST_NAMES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "classMethod", "executionError", "initializationError", "unnecessary Mockito stubbings"
    )));

    private final TestResultProcessor delegate;
    private final ClassNameGlobs includeClasses;
    private final ClassNameGlobs excludeClasses;
    private final ClassNameGlobs classRetryIncludeClasses;
    private final int maxFailures;
    private final boolean failOnSkippedAfterRetry;

    private boolean lastRetry;
    private boolean hasRetryFilteredFailures;

    private final Map<Object, TestDescriptorInternal> activeDescriptorsById = new HashMap<>();
    private final Map<Object, Object> parentIdByDescriptorId = new HashMap<>();
    private final Set<String> testClassesSeenInCurrentRound = new HashSet<>();
    private TestNames currentRoundFailedTests = new TestNames();
    private TestNames previousRoundFailedTests = new TestNames();

    @Nullable
    private Object rootTestDescriptorId;
    @Nullable
    private TestCompleteEvent rootCompleteEvent;

    RetryTestResultProcessor(
        TestResultProcessor delegate,
        ClassNameGlobs includeClasses,
        ClassNameGlobs excludeClasses,
        ClassNameGlobs classRetryIncludeClasses,
        int maxFailures,
        boolean failOnSkippedAfterRetry
    ) {
        this.delegate = delegate;
        this.includeClasses = includeClasses;
        this.excludeClasses = excludeClasses;
        this.classRetryIncludeClasses = classRetryIncludeClasses;
        this.maxFailures = maxFailures;
        this.failOnSkippedAfterRetry = failOnSkippedAfterRetry;
    }

    void close() {
        if (rootCompleteEvent != null && rootTestDescriptorId != null) {
            delegate.completed(rootTestDescriptorId, rootCompleteEvent);
            rootTestDescriptorId = null;
            rootCompleteEvent = null;
        }
    }

    @Override
    public void started(TestDescriptorInternal descriptor, TestStartEvent testStartEvent) {
        if (rootTestDescriptorId == null) {
            rootTestDescriptorId = descriptor.getId();
            activeDescriptorsById.put(descriptor.getId(), descriptor);
            delegate.started(descriptor, testStartEvent);
        } else if (!descriptor.getId().equals(rootTestDescriptorId)) {
            activeDescriptorsById.put(descriptor.getId(), descriptor);
            if (testStartEvent.getParentId() != null) {
                parentIdByDescriptorId.put(descriptor.getId(), testStartEvent.getParentId());
            }
            String className = descriptor.getClassName();
            if (className != null && !className.isEmpty()) {
                testClassesSeenInCurrentRound.add(className);
            }
            delegate.started(descriptor, testStartEvent);
        }
    }

    @Override
    public void completed(Object testId, TestCompleteEvent testCompleteEvent) {
        if (testId.equals(rootTestDescriptorId)) {
            if (currentRoundFailedTests.isEmpty() && !previousRoundFailedTests.isEmpty()) {
                // failures that cannot be attributed to a class are not expected to be seen again
                previousRoundFailedTests.remove("", name -> true);
            }
            if (lastRun()) {
                rootCompleteEvent = null;
            } else {
                // swallow, the root is completed after the last round
                rootCompleteEvent = testCompleteEvent;
                return;
            }
        } else {
            TestDescriptorInternal descriptor = activeDescriptorsById.remove(testId);
            if (descriptor != null && descriptor.getClassName() != null) {
                String className = descriptor.getClassName();
                String name = descriptor.getName();

                boolean failedInPreviousRound = previousRoundFailedTests.remove(className, name);
                if (failedInPreviousRound && testCompleteEvent.getResultType() == TestResult.ResultType.SKIPPED && failOnSkippedAfterRetry) {
                    addRetry(descriptor);
                }

                // A lifecycle failure does not guarantee that the methods that failed previously are executed again.
                // The whole class is retried in that case, so forget method level failures of the previous round.
                if (isLifecycleFailure(name)) {
                    previousRoundFailedTests.remove(className, n -> true);
                }
                if (className.equals(name)) {
                    // class completed: lifecycle failures of the previous round have no descriptor of their own to be seen again
                    previousRoundFailedTests.remove(className, RetryTestResultProcessor::isLifecycleFailure);
                }
            }
        }
        delegate.completed(testId, testCompleteEvent);
    }

    @Override
    public void output(Object testId, TestOutputEvent testOutputEvent) {
        delegate.output(testId, testOutputEvent);
    }

    @Override
    public void published(Object testId, TestMetadataEvent keyValueEvent) {
        delegate.published(testId, keyValueEvent);
    }

    @Override
    public void failure(Object testId, TestFailure result) {
        // Assumption failures are reported as failures of skipped tests and must not cause a retry.
        if (!result.getDetails().isAssumptionFailure()) {
            TestDescriptorInternal descriptor = activeDescriptorsById.get(testId);
            if (descriptor != null) {
                String className = descriptor.getClassName();
                if (className != null && !className.isEmpty()) {
                    if (canRetry(className)) {
                        addRetry(descriptor);
                    } else {
                        hasRetryFilteredFailures = true;
                    }
                } else if (isLifecycleFailure(descriptor.getName())) {
                    addRetry(descriptor);
                }
            }
        }
        delegate.failure(testId, result);
    }

    private static boolean isLifecycleFailure(String name) {
        return LIFECYCLE_FAILURE_TEST_NAMES.contains(name);
    }

    private boolean canRetry(String className) {
        if (!includeClasses.isEmpty() && !includeClasses.anyMatch(className)) {
            return false;
        }
        return !excludeClasses.anyMatch(className);
    }

    private void addRetry(TestDescriptorInternal descriptor) {
        Optional<TestDescriptorInternal> classToRetry = firstClassMatchingClassRetryFilter(descriptor);
        if (classToRetry.isPresent()) {
            currentRoundFailedTests.addClass(classToRetry.get().getClassName());
        } else {
            currentRoundFailedTests.add(descriptor.getClassName(), descriptor.getName());
        }
    }

    private Optional<TestDescriptorInternal> firstClassMatchingClassRetryFilter(TestDescriptorInternal descriptor) {
        Object parentId = parentIdByDescriptorId.get(descriptor.getId());
        if (parentId == null) {
            return Optional.empty();
        }
        TestDescriptorInternal parentDescriptor = activeDescriptorsById.get(parentId);
        if (parentDescriptor == null) {
            return Optional.empty();
        }
        Optional<TestDescriptorInternal> parentClassToRetryEntirely = firstClassMatchingClassRetryFilter(parentDescriptor);
        if (parentClassToRetryEntirely.isPresent()) {
            return parentClassToRetryEntirely;
        }
        String className = descriptor.getClassName();
        if (className != null && classRetryIncludeClasses.anyMatch(className)) {
            return Optional.of(descriptor);
        }
        return Optional.empty();
    }

    boolean lastRun() {
        return currentRoundFailedTests.isEmpty()
            || !previousRoundFailedTests.isEmpty()
            || lastRetry
            || (maxFailures > 0 && currentRoundFailedTests.size() >= maxFailures);
    }

    TestNames getFailedTests() {
        return currentRoundFailedTests;
    }

    TestNames getNonRetriedTests() {
        return previousRoundFailedTests;
    }

    boolean hasRetryFilteredFailures() {
        return hasRetryFilteredFailures;
    }

    Set<String> getTestClassesSeenInCurrentRound() {
        return testClassesSeenInCurrentRound;
    }

    void reset(boolean lastRetry) {
        if (lastRun()) {
            throw new IllegalStateException("processor has completed");
        }
        this.lastRetry = lastRetry;
        this.testClassesSeenInCurrentRound.clear();
        this.previousRoundFailedTests = currentRoundFailedTests;
        this.currentRoundFailedTests = new TestNames();
        this.activeDescriptorsById.clear();
        this.parentIdByDescriptorId.clear();
    }
}
