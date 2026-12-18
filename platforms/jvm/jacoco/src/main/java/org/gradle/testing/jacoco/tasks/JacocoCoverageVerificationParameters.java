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

package org.gradle.testing.jacoco.tasks;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.model.ManagedType;
import org.gradle.testing.jacoco.tasks.rules.JacocoViolationRulesContainerParameters;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the configurable state of a {@link JacocoCoverageVerification} task.
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JacocoCoverageVerificationParameters extends JacocoReportBaseParameters {

    /**
     * The violation rules of the task.
     *
     * @see JacocoCoverageVerification#getViolationRules()
     * @since 10.0.0
     */
    JacocoViolationRulesContainerParameters getViolationRules();

    /**
     * Configures the violation rules of the task.
     *
     * @see JacocoCoverageVerification#violationRules(Action)
     * @since 10.0.0
     */
    default void violationRules(Action<? super JacocoViolationRulesContainerParameters> action) {
        action.execute(getViolationRules());
    }
}
