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

import org.gradle.api.internal.provider.CollectionPropertyInternal;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import static org.gradle.util.internal.GUtil.toEnum;
import static org.gradle.util.internal.GUtil.toEnumSet;

public abstract class DefaultTestLogging implements TestLogging {

    @SuppressWarnings("this-escape")
    public DefaultTestLogging() {
        getEvents().convention(Collections.emptySet());
        getMinGranularity().convention(-1);
        getMaxGranularity().convention(-1);
        getDisplayGranularity().convention(2);
        getShowExceptions().convention(true);
        getShowCauses().convention(true);
        getShowStackTraces().convention(true);
        getExceptionFormat().convention(TestExceptionFormat.FULL);
        getStackTraceFilters().convention(EnumSet.of(TestStackTraceFilter.TRUNCATE));
    }

    @Override
    public abstract SetProperty<TestLogEvent> getEvents();

    @Override
    public void setEvents(Set<TestLogEvent> events) {
        getEvents().set(events.isEmpty() ? EnumSet.noneOf(TestLogEvent.class) : EnumSet.copyOf(events));
    }

    @Override
    public void setEvents(Iterable<?> events) {
        getEvents().set(toEnumSet(TestLogEvent.class, events));
    }

    @Override
    public void events(Object... events) {
        appendAll(getEvents(), toEnumSet(TestLogEvent.class, events));
    }

    @Override
    public abstract Property<Integer> getMinGranularity();

    @Override
    public void setMinGranularity(int granularity) {
        getMinGranularity().set(granularity);
    }

    @Override
    public abstract Property<Integer> getMaxGranularity();

    @Override
    public void setMaxGranularity(int granularity) {
        getMaxGranularity().set(granularity);
    }

    @Override
    public abstract Property<Integer> getDisplayGranularity();

    @Override
    public void setDisplayGranularity(int granularity) {
        getDisplayGranularity().set(granularity);
    }

    @Override
    public abstract Property<Boolean> getShowExceptions();

    @Override
    public void setShowExceptions(boolean flag) {
        getShowExceptions().set(flag);
    }

    @Override
    public abstract Property<Boolean> getShowCauses();

    @Override
    public void setShowCauses(boolean flag) {
        getShowCauses().set(flag);
    }

    @Override
    public abstract Property<Boolean> getShowStackTraces();

    @Override
    public void setShowStackTraces(boolean flag) {
        getShowStackTraces().set(flag);
    }

    @Override
    public abstract Property<TestExceptionFormat> getExceptionFormat();

    @Override
    public void setExceptionFormat(TestExceptionFormat exceptionFormat) {
        setExceptionFormat((Object) exceptionFormat);
    }

    @Override
    public void setExceptionFormat(Object exceptionFormat) {
        getExceptionFormat().set(toEnum(TestExceptionFormat.class, exceptionFormat));
    }

    @Override
    public abstract SetProperty<TestStackTraceFilter> getStackTraceFilters();

    @Override
    public void setStackTraceFilters(Set<TestStackTraceFilter> stackTraceFilters) {
        getStackTraceFilters().set(EnumSet.copyOf(stackTraceFilters));
    }

    @Override
    public void setStackTraceFilters(Iterable<?> filters) {
        getStackTraceFilters().set(toEnumSet(TestStackTraceFilter.class, filters));
    }

    @Override
    public void stackTraceFilters(Object... filters) {
        appendAll(getStackTraceFilters(), toEnumSet(TestStackTraceFilter.class, filters));
    }

    @Override
    public boolean getShowStandardStreams() {
        Set<TestLogEvent> events = getEvents().get();
        return events.contains(TestLogEvent.STANDARD_OUT) && events.contains(TestLogEvent.STANDARD_ERROR);
    }

    @Override
    public TestLogging setShowStandardStreams(boolean flag) {
        EnumSet<TestLogEvent> standardStreams = EnumSet.of(TestLogEvent.STANDARD_OUT, TestLogEvent.STANDARD_ERROR);
        if (flag) {
            appendAll(getEvents(), standardStreams);
        } else {
            Set<TestLogEvent> events = EnumSet.noneOf(TestLogEvent.class);
            events.addAll(getEvents().get());
            events.removeAll(standardStreams);
            getEvents().set(events);
        }
        return this;
    }

    @SuppressWarnings("unchecked")
    private static <T> void appendAll(SetProperty<T> property, Iterable<? extends T> elements) {
        ((CollectionPropertyInternal<T, ?>) property).appendAll(elements);
    }
}
