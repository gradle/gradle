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

package org.gradle.api.tasks.testing.logging.v2;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.tasks.Internal;

/**
 * The test logging options of each log level. The options of this object itself are those of {@link LogLevel#LIFECYCLE}.
 *
 * <p>Each level has its own defaults: {@code LIFECYCLE} logs failed tests with a short exception format,
 * {@code INFO} also logs skipped tests and the standard streams, and {@code DEBUG} logs all events.</p>
 *
 * @since 10.0.0
 */
@Incubating
public interface TestLoggingContainer extends TestLogging {

    /**
     * The options of {@link LogLevel#DEBUG}.
     *
     * @since 10.0.0
     */
    @Internal
    TestLogging getDebug();

    /**
     * Configures the options of {@link LogLevel#DEBUG}.
     *
     * @since 10.0.0
     */
    void debug(Action<? super TestLogging> action);

    /**
     * The options of {@link LogLevel#INFO}.
     *
     * @since 10.0.0
     */
    @Internal
    TestLogging getInfo();

    /**
     * Configures the options of {@link LogLevel#INFO}.
     *
     * @since 10.0.0
     */
    void info(Action<? super TestLogging> action);

    /**
     * The options of {@link LogLevel#LIFECYCLE}.
     *
     * @since 10.0.0
     */
    @Internal
    TestLogging getLifecycle();

    /**
     * Configures the options of {@link LogLevel#LIFECYCLE}.
     *
     * @since 10.0.0
     */
    void lifecycle(Action<? super TestLogging> action);

    /**
     * The options of {@link LogLevel#WARN}.
     *
     * @since 10.0.0
     */
    @Internal
    TestLogging getWarn();

    /**
     * Configures the options of {@link LogLevel#WARN}.
     *
     * @since 10.0.0
     */
    void warn(Action<? super TestLogging> action);

    /**
     * The options of {@link LogLevel#QUIET}.
     *
     * @since 10.0.0
     */
    @Internal
    TestLogging getQuiet();

    /**
     * Configures the options of {@link LogLevel#QUIET}.
     *
     * @since 10.0.0
     */
    void quiet(Action<? super TestLogging> action);

    /**
     * The options of {@link LogLevel#ERROR}.
     *
     * @since 10.0.0
     */
    @Internal
    TestLogging getError();

    /**
     * Configures the options of {@link LogLevel#ERROR}.
     *
     * @since 10.0.0
     */
    void error(Action<? super TestLogging> action);

    /**
     * The options of the given log level.
     *
     * @since 10.0.0
     */
    TestLogging get(LogLevel level);
}
