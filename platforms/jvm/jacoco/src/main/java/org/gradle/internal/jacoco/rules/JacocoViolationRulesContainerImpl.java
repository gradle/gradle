/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.internal.jacoco.rules;

import org.gradle.api.Action;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.reflect.Instantiator;
import org.gradle.testing.jacoco.tasks.rules.JacocoViolationRule;
import org.gradle.testing.jacoco.tasks.rules.JacocoViolationRulesContainer;
import org.gradle.testing.jacoco.tasks.rules.JacocoViolationRulesContainerParameters;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class JacocoViolationRulesContainerImpl implements JacocoViolationRulesContainer {

    private final Instantiator instantiator;
    // Field storage until the owning task attaches its parameters object
    private boolean failOnViolation = true;
    private final List<JacocoViolationRule> rules = new ArrayList<JacocoViolationRule>();
    private @Nullable JacocoViolationRulesContainerParameters parameters;

    public JacocoViolationRulesContainerImpl(Instantiator instantiator) {
        this.instantiator = instantiator;
    }

    /**
     * Stores the values of this container in {@code target} from now on. Values set before are moved there.
     */
    public void attach(JacocoViolationRulesContainerParameters target) {
        target.getFailOnViolation().convention(true);
        if (!failOnViolation) {
            target.getFailOnViolation().set(false);
        }
        if (!rules.isEmpty()) {
            EagerPropertySupport.conventionKeepingView(target.getRules()).addAll(rules);
            rules.clear();
        }
        parameters = target;
    }

    // The @BackedByLazyProperty paths of this class start here
    @Nullable
    private JacocoViolationRulesContainerParameters getParameters() {
        return parameters;
    }

    @Override
    public void setFailOnViolation(boolean failOnViolation) {
        JacocoViolationRulesContainerParameters parameters = getParameters();
        if (parameters != null) {
            parameters.getFailOnViolation().set(failOnViolation);
        } else {
            this.failOnViolation = failOnViolation;
        }
    }

    @Override
    @BackedByLazyProperty("parameters.failOnViolation")
    public boolean isFailOnViolation() {
        JacocoViolationRulesContainerParameters parameters = getParameters();
        return parameters != null ? parameters.getFailOnViolation().get() : failOnViolation;
    }

    @Override
    @BackedByLazyProperty("parameters.rules")
    public List<JacocoViolationRule> getRules() {
        JacocoViolationRulesContainerParameters parameters = getParameters();
        return Collections.unmodifiableList(parameters != null ? EagerPropertySupport.conventionKeepingView(parameters.getRules()) : rules);
    }

    @Override
    public JacocoViolationRule rule(Action<? super JacocoViolationRule> configureAction) {
        JacocoViolationRule validationRule = instantiator.newInstance(JacocoViolationRuleImpl.class);
        configureAction.execute(validationRule);
        JacocoViolationRulesContainerParameters parameters = getParameters();
        if (parameters != null) {
            EagerPropertySupport.conventionKeepingView(parameters.getRules()).add(validationRule);
        } else {
            rules.add(validationRule);
        }
        return validationRule;
    }
}
