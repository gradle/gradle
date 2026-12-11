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

package org.gradle.api.tasks;

import org.gradle.api.Incubating;

/**
 * Marker for the lazy form of the configurable state of a core task, returned by its {@code getParameters()} getter.
 *
 * <p>The parameters object holds the values of the task. The eager getters and setters of the task read and write it.
 * Configure it with a block:</p>
 *
 * <pre>
 * tasks.named("compileJava", JavaCompile) {
 *     parameters.configure {
 *         options.encoding = providers.gradleProperty("encoding")
 *     }
 * }
 * </pre>
 *
 * <p>Only the top parameters type of a task hierarchy extends this interface.</p>
 *
 * @since 10.0.0
 */
@Incubating
public interface TaskParameters {
}
