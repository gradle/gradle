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

package org.gradle.api.internal.tasks.testing;

import org.gradle.api.internal.tasks.testing.report.TestReporter;
import org.gradle.api.tasks.testing.TestListener;
import org.gradle.api.tasks.testing.TestMetadataListener;
import org.gradle.api.tasks.testing.TestOutputListener;
import org.gradle.internal.dispatch.Dispatch;
import org.gradle.internal.dispatch.MethodInvocation;
import org.gradle.internal.event.ListenerBroadcast;
import org.gradle.internal.event.ListenerManager;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.LinkedList;
import java.util.List;

/**
 * The state of a test task that is not a property: listeners and replaced internal services.
 * All types of a test task share one instance, see {@link org.gradle.api.internal.AbstractTask#getOrCreateSharedState}.
 */
@NullMarked
public class TestTaskSharedState {
    private final Subscriptions<TestListener> testListeners = new Subscriptions<>(TestListener.class);
    private final Subscriptions<TestOutputListener> testOutputListeners = new Subscriptions<>(TestOutputListener.class);
    private final Subscriptions<TestMetadataListener> testMetadataListeners = new Subscriptions<>(TestMetadataListener.class);

    @Nullable
    private TestReporter testReporter;

    @Nullable
    private TestExecuter<?> testExecuter;

    public Subscriptions<TestListener> getTestListeners() {
        return testListeners;
    }

    public Subscriptions<TestOutputListener> getTestOutputListeners() {
        return testOutputListeners;
    }

    public Subscriptions<TestMetadataListener> getTestMetadataListeners() {
        return testMetadataListeners;
    }

    @Nullable
    public TestReporter getTestReporter() {
        return testReporter;
    }

    public void setTestReporter(@Nullable TestReporter testReporter) {
        this.testReporter = testReporter;
    }

    @Nullable
    public TestExecuter<?> getTestExecuter() {
        return testExecuter;
    }

    public void setTestExecuter(@Nullable TestExecuter<?> testExecuter) {
        this.testExecuter = testExecuter;
    }

    /**
     * Keeps the listeners to subscribe, and creates the broadcaster on first use, so that it can be serialized.
     */
    public static class Subscriptions<T> {
        private final Class<T> listenerClass;
        private final List<Object> subscribedListeners = new LinkedList<>();
        @Nullable
        private transient ListenerBroadcast<T> broadcaster;

        Subscriptions(Class<T> listenerClass) {
            this.listenerClass = listenerClass;
        }

        @SuppressWarnings("unchecked")
        public ListenerBroadcast<T> get(ListenerManager listenerManager) {
            if (broadcaster == null) {
                broadcaster = listenerManager.createAnonymousBroadcaster(listenerClass);
                for (Object listener : subscribedListeners) {
                    if (listenerClass.isInstance(listener)) {
                        broadcaster.add((T) listener);
                    } else {
                        broadcaster.add((Dispatch<MethodInvocation>) listener);
                    }
                }
            }
            return broadcaster;
        }

        public void addListener(T listener) {
            subscribedListeners.add(listener);
            if (broadcaster != null) {
                broadcaster.add(listener);
            }
        }

        public void addListener(Dispatch<MethodInvocation> listener) {
            subscribedListeners.add(listener);
            if (broadcaster != null) {
                broadcaster.add(listener);
            }
        }

        public void removeListener(Object listener) {
            subscribedListeners.remove(listener);
            if (broadcaster != null) {
                broadcaster.remove(listener);
            }
        }

        public void removeAllListeners() {
            subscribedListeners.clear();
            if (broadcaster != null) {
                broadcaster.removeAll();
            }
        }
    }
}
