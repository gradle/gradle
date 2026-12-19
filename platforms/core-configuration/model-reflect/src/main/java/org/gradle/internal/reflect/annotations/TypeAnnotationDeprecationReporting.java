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

package org.gradle.internal.reflect.annotations;

import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

/**
 * How a {@link TypeAnnotationMetadataStore} reports deprecated annotation usage on inspected types.
 */
@ServiceScope(Scope.Global.class)
public enum TypeAnnotationDeprecationReporting {
    /**
     * Reports through the deprecation logger, which must be initialized.
     * A validation warning would disable execution optimizations for the work that uses the type.
     */
    DEPRECATION_LOGGER,

    /**
     * Reports as a type validation warning, for plugin validation, where the deprecation logger is not available.
     */
    VALIDATION_WARNING,
}
