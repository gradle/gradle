/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.failure;

import org.gradle.api.internal.tasks.testing.retry.TestRetrySelector;
import org.gradle.api.tasks.testing.TestFailure;
import org.jspecify.annotations.NullMarked;

/**
 * Interface implemented by classes which are responsible to transform between {@link Throwable} and {@link TestFailure}.
 *
 * @see DefaultThrowableToTestFailureMapper
 */
@NullMarked
public interface ThrowableToTestFailureMapper {
    /**
     * Creates a {@link TestFailure} from the given {@link Throwable}, for a failure that is not itself the failure of a test, such as the cause of a failure.
     */
    default TestFailure createFailure(Throwable throwable) {
        return createFailure(throwable, true, TestRetrySelector.notRetryable());
    }

    /**
     * Creates a {@link TestFailure} from the given {@link Throwable}.
     *
     * @param throwable the throwable to create a {@link TestFailure} from
     * @param isFailureDuringTest whether the throwable was thrown while executing a test (vs. other testing framework failures)
     * @param retrySelector how the failed test is selected when it is retried
     * @return the resulting failure
     */
    TestFailure createFailure(Throwable throwable, boolean isFailureDuringTest, TestRetrySelector retrySelector);
}
