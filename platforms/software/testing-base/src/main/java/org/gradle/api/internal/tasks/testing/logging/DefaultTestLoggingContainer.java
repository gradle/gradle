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

import com.google.common.collect.Maps;
import org.gradle.api.Action;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.api.tasks.testing.logging.TestLoggingContainer;
import org.gradle.api.tasks.testing.logging.TestLoggingContainerParameters;
import org.gradle.api.tasks.testing.logging.TestLoggingParameters;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;

import javax.inject.Inject;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public class DefaultTestLoggingContainer implements TestLoggingContainer {
    private final Map<LogLevel, TestLogging> perLevelTestLogging = Maps.newEnumMap(LogLevel.class);

    private final TestLoggingContainerParameters parameters;

    @Inject
    public DefaultTestLoggingContainer(TestLoggingContainerParameters parameters, ObjectFactory objectFactory) {
        this.parameters = parameters;
        for (LogLevel level: LogLevel.values()) {
            perLevelTestLogging.put(level, objectFactory.newInstance(DefaultTestLogging.class, parametersOf(level)));
        }

        DefaultTestLogging.setDefault(parameters.getEvents(), EnumSet.of(TestLogEvent.FAILED));
        parameters.getExceptionFormat().convention(TestExceptionFormat.SHORT);

        TestLoggingParameters info = parameters.getInfo();
        DefaultTestLogging.setDefault(info.getEvents(), EnumSet.of(TestLogEvent.FAILED, TestLogEvent.SKIPPED, TestLogEvent.STANDARD_OUT, TestLogEvent.STANDARD_ERROR));
        DefaultTestLogging.setDefault(info.getStackTraceFilters(), EnumSet.of(TestStackTraceFilter.TRUNCATE));

        TestLoggingParameters debug = parameters.getDebug();
        DefaultTestLogging.setDefault(debug.getEvents(), EnumSet.allOf(TestLogEvent.class));
        debug.getMinGranularity().convention(0);
        DefaultTestLogging.setDefault(debug.getStackTraceFilters(), EnumSet.noneOf(TestStackTraceFilter.class));
    }

    private TestLoggingParameters parametersOf(LogLevel level) {
        switch (level) {
            case DEBUG:
                return parameters.getDebug();
            case INFO:
                return parameters.getInfo();
            case LIFECYCLE:
                return parameters.getLifecycle();
            case WARN:
                return parameters.getWarn();
            case QUIET:
                return parameters.getQuiet();
            case ERROR:
                return parameters.getError();
            default:
                throw new IllegalArgumentException("Unknown log level: " + level);
        }
    }

    // The parameters object is the storage of every level, so a replacing setter writes the values of the given object into it
    private void replace(LogLevel level, TestLogging logging) {
        TestLogging current = perLevelTestLogging.get(level);
        if (current != logging) {
            ((DefaultTestLogging) current).copyFrom(logging);
        }
    }

    @Internal
    public TestLoggingContainerParameters getParameters() {
        return parameters;
    }

    @Override
    public TestLogging getDebug() {
        return perLevelTestLogging.get(LogLevel.DEBUG);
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
        return perLevelTestLogging.get(LogLevel.INFO);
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
        return perLevelTestLogging.get(LogLevel.LIFECYCLE);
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
        return perLevelTestLogging.get(LogLevel.WARN);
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
        return perLevelTestLogging.get(LogLevel.QUIET);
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
        return perLevelTestLogging.get(LogLevel.ERROR);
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
    @BackedByLazyProperty("parameters.events")
    public Set<TestLogEvent> getEvents() {
        return getDefaultTestLogging().getEvents();
    }

    @Override
    public void setEvents(Set<TestLogEvent> events) {
        getDefaultTestLogging().setEvents(events);
    }

    @Override
    public void setEvents(Iterable<?> events) {
        getDefaultTestLogging().setEvents(events);
    }

    @Override
    public void events(Object... events) {
        getDefaultTestLogging().events(events);
    }

    @Override
    @BackedByLazyProperty("parameters.minGranularity")
    public int getMinGranularity() {
        return getDefaultTestLogging().getMinGranularity();
    }

    @Override
    public void setMinGranularity(int granularity) {
        getDefaultTestLogging().setMinGranularity(granularity);
    }

    @Override
    @BackedByLazyProperty("parameters.maxGranularity")
    public int getMaxGranularity() {
        return getDefaultTestLogging().getMaxGranularity();
    }

    @Override
    public void setMaxGranularity(int granularity) {
        getDefaultTestLogging().setMaxGranularity(granularity);
    }

    @Override
    @BackedByLazyProperty("parameters.displayGranularity")
    public int getDisplayGranularity() {
        return getDefaultTestLogging().getDisplayGranularity();
    }

    @Override
    public void setDisplayGranularity(int granularity) {
        getDefaultTestLogging().setDisplayGranularity(granularity);
    }

    @Override
    @BackedByLazyProperty("parameters.showExceptions")
    public boolean getShowExceptions() {
        return getDefaultTestLogging().getShowExceptions();
    }

    @Override
    public void setShowExceptions(boolean flag) {
        getDefaultTestLogging().setShowExceptions(flag);
    }

    @Override
    @BackedByLazyProperty("parameters.showCauses")
    public boolean getShowCauses() {
        return getDefaultTestLogging().getShowCauses();
    }

    @Override
    public void setShowCauses(boolean flag) {
        getDefaultTestLogging().setShowCauses(flag);
    }

    @Override
    @BackedByLazyProperty("parameters.showStackTraces")
    public boolean getShowStackTraces() {
        return getDefaultTestLogging().getShowStackTraces();
    }

    @Override
    public void setShowStackTraces(boolean flag) {
        getDefaultTestLogging().setShowStackTraces(flag);
    }

    @Override
    @BackedByLazyProperty("parameters.exceptionFormat")
    public TestExceptionFormat getExceptionFormat() {
        return getDefaultTestLogging().getExceptionFormat();
    }

    @Override
    public void setExceptionFormat(TestExceptionFormat exceptionFormat) {
        setExceptionFormat((Object) exceptionFormat);
    }

    @Override
    public void setExceptionFormat(Object exceptionFormat) {
        getDefaultTestLogging().setExceptionFormat(exceptionFormat);
    }

    @Override
    @BackedByLazyProperty("parameters.stackTraceFilters")
    public Set<TestStackTraceFilter> getStackTraceFilters() {
        return getDefaultTestLogging().getStackTraceFilters();
    }

    @Override
    public void setStackTraceFilters(Set<TestStackTraceFilter> stackTraces) {
        getDefaultTestLogging().setStackTraceFilters(stackTraces);
    }

    @Override
    public void setStackTraceFilters(Iterable<?> stackTraces) {
        getDefaultTestLogging().setStackTraceFilters(stackTraces);
    }

    @Override
    public void stackTraceFilters(Object... stackTraces) {
        getDefaultTestLogging().stackTraceFilters(stackTraces);
    }

    @Override
    public boolean getShowStandardStreams() {
        return getDefaultTestLogging().getShowStandardStreams();
    }

    @Override
    public TestLoggingContainer setShowStandardStreams(boolean flag) {
        getDefaultTestLogging().setShowStandardStreams(flag);
        return this;
    }

    @Override
    public TestLogging get(LogLevel level) {
        return perLevelTestLogging.get(level);
    }

    private TestLogging getDefaultTestLogging() {
        return getLifecycle();
    }
}
