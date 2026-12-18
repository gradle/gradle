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

package org.gradle.execution.plan;

import org.jspecify.annotations.NullMarked;

@NullMarked
final class Failures {
    private Failures() {
    }

    /**
     * Rethrows the given failure itself, also when it is a checked exception, so that callers see the same object as the code that caught it.
     * Declares a return type so that callers can write {@code throw rethrow(failure)}.
     */
    static RuntimeException rethrow(Throwable failure) {
        Failures.<RuntimeException>sneakyThrow(failure);
        throw new AssertionError("unreachable");
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneakyThrow(Throwable failure) throws T {
        throw (T) failure;
    }

    /**
     * Whether the failure must end the build right away, instead of becoming the result of the work that failed.
     */
    static boolean isFatal(Throwable failure) {
        return failure instanceof VirtualMachineError && !(failure instanceof StackOverflowError);
    }
}
