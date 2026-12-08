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

package org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution;

import com.google.common.collect.ImmutableList;

/**
 * The dependency substitution rules applied to a resolution, in order.
 */
public final class DependencySubstitutionRules {

    public static final DependencySubstitutionRules EMPTY = new DependencySubstitutionRules(ImmutableList.of(), false);

    private final ImmutableList<DependencySubstitutionRule> rules;
    private final boolean mayAddProjectDependency;

    private DependencySubstitutionRules(ImmutableList<DependencySubstitutionRule> rules, boolean mayAddProjectDependency) {
        this.rules = rules;
        this.mayAddProjectDependency = mayAddProjectDependency;
    }

    /**
     * Returns these rules followed by the given rule.
     *
     * @param mayAddProjectDependency whether the given rule may substitute a dependency with a project
     */
    public DependencySubstitutionRules add(DependencySubstitutionRule rule, boolean mayAddProjectDependency) {
        return new DependencySubstitutionRules(
            ImmutableList.<DependencySubstitutionRule>builderWithExpectedSize(rules.size() + 1).addAll(rules).add(rule).build(),
            this.mayAddProjectDependency || mayAddProjectDependency
        );
    }

    /**
     * Returns these rules followed by the given rules.
     */
    public DependencySubstitutionRules addAll(DependencySubstitutionRules rules) {
        if (rules.isEmpty()) {
            return this;
        }
        if (isEmpty()) {
            return rules;
        }
        return new DependencySubstitutionRules(
            ImmutableList.<DependencySubstitutionRule>builderWithExpectedSize(this.rules.size() + rules.rules.size()).addAll(this.rules).addAll(rules.rules).build(),
            mayAddProjectDependency || rules.mayAddProjectDependency
        );
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /**
     * Whether these rules may substitute a dependency with a project, so that the graph must be resolved to know the task dependencies.
     */
    public boolean mayAddProjectDependency() {
        return mayAddProjectDependency && !rules.isEmpty();
    }

    /**
     * The rules, in the order they apply.
     */
    public ImmutableList<DependencySubstitutionRule> getRules() {
        return rules;
    }

}
