/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.testretry;

import org.gradle.api.tasks.testing.TestRetrySpec;

/**
 * SPIKE: shadows the type of the same name from the external {@code org.gradle.test-retry} plugin.
 *
 * Signatures (erased) are identical to the plugin's type. Note that {@code filter(Action)} and {@code classRetry(Action)}
 * are inherited rather than redeclared: redeclaring them with {@code Action<? super TestRetryTaskExtension.Filter>} is a
 * name clash with the inherited methods (same erasure, not an override).
 */
public interface TestRetryTaskExtension extends TestRetrySpec {

    String NAME = "retry";

    @Override
    Filter getFilter();

    @Override
    ClassRetryCriteria getClassRetry();

    /**
     * Shadow of the plugin's filter type.
     */
    interface Filter extends TestRetrySpec.Filter {
    }

    /**
     * Shadow of the plugin's class retry criteria type.
     */
    interface ClassRetryCriteria extends TestRetrySpec.ClassRetryCriteria {
    }
}
