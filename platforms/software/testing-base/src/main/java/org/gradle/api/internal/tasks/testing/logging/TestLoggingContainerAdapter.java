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
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.api.tasks.testing.logging.TestLoggingContainer;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;
import org.gradle.internal.state.ModelObjectView;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The eager test logging options, backed by the lazy options.
 *
 * <p>A setter of a log level keeps the given object, and the lazy options of that level read their values from it.</p>
 */
@NullMarked
public abstract class TestLoggingContainerAdapter implements TestLoggingContainer, ModelObjectView {
    private final org.gradle.api.tasks.testing.logging.v2.TestLoggingContainer lazy;
    private final Map<LogLevel, TestLogging> levels = new EnumMap<>(LogLevel.class);

    @Inject
    public TestLoggingContainerAdapter(org.gradle.api.tasks.testing.logging.v2.TestLoggingContainer lazy) {
        this.lazy = lazy;
        for (LogLevel level : LogLevel.values()) {
            levels.put(level, new TestLoggingAdapter(lazy.get(level)));
        }
    }

    @Inject
    protected abstract ProviderFactory getProviders();

    public org.gradle.api.tasks.testing.logging.v2.TestLoggingContainer lazy() {
        return lazy;
    }

    private void replace(LogLevel level, TestLogging logging) {
        levels.put(level, logging);
        org.gradle.api.tasks.testing.logging.v2.TestLogging target = lazy.get(level);
        if (logging instanceof TestLoggingAdapter && ((TestLoggingAdapter) logging).lazy() == target) {
            return;
        }
        ProviderFactory providers = getProviders();
        target.getShowStandardStreams().unset();
        target.getEvents().set(providers.provider(() -> new LinkedHashSet<>(logging.getEvents())));
        target.getMinGranularity().set(providers.provider(logging::getMinGranularity));
        target.getMaxGranularity().set(providers.provider(logging::getMaxGranularity));
        target.getDisplayGranularity().set(providers.provider(logging::getDisplayGranularity));
        target.getShowExceptions().set(providers.provider(logging::getShowExceptions));
        target.getShowCauses().set(providers.provider(logging::getShowCauses));
        target.getShowStackTraces().set(providers.provider(logging::getShowStackTraces));
        target.getExceptionFormat().set(providers.provider(logging::getExceptionFormat));
        target.getStackTraceFilters().set(providers.provider(() -> new LinkedHashSet<>(logging.getStackTraceFilters())));
    }

    @Override
    public TestLogging getDebug() {
        return get(LogLevel.DEBUG);
    }

    @Override
    public void setDebug(TestLogging logging) {
        replace(LogLevel.DEBUG, logging);
    }

    @Override
    public void debug(Action<TestLogging> action) {
        action.execute(getDebug());
    }

    @Override
    public TestLogging getInfo() {
        return get(LogLevel.INFO);
    }

    @Override
    public void setInfo(TestLogging logging) {
        replace(LogLevel.INFO, logging);
    }

    @Override
    public void info(Action<TestLogging> action) {
        action.execute(getInfo());
    }

    @Override
    public TestLogging getLifecycle() {
        return get(LogLevel.LIFECYCLE);
    }

    @Override
    public void setLifecycle(TestLogging logging) {
        replace(LogLevel.LIFECYCLE, logging);
    }

    @Override
    public void lifecycle(Action<TestLogging> action) {
        action.execute(getLifecycle());
    }

    @Override
    public TestLogging getWarn() {
        return get(LogLevel.WARN);
    }

    @Override
    public void setWarn(TestLogging logging) {
        replace(LogLevel.WARN, logging);
    }

    @Override
    public void warn(Action<TestLogging> action) {
        action.execute(getWarn());
    }

    @Override
    public TestLogging getQuiet() {
        return get(LogLevel.QUIET);
    }

    @Override
    public void setQuiet(TestLogging logging) {
        replace(LogLevel.QUIET, logging);
    }

    @Override
    public void quiet(Action<TestLogging> action) {
        action.execute(getQuiet());
    }

    @Override
    public TestLogging getError() {
        return get(LogLevel.ERROR);
    }

    @Override
    public void setError(TestLogging logging) {
        replace(LogLevel.ERROR, logging);
    }

    @Override
    public void error(Action<TestLogging> action) {
        action.execute(getError());
    }

    @Override
    public TestLogging get(LogLevel level) {
        return levels.get(level);
    }

    @Override
    public Set<TestLogEvent> getEvents() {
        return getLifecycle().getEvents();
    }

    @Override
    public void setEvents(Set<TestLogEvent> events) {
        getLifecycle().setEvents(events);
    }

    @Override
    public void setEvents(Iterable<?> events) {
        getLifecycle().setEvents(events);
    }

    @Override
    public void events(Object... events) {
        getLifecycle().events(events);
    }

    @Override
    public int getMinGranularity() {
        return getLifecycle().getMinGranularity();
    }

    @Override
    public void setMinGranularity(int granularity) {
        getLifecycle().setMinGranularity(granularity);
    }

    @Override
    public int getMaxGranularity() {
        return getLifecycle().getMaxGranularity();
    }

    @Override
    public void setMaxGranularity(int granularity) {
        getLifecycle().setMaxGranularity(granularity);
    }

    @Override
    public int getDisplayGranularity() {
        return getLifecycle().getDisplayGranularity();
    }

    @Override
    public void setDisplayGranularity(int granularity) {
        getLifecycle().setDisplayGranularity(granularity);
    }

    @Override
    public boolean getShowExceptions() {
        return getLifecycle().getShowExceptions();
    }

    @Override
    public void setShowExceptions(boolean flag) {
        getLifecycle().setShowExceptions(flag);
    }

    @Override
    public boolean getShowCauses() {
        return getLifecycle().getShowCauses();
    }

    @Override
    public void setShowCauses(boolean flag) {
        getLifecycle().setShowCauses(flag);
    }

    @Override
    public boolean getShowStackTraces() {
        return getLifecycle().getShowStackTraces();
    }

    @Override
    public void setShowStackTraces(boolean flag) {
        getLifecycle().setShowStackTraces(flag);
    }

    @Override
    public TestExceptionFormat getExceptionFormat() {
        return getLifecycle().getExceptionFormat();
    }

    @Override
    public void setExceptionFormat(TestExceptionFormat exceptionFormat) {
        getLifecycle().setExceptionFormat(exceptionFormat);
    }

    @Override
    public void setExceptionFormat(Object exceptionFormat) {
        getLifecycle().setExceptionFormat(exceptionFormat);
    }

    @Override
    public Set<TestStackTraceFilter> getStackTraceFilters() {
        return getLifecycle().getStackTraceFilters();
    }

    @Override
    public void setStackTraceFilters(Set<TestStackTraceFilter> stackTraces) {
        getLifecycle().setStackTraceFilters(stackTraces);
    }

    @Override
    public void setStackTraceFilters(Iterable<?> stackTraces) {
        getLifecycle().setStackTraceFilters(stackTraces);
    }

    @Override
    public void stackTraceFilters(Object... stackTraces) {
        getLifecycle().stackTraceFilters(stackTraces);
    }

    @Override
    public boolean getShowStandardStreams() {
        return getLifecycle().getShowStandardStreams();
    }

    @Override
    public TestLoggingContainer setShowStandardStreams(boolean flag) {
        getLifecycle().setShowStandardStreams(flag);
        return this;
    }
}
