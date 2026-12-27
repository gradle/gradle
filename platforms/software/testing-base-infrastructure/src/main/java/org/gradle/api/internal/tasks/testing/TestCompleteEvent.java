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

package org.gradle.api.internal.tasks.testing;

import org.gradle.api.tasks.testing.TestResult;
import org.gradle.internal.scan.UsedByScanPlugin;
import org.jspecify.annotations.Nullable;

@UsedByScanPlugin
public class TestCompleteEvent {
    private final long endTime;
    private final TestResult.ResultType resultType;
    private final boolean childFailuresResolved;
    private final boolean retried;

    @UsedByScanPlugin("test-distribution")
    public TestCompleteEvent(long endTime) {
        this(endTime, null);
    }

    @UsedByScanPlugin("test-distribution")
    public TestCompleteEvent(long endTime, TestResult.ResultType resultType) {
        this(endTime, resultType, false, false);
    }

    private TestCompleteEvent(long endTime, TestResult.@Nullable ResultType resultType, boolean childFailuresResolved, boolean retried) {
        this.endTime = endTime;
        this.resultType = resultType;
        this.childFailuresResolved = childFailuresResolved;
        this.retried = retried;
    }

    /**
     * Creates an event that completes a composite test whose failed children do not fail it,
     * for example because the tests that failed passed when they ran again.
     */
    public static TestCompleteEvent withChildFailuresResolved(long endTime) {
        return new TestCompleteEvent(endTime, null, true, false);
    }

    /**
     * Returns a copy of this event that marks the completed test as executed by a retry of the built-in test retry.
     */
    public TestCompleteEvent asRetried() {
        return new TestCompleteEvent(endTime, resultType, childFailuresResolved, true);
    }

    /**
     * Whether the completed test was executed by a retry of the built-in test retry.
     *
     * @see TestResult#isRetried()
     */
    public boolean isRetried() {
        return retried;
    }

    /**
     * Whether the failures of the children of the completed test do not fail the test.
     */
    public boolean isChildFailuresResolved() {
        return childFailuresResolved;
    }

    public long getEndTime() {
        return endTime;
    }

    public TestResult.@Nullable ResultType getResultType() {
        return resultType;
    }

    @Override
    public String toString() {
        return "complete(" + resultType + (retried ? ", retried" : "") + ")=" + endTime;
    }
}
