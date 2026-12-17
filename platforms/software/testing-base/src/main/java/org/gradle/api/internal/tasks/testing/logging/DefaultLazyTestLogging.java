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

import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestStackTraceFilter;
import org.gradle.api.tasks.testing.logging.v2.TestLogging;
import org.jspecify.annotations.NullMarked;

import javax.inject.Inject;
import java.util.EnumSet;

import static org.gradle.util.internal.GUtil.toEnumSet;

@NullMarked
public abstract class DefaultLazyTestLogging implements TestLogging {

    @Inject
    @SuppressWarnings("this-escape")
    public DefaultLazyTestLogging() {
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
    public void events(Object... events) {
        EagerViews.appendAll(getEvents(), toEnumSet(TestLogEvent.class, events));
    }

    @Override
    public void stackTraceFilters(Object... stackTraces) {
        EagerViews.appendAll(getStackTraceFilters(), toEnumSet(TestStackTraceFilter.class, stackTraces));
    }
}
