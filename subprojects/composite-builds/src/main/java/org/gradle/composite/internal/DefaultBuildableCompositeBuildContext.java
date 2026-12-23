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

package org.gradle.composite.internal;

import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.internal.artifacts.ivyservice.dependencysubstitution.DependencySubstitutionRules;
import org.gradle.api.internal.composite.CompositeBuildContext;
import org.gradle.internal.Pair;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class DefaultBuildableCompositeBuildContext implements CompositeBuildContext {

    private final Set<Pair<ModuleVersionIdentifier, ProjectComponentIdentifier>> availableModules = new HashSet<>();
    private final List<DependencySubstitutionRules> substitutionRules = new ArrayList<>();

    /**
     * The rules for what is registered so far. Cached because are written once per build are
     * read once per resolutions.
     */
    private volatile DependencySubstitutionRules rules = DependencySubstitutionRules.EMPTY;

    public DefaultBuildableCompositeBuildContext() {
    }

    @Override
    public synchronized void addAvailableModules(Set<Pair<ModuleVersionIdentifier, ProjectComponentIdentifier>> availableModules) {
        this.availableModules.addAll(availableModules);
        this.rules = buildRules(this.availableModules, substitutionRules);
    }

    @Override
    public synchronized void registerSubstitution(DependencySubstitutionRules substitutions) {
        substitutionRules.add(substitutions);
        this.rules = buildRules(this.availableModules, substitutionRules);
    }

    @Override
    public DependencySubstitutionRules getRules() {
        return rules;
    }

    private static DependencySubstitutionRules buildRules(
        Set<Pair<ModuleVersionIdentifier, ProjectComponentIdentifier>> availableModules,
        List<DependencySubstitutionRules> substitutionRules
    ) {
        DependencySubstitutionRules rule = DependencySubstitutionRules.EMPTY;
        if (!availableModules.isEmpty()) {
            // Automatically substitute all available modules
            rule = rule.add(new CompositeBuildDependencySubstitutions(availableModules), true);
        }
        for (DependencySubstitutionRules substitutionRule : substitutionRules) {
            rule = rule.addAll(substitutionRule);
        }
        return rule;
    }

}
