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

import org.gradle.api.internal.tasks.testing.JvmTestExecutionSpec;
import org.gradle.api.internal.tasks.testing.TestExecuter;
import org.gradle.api.internal.tasks.testing.TestFramework;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter;
import org.gradle.api.internal.tasks.testing.junit.JUnitTestFramework;
import org.gradle.api.internal.tasks.testing.junitplatform.JUnitPlatformTestFramework;
import org.gradle.api.tasks.testing.TestRetrySpec;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * SPIKE: port of the external plugin's {@code RetryTestExecuter}. Instead of flipping {@code ignoreFailures} on the task,
 * it records a verdict that the {@code Test} task consults.
 */
public final class RetryTestExecuter implements TestExecuter<JvmTestExecutionSpec> {

    private static final Logger LOGGER = LoggerFactory.getLogger(RetryTestExecuter.class);
    private static final Pattern PARAMETERIZED_SUFFIX_PATTERN = Pattern.compile("(?:\\([^)]*?\\))?(?:\\[[^]]*?])*$");

    private final TestRetrySpec retry;
    private final TestExecuter<JvmTestExecutionSpec> delegate;

    private boolean failuresResolvedByRetry;
    @Nullable
    private TestNames nonRetriedTests;

    public RetryTestExecuter(TestRetrySpec retry, TestExecuter<JvmTestExecutionSpec> delegate) {
        this.retry = retry;
        this.delegate = delegate;
    }

    @Override
    public void execute(JvmTestExecutionSpec spec, TestResultProcessor testResultProcessor) {
        int maxRetries = retry.getMaxRetries().get();
        TestFramework testFramework = spec.getTestFramework();
        if (maxRetries <= 0) {
            delegate.execute(spec, testResultProcessor);
            return;
        }
        if (!(testFramework instanceof JUnitPlatformTestFramework || testFramework instanceof JUnitTestFramework)) {
            // SPIKE: TestNG is not ported
            LOGGER.warn("Test retry requested for task {} with unsupported test framework {} - failing tests will not be retried", spec.getIdentityPath(), testFramework.getClass().getName());
            delegate.execute(spec, testResultProcessor);
            return;
        }
        TestRetrySpec.Filter filter = retry.getFilter();
        TestRetrySpec.ClassRetryCriteria classRetry = retry.getClassRetry();
        if (!filter.getIncludeAnnotationClasses().get().isEmpty() || !filter.getExcludeAnnotationClasses().get().isEmpty() || !classRetry.getIncludeAnnotationClasses().get().isEmpty()) {
            // SPIKE: annotation based filters are not ported
            LOGGER.warn("Annotation based test retry filters are not supported by this prototype and are ignored for task {}", spec.getIdentityPath());
        }
        boolean failOnPassedAfterRetry = retry.getFailOnPassedAfterRetry().get();

        RetryTestResultProcessor processor = new RetryTestResultProcessor(
            testResultProcessor,
            new ClassNameGlobs(filter.getIncludeClasses().get()),
            new ClassNameGlobs(filter.getExcludeClasses().get()),
            new ClassNameGlobs(classRetry.getIncludeClasses().get()),
            retry.getMaxFailures().get(),
            retry.getFailOnSkippedAfterRetry().get()
        );

        int retryCount = 0;
        JvmTestExecutionSpec roundSpec = spec;
        try {
            while (true) {
                delegate.execute(roundSpec, processor);
                if (!processor.getNonRetriedTests().isEmpty()) {
                    nonRetriedTests = processor.getNonRetriedTests();
                    break;
                } else if (processor.getFailedTests().isEmpty()) {
                    if (retryCount > 0 && !processor.hasRetryFilteredFailures() && !failOnPassedAfterRetry) {
                        failuresResolvedByRetry = true;
                    }
                    break;
                } else if (processor.lastRun()) {
                    break;
                } else {
                    DefaultTestFilter retryFilter = createRetryFilter(processor.getFailedTests(), processor.getTestClassesSeenInCurrentRound());
                    roundSpec = spec.copyWithTestFramework(testFramework.copyWithFilters(retryFilter));
                    processor.reset(++retryCount == maxRetries);
                }
            }
        } finally {
            processor.close();
        }
    }

    private static DefaultTestFilter createRetryFilter(TestNames failedTests, Set<String> testClassesSeenInCurrentRound) {
        DefaultTestFilter filter = new DefaultTestFilter();
        for (Map.Entry<String, Set<String>> entry : failedTests.asMap().entrySet()) {
            String className = entry.getKey();
            Set<String> tests = entry.getValue();
            if (tests.isEmpty()) {
                filter.includeTestsMatching(className);
            } else if (tests.stream().anyMatch(RetryTestResultProcessor.LIFECYCLE_FAILURE_TEST_NAMES::contains)) {
                if (className.isEmpty()) {
                    testClassesSeenInCurrentRound.forEach(filter::includeTestsMatching);
                } else {
                    filter.includeTestsMatching(className);
                }
            } else {
                for (String name : tests) {
                    // strips trailing "(params)" and "[index]" suffixes so parameterized and dynamic tests are selected by method
                    filter.includeTest(className, PARAMETERIZED_SUFFIX_PATTERN.matcher(name).replaceAll(""));
                    filter.includeTest(className, name);
                }
            }
        }
        return filter;
    }

    /**
     * Whether all failures of the initial round passed on retry, and the task should therefore not fail.
     *
     * @throws IllegalStateException when some failed tests were unexpectedly not executed again
     */
    public boolean isFailuresResolvedByRetry() {
        if (nonRetriedTests != null) {
            throw new IllegalStateException("The following test methods could not be retried, which is unexpected:" +
                nonRetriedTests.asMap().entrySet().stream()
                    .flatMap(entry -> entry.getValue().stream().map(methodName -> "   " + entry.getKey() + "#" + methodName))
                    .collect(Collectors.joining("\n", "\n", "\n")));
        }
        return failuresResolvedByRetry;
    }

    @Override
    public void stopNow() {
        delegate.stopNow();
    }
}
