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

/**
 * A test fixture that runs code around a test or a test class.
 * Fixtures run before in declaration order and after in reverse order.
 */
public interface LifecycleFixture {
    default void before(FixtureContext context) throws Throwable {
    }

    /**
     * @param failure the failure of the test or of a fixture, if any.
     * Spock reports failures of the specification itself separately, so they do not show up here.
     */
    default void after(FixtureContext context, @Nullable Throwable failure) throws Throwable {
    }
}
