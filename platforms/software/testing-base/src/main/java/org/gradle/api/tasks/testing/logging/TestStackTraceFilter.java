/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.tasks.testing.logging;

/**
 * Stack trace filters for test logging. Multiple filters can be combined.
 * @since 1.1
 */
public enum TestStackTraceFilter {
    // ordered by how much they filter
    /**
     * Retains only the stack frames of the test entry point.
     *
     * @since 1.1
     */
    ENTRY_POINT,
    /**
     * Truncates the stack trace after the entry point into the test class.
     *
     * @since 1.1
     */
    TRUNCATE,
    /**
     * Removes Groovy runtime and reflection stack frames.
     *
     * @since 1.1
     */
    GROOVY
}
