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

package org.gradle.test.fixtures.lifecycle;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs fixtures around a test, the first fixture outermost, as plain JUnit 4 nests superclass rules.
 * spock-junit4 nested rules the other way round: the last declared rule was the outermost.
 */
final class FixtureRunner {
    interface Body {
        void run() throws Throwable;
    }

    private FixtureRunner() {
    }

    static void run(FixtureContext context, List<? extends LifecycleFixture> fixtures, Body body) throws Throwable {
        List<LifecycleFixture> started = new ArrayList<>();
        Throwable failure = null;
        try {
            for (LifecycleFixture fixture : fixtures) {
                fixture.before(context);
                started.add(fixture);
            }
            body.run();
        } catch (Throwable t) {
            failure = t;
        }
        failure = after(context, started, failure);
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Runs after() in reverse order. An exception from a fixture becomes the failure, or is suppressed by an earlier one.
     */
    static @Nullable Throwable after(FixtureContext context, List<LifecycleFixture> started, @Nullable Throwable failure) {
        for (int i = started.size() - 1; i >= 0; i--) {
            try {
                started.get(i).after(context, failure);
            } catch (Throwable t) {
                if (failure == null) {
                    failure = t;
                } else if (t != failure) {
                    failure.addSuppressed(t);
                }
            }
        }
        return failure;
    }
}
