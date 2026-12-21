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

package org.gradle.api.internal.tasks.testing.logging;

import org.gradle.api.Action;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;
import org.gradle.api.tasks.testing.logging.v2.TestLogging;
import org.gradle.api.tasks.testing.logging.v2.TestLoggingContainer;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.util.EnumSet;

@NullMarked
public class DefaultLazyTestLoggingContainer implements TestLoggingContainer {
    private final TestLogging debug;
    private final TestLogging info;
    private final TestLogging lifecycle;
    private final TestLogging warn;
    private final TestLogging quiet;
    private final TestLogging error;

    @Inject
    public DefaultLazyTestLoggingContainer(ObjectFactory objects) {
        debug = objects.newInstance(DefaultLazyTestLogging.class);
        info = objects.newInstance(DefaultLazyTestLogging.class);
        lifecycle = objects.newInstance(DefaultLazyTestLogging.class);
        warn = objects.newInstance(DefaultLazyTestLogging.class);
        quiet = objects.newInstance(DefaultLazyTestLogging.class);
        error = objects.newInstance(DefaultLazyTestLogging.class);

        lifecycle.getEvents().convention(EnumSet.of(TestLogEvent.FAILED));
        lifecycle.getExceptionFormat().convention(TestExceptionFormat.SHORT);

        info.getEvents().convention(EnumSet.of(TestLogEvent.FAILED, TestLogEvent.SKIPPED, TestLogEvent.STANDARD_OUT, TestLogEvent.STANDARD_ERROR));

        debug.getEvents().convention(EnumSet.allOf(TestLogEvent.class));
        debug.getMinGranularity().convention(0);
        debug.getStackTraceFilters().convention(EnumSet.noneOf(TestStackTraceFilter.class));
    }

    @Override
    public TestLogging getDebug() {
        return debug;
    }

    @Override
    public void debug(Action<? super TestLogging> action) {
        action.execute(debug);
    }

    @Override
    public TestLogging getInfo() {
        return info;
    }

    @Override
    public void info(Action<? super TestLogging> action) {
        action.execute(info);
    }

    @Override
    public TestLogging getLifecycle() {
        return lifecycle;
    }

    @Override
    public void lifecycle(Action<? super TestLogging> action) {
        action.execute(lifecycle);
    }

    @Override
    public TestLogging getWarn() {
        return warn;
    }

    @Override
    public void warn(Action<? super TestLogging> action) {
        action.execute(warn);
    }

    @Override
    public TestLogging getQuiet() {
        return quiet;
    }

    @Override
    public void quiet(Action<? super TestLogging> action) {
        action.execute(quiet);
    }

    @Override
    public TestLogging getError() {
        return error;
    }

    @Override
    public void error(Action<? super TestLogging> action) {
        action.execute(error);
    }

    @Override
    public TestLogging get(LogLevel level) {
        switch (level) {
            case DEBUG:
                return debug;
            case INFO:
                return info;
            case LIFECYCLE:
                return lifecycle;
            case WARN:
                return warn;
            case QUIET:
                return quiet;
            case ERROR:
                return error;
            default:
                throw new IllegalArgumentException("Unknown log level " + level);
        }
    }

    @Override
    public SetProperty<TestLogEvent> getEvents() {
        return lifecycle.getEvents();
    }

    @Override
    public Property<Integer> getMinGranularity() {
        return lifecycle.getMinGranularity();
    }

    @Override
    public Property<Integer> getMaxGranularity() {
        return lifecycle.getMaxGranularity();
    }

    @Override
    public Property<Integer> getDisplayGranularity() {
        return lifecycle.getDisplayGranularity();
    }

    @Override
    public Property<Boolean> getShowExceptions() {
        return lifecycle.getShowExceptions();
    }

    @Override
    public Property<Boolean> getShowCauses() {
        return lifecycle.getShowCauses();
    }

    @Override
    public Property<Boolean> getShowStackTraces() {
        return lifecycle.getShowStackTraces();
    }

    @Override
    public Property<TestExceptionFormat> getExceptionFormat() {
        return lifecycle.getExceptionFormat();
    }

    @Override
    public SetProperty<TestStackTraceFilter> getStackTraceFilters() {
        return lifecycle.getStackTraceFilters();
    }

    @Override
    public void events(Object... events) {
        lifecycle.events(events);
    }

    @Override
    public Property<Boolean> getShowStandardStreams() {
        return lifecycle.getShowStandardStreams();
    }

    @Override
    public void stackTraceFilters(Object... stackTraces) {
        lifecycle.stackTraceFilters(stackTraces);
    }
}
