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

package org.gradle.process;

import org.jspecify.annotations.NullMarked;

/**
 * Represents the result of running an external process.
 * @since 0.9
 */
@NullMarked
public interface ExecResult {
    /**
     * Returns the exit value of the process.
     * @since 0.9
     */
    int getExitValue();

    /**
     * Throws a {@link ProcessExecutionException} if the process exited with a non-zero exit value.
     *
     * @return this
     * @throws ProcessExecutionException if the process exited with a non-zero exit value
     * @since 0.9
     */
    ExecResult assertNormalExitValue() throws ProcessExecutionException;

    /**
     * Re-throws any failure executing this process.
     *
     * @return this
     * @throws ProcessExecutionException the execution failure
     * @since 0.9
     */
    ExecResult rethrowFailure() throws ProcessExecutionException;
}
