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

import org.gradle.api.internal.provider.AbstractCollectionProperty;
import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;
import org.gradle.internal.Cast;
import org.gradle.internal.state.ModelObjectView;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.AbstractSet;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import static org.gradle.util.internal.GUtil.toEnum;
import static org.gradle.util.internal.GUtil.toEnumSet;

/**
 * The eager test logging options of a log level, backed by the lazy options.
 */
@NullMarked
public class TestLoggingAdapter implements TestLogging, ModelObjectView {
    private static final Set<TestLogEvent> STANDARD_STREAMS = EnumSet.of(TestLogEvent.STANDARD_OUT, TestLogEvent.STANDARD_ERROR);

    private final org.gradle.api.tasks.testing.logging.v2.TestLogging lazy;

    public TestLoggingAdapter(org.gradle.api.tasks.testing.logging.v2.TestLogging lazy) {
        this.lazy = lazy;
    }

    public org.gradle.api.tasks.testing.logging.v2.TestLogging lazy() {
        return lazy;
    }

    /**
     * The events that are logged: the lazy events, with the standard streams added or removed when the lazy showStandardStreams is set.
     */
    @Override
    public Set<TestLogEvent> getEvents() {
        return new LoggedEvents();
    }

    @Override
    public void setEvents(Set<TestLogEvent> events) {
        lazy.getShowStandardStreams().unset();
        lazy.getEvents().set(new LinkedHashSet<>(events));
    }

    @Override
    public void setEvents(Iterable<?> events) {
        lazy.getShowStandardStreams().unset();
        lazy.getEvents().set(toEnumSet(TestLogEvent.class, events));
    }

    @Override
    public void events(Object... events) {
        applyShowStandardStreamsToEvents();
        lazy.events(events);
    }

    @Override
    public int getMinGranularity() {
        return lazy.getMinGranularity().get();
    }

    @Override
    public void setMinGranularity(int granularity) {
        lazy.getMinGranularity().set(granularity);
    }

    @Override
    public int getMaxGranularity() {
        return lazy.getMaxGranularity().get();
    }

    @Override
    public void setMaxGranularity(int granularity) {
        lazy.getMaxGranularity().set(granularity);
    }

    @Override
    public int getDisplayGranularity() {
        return lazy.getDisplayGranularity().get();
    }

    @Override
    public void setDisplayGranularity(int granularity) {
        lazy.getDisplayGranularity().set(granularity);
    }

    @Override
    public boolean getShowExceptions() {
        return lazy.getShowExceptions().get();
    }

    @Override
    public void setShowExceptions(boolean flag) {
        lazy.getShowExceptions().set(flag);
    }

    @Override
    public boolean getShowCauses() {
        return lazy.getShowCauses().get();
    }

    @Override
    public void setShowCauses(boolean flag) {
        lazy.getShowCauses().set(flag);
    }

    @Override
    public boolean getShowStackTraces() {
        return lazy.getShowStackTraces().get();
    }

    @Override
    public void setShowStackTraces(boolean flag) {
        lazy.getShowStackTraces().set(flag);
    }

    @Override
    public TestExceptionFormat getExceptionFormat() {
        return lazy.getExceptionFormat().get();
    }

    @Override
    public void setExceptionFormat(TestExceptionFormat exceptionFormat) {
        setExceptionFormat((Object) exceptionFormat);
    }

    @Override
    public void setExceptionFormat(Object exceptionFormat) {
        lazy.getExceptionFormat().set(toEnum(TestExceptionFormat.class, exceptionFormat));
    }

    @Override
    public Set<TestStackTraceFilter> getStackTraceFilters() {
        return EagerViews.get(lazy.getStackTraceFilters());
    }

    @Override
    public void setStackTraceFilters(Set<TestStackTraceFilter> stackTraces) {
        lazy.getStackTraceFilters().set(new LinkedHashSet<>(stackTraces));
    }

    @Override
    public void setStackTraceFilters(Iterable<?> stackTraces) {
        lazy.getStackTraceFilters().set(toEnumSet(TestStackTraceFilter.class, stackTraces));
    }

    @Override
    public void stackTraceFilters(Object... stackTraces) {
        EagerViews.appendAll(lazy.getStackTraceFilters(), toEnumSet(TestStackTraceFilter.class, stackTraces));
    }

    @Override
    public boolean getShowStandardStreams() {
        return loggedEvents().containsAll(STANDARD_STREAMS);
    }

    @Override
    public TestLogging setShowStandardStreams(boolean flag) {
        lazy.getShowStandardStreams().set(flag);
        return this;
    }

    private Set<TestLogEvent> loggedEvents() {
        return withStandardStreams(lazy.getEvents().get(), lazy.getShowStandardStreams().getOrNull());
    }

    private static Set<TestLogEvent> withStandardStreams(Set<TestLogEvent> events, @Nullable Boolean showStandardStreams) {
        Set<TestLogEvent> result = new LinkedHashSet<>(events);
        if (Boolean.TRUE.equals(showStandardStreams)) {
            result.addAll(STANDARD_STREAMS);
        } else if (Boolean.FALSE.equals(showStandardStreams)) {
            result.removeAll(STANDARD_STREAMS);
        }
        return result;
    }

    /**
     * Before the events change through this type, the effect of showStandardStreams moves into the events, as the old type had no separate state.
     * So {@code showStandardStreams = false} followed by {@code events("standard_out")} logs standard out, as before.
     */
    private void applyShowStandardStreamsToEvents() {
        Boolean showStandardStreams = lazy.getShowStandardStreams().getOrNull();
        if (showStandardStreams != null) {
            Cast.<AbstractCollectionProperty<TestLogEvent, Set<TestLogEvent>>>uncheckedNonnullCast(lazy.getEvents())
                .replace(events -> events.map(it -> withStandardStreams(it, showStandardStreams)));
            lazy.getShowStandardStreams().unset();
        }
    }

    private class LoggedEvents extends AbstractSet<TestLogEvent> {
        @Override
        public Iterator<TestLogEvent> iterator() {
            Iterator<TestLogEvent> iterator = loggedEvents().iterator();
            return new Iterator<TestLogEvent>() {
                private @Nullable TestLogEvent current;

                @Override
                public boolean hasNext() {
                    return iterator.hasNext();
                }

                @Override
                public TestLogEvent next() {
                    current = iterator.next();
                    return current;
                }

                @Override
                public void remove() {
                    LoggedEvents.this.remove(Objects.requireNonNull(current));
                }
            };
        }

        @Override
        public int size() {
            return loggedEvents().size();
        }

        @Override
        public boolean contains(Object o) {
            return loggedEvents().contains(o);
        }

        @Override
        public boolean add(TestLogEvent event) {
            applyShowStandardStreamsToEvents();
            return EagerViews.get(lazy.getEvents()).add(event);
        }

        @Override
        public boolean remove(Object o) {
            applyShowStandardStreamsToEvents();
            return EagerViews.get(lazy.getEvents()).remove(o);
        }

        @Override
        public void clear() {
            lazy.getShowStandardStreams().unset();
            lazy.getEvents().empty();
        }
    }
}
