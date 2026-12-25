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

package org.gradle.internal.deprecation;

import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import java.util.List;

/**
 * The deprecations that the Gradle client reported for the build request of this session.
 * <p>
 * Nested build trees run in sessions of their own, without client deprecations, so each is emitted once per build.
 *
 * @see ClientDeprecationLogger
 */
@ServiceScope(Scope.BuildSession.class)
public class ClientDeprecations {

    private final List<ClientDeprecation> deprecations;

    public ClientDeprecations(List<ClientDeprecation> deprecations) {
        this.deprecations = deprecations;
    }

    /**
     * Emits the deprecations. Requires deprecation logging to be initialized.
     */
    public void emitDeprecations() {
        for (ClientDeprecation deprecation : deprecations) {
            DeprecationLogger.nagUserWith(deprecation);
        }
    }
}
