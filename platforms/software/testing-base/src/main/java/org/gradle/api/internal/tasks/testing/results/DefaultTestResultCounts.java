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
package org.gradle.api.internal.tasks.testing.results;

import org.gradle.internal.buildevents.TestResultCounts;
import org.gradle.internal.event.ListenerManager;
import org.jspecify.annotations.NullMarked;

@NullMarked
public class DefaultTestResultCounts implements TestResultCounts {
    private final ListenerManager listenerManager;
    private final TestResultCounter counter = new TestResultCounter();

    public DefaultTestResultCounts(ListenerManager listenerManager) {
        this.listenerManager = listenerManager;
    }

    @Override
    public void start() {
        listenerManager.addListener(counter);
    }

    @Override
    public long getPassed() {
        return counter.getPassed();
    }

    @Override
    public long getFailed() {
        return counter.getFailed();
    }

    @Override
    public long getSkipped() {
        return counter.getSkipped();
    }
}
