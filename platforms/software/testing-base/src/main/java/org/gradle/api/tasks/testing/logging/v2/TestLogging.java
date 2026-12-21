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

import org.gradle.api.Incubating;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;

/**
 * Which test events are logged, and in how much detail.
 *
 * <p>Standard output and standard error are logged when {@link #getEvents()} contains {@link TestLogEvent#STANDARD_OUT} and {@link TestLogEvent#STANDARD_ERROR},
 * unless {@link #getShowStandardStreams()} is set.</p>
 *
 * @since 10.0.0
 */
@Incubating
public interface TestLogging {

    /**
     * The events to log.
     *
     * @since 10.0.0
     */
    @Internal
    SetProperty<TestLogEvent> getEvents();

    /**
     * Adds events to log. Accepts {@link TestLogEvent} values and their names, in any case.
     *
     * <p>Unlike {@code getEvents().add(...)}, this keeps the default events. For example, {@code events("passed")} still logs failed tests.</p>
     *
     * @since 10.0.0
     */
    void events(Object... events);

    /**
     * Whether standard output and standard error are logged.
     * True adds {@link TestLogEvent#STANDARD_OUT} and {@link TestLogEvent#STANDARD_ERROR} to the logged events, false removes them,
     * and when not set, {@link #getEvents()} decides alone.
     *
     * @since 10.0.0
     */
    @Internal
    Property<Boolean> getShowStandardStreams();

    /**
     * The minimum granularity of the events to log. 0 is the whole test run, -1 is the lowest granularity. Defaults to -1.
     *
     * @since 10.0.0
     */
    @Internal
    Property<Integer> getMinGranularity();

    /**
     * The maximum granularity of the events to log. -1 is the lowest granularity. Defaults to -1.
     *
     * @since 10.0.0
     */
    @Internal
    Property<Integer> getMaxGranularity();

    /**
     * The granularity of the name of the test to show with an event. -1 is the lowest granularity. Defaults to 2.
     *
     * @since 10.0.0
     */
    @Internal
    Property<Integer> getDisplayGranularity();

    /**
     * Whether exceptions of tests are logged. Defaults to true.
     *
     * @since 10.0.0
     */
    @Internal
    Property<Boolean> getShowExceptions();

    /**
     * Whether causes of the exceptions of tests are logged. Defaults to true.
     *
     * @since 10.0.0
     */
    @Internal
    Property<Boolean> getShowCauses();

    /**
     * Whether stack traces of the exceptions of tests are logged. Defaults to true.
     *
     * @since 10.0.0
     */
    @Internal
    Property<Boolean> getShowStackTraces();

    /**
     * The format of logged exceptions. Defaults to {@link TestExceptionFormat#FULL}.
     *
     * @since 10.0.0
     */
    @Internal
    Property<TestExceptionFormat> getExceptionFormat();

    /**
     * The filters of logged stack traces. Defaults to {@link TestStackTraceFilter#TRUNCATE}.
     *
     * @since 10.0.0
     */
    @Internal
    SetProperty<TestStackTraceFilter> getStackTraceFilters();

    /**
     * Adds filters of logged stack traces. Accepts {@link TestStackTraceFilter} values and their names, in any case.
     *
     * <p>Unlike {@code getStackTraceFilters().add(...)}, this keeps the default filters.</p>
     *
     * @since 10.0.0
     */
    void stackTraceFilters(Object... stackTraces);
}
