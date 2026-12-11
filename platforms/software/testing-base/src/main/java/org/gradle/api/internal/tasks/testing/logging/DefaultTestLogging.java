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

package org.gradle.api.internal.tasks.testing.logging;

import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.api.tasks.testing.logging.TestLoggingParameters;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.gradle.util.internal.GUtil.toEnum;
import static org.gradle.util.internal.GUtil.toEnumSet;

public class DefaultTestLogging implements TestLogging {
    private static final Set<TestLogEvent> STANDARD_STREAMS = EnumSet.of(TestLogEvent.STANDARD_OUT, TestLogEvent.STANDARD_ERROR);

    private final TestLoggingParameters parameters;

    @Inject
    public DefaultTestLogging(TestLoggingParameters parameters) {
        this.parameters = parameters;
        setDefault(parameters.getEvents(), EnumSet.noneOf(TestLogEvent.class));
        parameters.getMinGranularity().convention(-1);
        parameters.getMaxGranularity().convention(-1);
        parameters.getDisplayGranularity().convention(2);
        parameters.getShowExceptions().convention(true);
        parameters.getShowCauses().convention(true);
        parameters.getShowStackTraces().convention(true);
        parameters.getExceptionFormat().convention(TestExceptionFormat.FULL);
        setDefault(parameters.getStackTraceFilters(), EnumSet.of(TestStackTraceFilter.TRUNCATE));
    }

    /**
     * Sets the default as convention and as value: {@code add()} on a property that has only a convention drops the convention.
     */
    static <T> void setDefault(SetProperty<T> property, Set<T> value) {
        property.convention(value);
        property.set(value);
    }

    @Internal
    public TestLoggingParameters getParameters() {
        return parameters;
    }

    void copyFrom(TestLogging other) {
        setEvents(other.getEvents());
        setMinGranularity(other.getMinGranularity());
        setMaxGranularity(other.getMaxGranularity());
        setDisplayGranularity(other.getDisplayGranularity());
        setShowExceptions(other.getShowExceptions());
        setShowCauses(other.getShowCauses());
        setShowStackTraces(other.getShowStackTraces());
        setExceptionFormat(other.getExceptionFormat());
        setStackTraceFilters(other.getStackTraceFilters());
    }

    @Override
    @BackedByLazyProperty("parameters.events")
    public Set<TestLogEvent> getEvents() {
        return EagerPropertySupport.conventionKeepingViewOrNull(parameters.getEvents());
    }

    @Override
    public void setEvents(Set<TestLogEvent> events) {
        EagerPropertySupport.setEager(parameters.getEvents(), copyOf(events));
    }

    @Override
    public void setEvents(Iterable<?> events) {
        parameters.getEvents().set(toEnumSet(TestLogEvent.class, events));
    }

    @Override
    public void events(Object... events) {
        EagerPropertySupport.appendAll(parameters.getEvents(), toEnumSet(TestLogEvent.class, events));
    }

    @Override
    @BackedByLazyProperty("parameters.minGranularity")
    public int getMinGranularity() {
        return parameters.getMinGranularity().get();
    }

    @Override
    public void setMinGranularity(int granularity) {
        parameters.getMinGranularity().set(granularity);
    }

    @Override
    @BackedByLazyProperty("parameters.maxGranularity")
    public int getMaxGranularity() {
        return parameters.getMaxGranularity().get();
    }

    @Override
    public void setMaxGranularity(int granularity) {
        parameters.getMaxGranularity().set(granularity);
    }

    @Override
    @BackedByLazyProperty("parameters.displayGranularity")
    public int getDisplayGranularity() {
        return parameters.getDisplayGranularity().get();
    }

    @Override
    public void setDisplayGranularity(int granularity) {
        parameters.getDisplayGranularity().set(granularity);
    }

    @Override
    @BackedByLazyProperty("parameters.showExceptions")
    public boolean getShowExceptions() {
        return parameters.getShowExceptions().get();
    }

    @Override
    public void setShowExceptions(boolean flag) {
        parameters.getShowExceptions().set(flag);
    }

    @Override
    @BackedByLazyProperty("parameters.showCauses")
    public boolean getShowCauses() {
        return parameters.getShowCauses().get();
    }

    @Override
    public void setShowCauses(boolean flag) {
        parameters.getShowCauses().set(flag);
    }

    @Override
    @BackedByLazyProperty("parameters.showStackTraces")
    public boolean getShowStackTraces() {
        return parameters.getShowStackTraces().get();
    }

    @Override
    public void setShowStackTraces(boolean flag) {
        parameters.getShowStackTraces().set(flag);
    }

    @Override
    @BackedByLazyProperty("parameters.exceptionFormat")
    public TestExceptionFormat getExceptionFormat() {
        return parameters.getExceptionFormat().getOrNull();
    }

    @Override
    public void setExceptionFormat(TestExceptionFormat exceptionFormat) {
        setExceptionFormat((Object) exceptionFormat);
    }

    @Override
    public void setExceptionFormat(Object exceptionFormat) {
        EagerPropertySupport.setEager(parameters.getExceptionFormat(), toEnum(TestExceptionFormat.class, exceptionFormat));
    }

    @Override
    @BackedByLazyProperty("parameters.stackTraceFilters")
    public Set<TestStackTraceFilter> getStackTraceFilters() {
        return EagerPropertySupport.conventionKeepingViewOrNull(parameters.getStackTraceFilters());
    }

    @Override
    public void setStackTraceFilters(Set<TestStackTraceFilter> stackTraceFilters) {
        EagerPropertySupport.setEager(parameters.getStackTraceFilters(), copyOf(stackTraceFilters));
    }

    @Override
    public void setStackTraceFilters(Iterable<?> filters) {
        parameters.getStackTraceFilters().set(toEnumSet(TestStackTraceFilter.class, filters));
    }

    @Override
    public void stackTraceFilters(Object... filters) {
        EagerPropertySupport.appendAll(parameters.getStackTraceFilters(), toEnumSet(TestStackTraceFilter.class, filters));
    }

    // Derived from the events, as before, so it has no lazy property of its own
    @Override
    public boolean getShowStandardStreams() {
        Set<TestLogEvent> events = getEvents();
        return events != null && events.containsAll(STANDARD_STREAMS);
    }

    @Override
    public TestLogging setShowStandardStreams(boolean flag) {
        if (flag) {
            EagerPropertySupport.appendAll(parameters.getEvents(), STANDARD_STREAMS);
        } else {
            getEvents().removeAll(STANDARD_STREAMS);
        }
        return this;
    }

    // The setters copied the set before, so later changes to the argument do not reach the property
    @Nullable
    private static <T> Set<T> copyOf(@Nullable Set<T> values) {
        return values == null ? null : new LinkedHashSet<>(values);
    }
}
