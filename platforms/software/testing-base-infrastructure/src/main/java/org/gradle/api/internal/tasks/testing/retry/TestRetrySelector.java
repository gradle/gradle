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

import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Whether and how a failed test is selected when it is retried. Each test failure has a selector.
 *
 * <p>A test worker creates the selector, see {@link TestRetrySelectorResolver}. The selector says all that the build process needs to run the test again:
 * the build process only groups the selectors of a round by the class that a test worker processes.</p>
 */
public final class TestRetrySelector {

    private static final TestRetrySelector NOT_RETRYABLE = new TestRetrySelector(false, false, null, Collections.<String>emptySet(), null);
    private static final TestRetrySelector ALL_TESTS = new TestRetrySelector(true, true, null, Collections.<String>emptySet(), null);

    private final boolean retryable;
    private final boolean allTests;
    @Nullable
    private final String rootClassName;
    private final Set<String> includedTests;
    @Nullable
    private final String uniqueId;

    private TestRetrySelector(boolean retryable, boolean allTests, @Nullable String rootClassName, Set<String> includedTests, @Nullable String uniqueId) {
        this.retryable = retryable;
        this.allTests = allTests;
        this.rootClassName = rootClassName;
        this.includedTests = Collections.unmodifiableSet(new LinkedHashSet<String>(includedTests));
        this.uniqueId = uniqueId;
    }

    /**
     * The failed test must not be retried, and its failure is never resolved by a retry.
     * This is also the selector of a failure that is not the failure of a test, such as the failure of a test worker.
     */
    public static TestRetrySelector notRetryable() {
        return NOT_RETRYABLE;
    }

    /**
     * All tests run again, because the failure cannot be attributed to some of them.
     */
    public static TestRetrySelector allTests() {
        return ALL_TESTS;
    }

    /**
     * Some tests run again.
     *
     * @param rootClassName the name of the test class that a test worker processes to run the tests, which is the outermost class when the tests are part of
     * a nested class or of a class of a suite. {@code null} when the tests are not part of a class, such as tests that are defined by a file.
     * @param includedTests the test name patterns that select the tests
     * @param uniqueId the unique identifier for the test framework of the failed test, when the test framework can select exactly this test by it
     */
    public static TestRetrySelector tests(@Nullable String rootClassName, Set<String> includedTests, @Nullable String uniqueId) {
        return new TestRetrySelector(true, false, rootClassName, includedTests, uniqueId);
    }

    public boolean isRetryable() {
        return retryable;
    }

    public boolean isAllTests() {
        return allTests;
    }

    @Nullable
    public String getRootClassName() {
        return rootClassName;
    }

    public Set<String> getIncludedTests() {
        return includedTests;
    }

    @Nullable
    public String getUniqueId() {
        return uniqueId;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TestRetrySelector)) {
            return false;
        }
        TestRetrySelector that = (TestRetrySelector) o;
        return retryable == that.retryable
            && allTests == that.allTests
            && Objects.equals(rootClassName, that.rootClassName)
            && includedTests.equals(that.includedTests)
            && Objects.equals(uniqueId, that.uniqueId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(retryable, allTests, rootClassName, includedTests, uniqueId);
    }

    @Override
    public String toString() {
        if (!retryable) {
            return "not retryable";
        }
        if (allTests) {
            return "all tests";
        }
        return "tests " + includedTests + (rootClassName == null ? "" : " of " + rootClassName) + (uniqueId == null ? "" : " with unique id " + uniqueId);
    }
}
