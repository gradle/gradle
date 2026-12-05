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

package org.gradle.api.tasks.testing.logging;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the {@link TestLoggingContainer} of a test task.
 *
 * <p>As {@link TestLoggingContainer} does, the properties of this object are those of the {@code LIFECYCLE} log level.
 * The other log levels have their own lazy properties.</p>
 *
 * @see org.gradle.api.tasks.testing.AbstractTestTaskParameters#getTestLogging()
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface TestLoggingContainerParameters extends TestLoggingParameters {

    /**
     * The lazy properties for the {@code DEBUG} log level.
     *
     * @see TestLoggingContainer#getDebug()
     * @since 10.0.0
     */
    TestLoggingParameters getDebug();

    /**
     * Configures the lazy properties for the {@code DEBUG} log level.
     *
     * @see TestLoggingContainer#debug(Action)
     * @since 10.0.0
     */
    default void debug(Action<? super TestLoggingParameters> action) {
        action.execute(getDebug());
    }

    /**
     * The lazy properties for the {@code INFO} log level.
     *
     * @see TestLoggingContainer#getInfo()
     * @since 10.0.0
     */
    TestLoggingParameters getInfo();

    /**
     * Configures the lazy properties for the {@code INFO} log level.
     *
     * @see TestLoggingContainer#info(Action)
     * @since 10.0.0
     */
    default void info(Action<? super TestLoggingParameters> action) {
        action.execute(getInfo());
    }

    /**
     * The lazy properties for the {@code LIFECYCLE} log level. This is this object itself.
     *
     * @see TestLoggingContainer#getLifecycle()
     * @since 10.0.0
     */
    default TestLoggingParameters getLifecycle() {
        return this;
    }

    /**
     * Configures the lazy properties for the {@code LIFECYCLE} log level.
     *
     * @see TestLoggingContainer#lifecycle(Action)
     * @since 10.0.0
     */
    default void lifecycle(Action<? super TestLoggingParameters> action) {
        action.execute(getLifecycle());
    }

    /**
     * The lazy properties for the {@code WARN} log level.
     *
     * @see TestLoggingContainer#getWarn()
     * @since 10.0.0
     */
    TestLoggingParameters getWarn();

    /**
     * Configures the lazy properties for the {@code WARN} log level.
     *
     * @see TestLoggingContainer#warn(Action)
     * @since 10.0.0
     */
    default void warn(Action<? super TestLoggingParameters> action) {
        action.execute(getWarn());
    }

    /**
     * The lazy properties for the {@code QUIET} log level.
     *
     * @see TestLoggingContainer#getQuiet()
     * @since 10.0.0
     */
    TestLoggingParameters getQuiet();

    /**
     * Configures the lazy properties for the {@code QUIET} log level.
     *
     * @see TestLoggingContainer#quiet(Action)
     * @since 10.0.0
     */
    default void quiet(Action<? super TestLoggingParameters> action) {
        action.execute(getQuiet());
    }

    /**
     * The lazy properties for the {@code ERROR} log level.
     *
     * @see TestLoggingContainer#getError()
     * @since 10.0.0
     */
    TestLoggingParameters getError();

    /**
     * Configures the lazy properties for the {@code ERROR} log level.
     *
     * @see TestLoggingContainer#error(Action)
     * @since 10.0.0
     */
    default void error(Action<? super TestLoggingParameters> action) {
        action.execute(getError());
    }
}
