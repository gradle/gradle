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

package org.gradle.api.tasks.testing;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;

/**
 * Options for creating a test event reporter with
 * {@link TestEventReporterFactory#createTestEventReporter(String, Directory, Directory, Action)}.
 * <p>
 * The options are read once the configuration action returns. Changes made after that have no effect.
 *
 * @since 9.10.0
 */
@Incubating
@NullMarked
public interface TestEventReporterSpec {
    /**
     * If the reporter should throw upon close if the root node has been failed, or do nothing.
     * <p>
     * Defaults to {@code true}.
     *
     * @return the property
     * @since 9.10.0
     */
    Property<Boolean> getCloseThrowsOnTestFailures();
}
