/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.api.logging.configuration;

/**
 * Specifies the detail to include in stacktraces.
 * @since 2.14
 */
public enum ShowStacktrace {
    /**
     * Stacktraces are only shown for internal exceptions.
     *
     * @since 2.14
     */
    INTERNAL_EXCEPTIONS,
    /**
     * Sanitized stacktraces are shown for all exceptions.
     *
     * @since 2.14
     */
    ALWAYS,
    /**
     * Full stacktraces are shown for all exceptions.
     *
     * @since 2.14
     */
    ALWAYS_FULL
}
