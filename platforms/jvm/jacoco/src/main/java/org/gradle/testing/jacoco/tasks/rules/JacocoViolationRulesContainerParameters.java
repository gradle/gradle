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

package org.gradle.testing.jacoco.tasks.rules;

import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.Task;
import org.gradle.api.model.ManagedType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.internal.state.ModelObject;
import org.jspecify.annotations.NullMarked;

/**
 * The lazy form of the {@link JacocoViolationRulesContainer} of a
 * {@link org.gradle.testing.jacoco.tasks.JacocoCoverageVerification} task.
 *
 * <p>The rules are the eager {@link JacocoViolationRule} objects. They have no lazy form.</p>
 *
 * @since 10.0.0
 */
@Incubating
@NullMarked
@ManagedType
public interface JacocoViolationRulesContainerParameters {

    /**
     * Whether the build fails when a rule is violated.
     *
     * @see JacocoViolationRulesContainer#isFailOnViolation()
     * @since 10.0.0
     */
    Property<Boolean> getFailOnViolation();

    /**
     * The violation rules.
     *
     * @see JacocoViolationRulesContainer#getRules()
     * @since 10.0.0
     */
    ListProperty<JacocoViolationRule> getRules();

    /**
     * Adds a violation rule and configures it. Works only on the parameters of a
     * {@link org.gradle.testing.jacoco.tasks.JacocoCoverageVerification} task.
     *
     * @see JacocoViolationRulesContainer#rule(Action)
     * @since 10.0.0
     */
    default JacocoViolationRule rule(Action<? super JacocoViolationRule> configureAction) {
        // Creating a rule needs the services of the task. A typed lookup of the task would make a package cycle
        Task owner = this instanceof ModelObject ? ((ModelObject) this).getTaskThatOwnsThisObject() : null;
        Object container = owner != null && owner.hasProperty("violationRules") ? owner.property("violationRules") : null;
        if (!(container instanceof JacocoViolationRulesContainer)) {
            throw new IllegalStateException("Cannot add a violation rule to parameters that do not belong to a JacocoCoverageVerification task.");
        }
        return ((JacocoViolationRulesContainer) container).rule(configureAction);
    }
}
