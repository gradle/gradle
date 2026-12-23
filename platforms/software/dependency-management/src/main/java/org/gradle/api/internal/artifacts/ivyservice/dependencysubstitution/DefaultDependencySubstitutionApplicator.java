/*
 * Copyright 2017 the original author or authors.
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
import org.gradle.api.artifacts.DependencyArtifactSelector;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionDescriptorInternal;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionReasons;
import org.gradle.internal.Try;
import org.gradle.internal.component.model.DefaultIvyArtifactName;
import org.gradle.internal.component.model.IvyArtifactName;
import org.gradle.internal.model.InMemoryCacheFactory;
import org.gradle.internal.model.InMemoryLoadingCache;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Applies dependency substitution rules to each requested dependency, and caches the results.
 */
public class DefaultDependencySubstitutionApplicator implements DependencySubstitutionApplicator {

    private final InMemoryLoadingCache<SubstitutionCacheKey, Try<DependencySubstitutionResult>> cache;

    public DefaultDependencySubstitutionApplicator(DependencySubstitutionRules rules, InMemoryCacheFactory cacheFactory) {
        this.cache = cacheFactory.create(key -> Try.ofFailable(() -> applyRules(rules, key.target, key.artifacts)));
    }

    @Override
    public Try<DependencySubstitutionResult> applySubstitutions(ComponentSelector selector, ImmutableList<IvyArtifactName> artifacts) {
        return cache.get(new SubstitutionCacheKey(selector, artifacts));
    }

    /**
     * Applies the given rules to a requested dependency, in order.
     * <p>
     * The target selected by the last rule that selects one is used. The reasons of all rules that
     * select a target are kept, including those whose target a later rule replaced. The artifacts
     * selected by a rule are added to those selected by the rules before it, unless the later rule
     * replaces them.
     */
    public static DependencySubstitutionResult applyRules(
        DependencySubstitutionRules rules,
        ComponentSelector requested,
        ImmutableList<IvyArtifactName> requestedArtifacts
    ) {
        ComponentSelector selectedTarget = null;
        ImmutableList.Builder<ComponentSelectionDescriptorInternal> reasons = ImmutableList.builder();
        ImmutableList.@Nullable Builder<DependencyArtifactSelector> artifacts = null;

        for (DependencySubstitutionRule rule : rules.getRules()) {
            ComponentSelector previousTarget = selectedTarget != null ? selectedTarget : requested;
            DependencySubstitutionRule.Selection selection = rule.apply(requested, requestedArtifacts, previousTarget);
            if (selection == null) {
                continue;
            }
            if (selection.target() != null) {
                selectedTarget = selection.target();
                ComponentSelectionDescriptorInternal reason = selection.reason();
                assert reason != null;
                reasons.add(reason);
            }
            DependencySubstitutionRule.ArtifactSelection artifactSelection = selection.artifacts();
            if (artifactSelection != null) {
                if (artifacts == null || artifactSelection.replacesPrevious()) {
                    artifacts = ImmutableList.builder();
                }
                artifacts.addAll(artifactSelection.selectors());
            }
        }

        if (selectedTarget == null && artifacts == null) {
            return DependencySubstitutionResult.NO_OP;
        }
        if (artifacts == null) {
            return new DependencySubstitutionResult(selectedTarget, null, reasons.build());
        }

        // Selecting artifacts is a reason of its own.
        reasons.add(ComponentSelectionReasons.SELECTED_BY_RULE);
        ComponentSelector target = selectedTarget != null ? selectedTarget : requested;
        return new DependencySubstitutionResult(selectedTarget, toIvyArtifactNames(target, artifacts.build()), reasons.build());
    }

    private static ImmutableList<IvyArtifactName> toIvyArtifactNames(ComponentSelector target, ImmutableList<DependencyArtifactSelector> artifacts) {
        if (artifacts.isEmpty()) {
            return ImmutableList.of();
        }

        String targetModuleName = getModuleName(target);
        ImmutableList.Builder<IvyArtifactName> artifactsBuilder = ImmutableList.builderWithExpectedSize(artifacts.size());
        for (DependencyArtifactSelector das : artifacts) {
            artifactsBuilder.add(new DefaultIvyArtifactName(
                targetModuleName,
                das.getType(),
                das.getExtension() != null ? das.getExtension() : das.getType(),
                das.getClassifier()
            ));
        }
        return artifactsBuilder.build();
    }

    private static String getModuleName(ComponentSelector target) {
        if (!(target instanceof ModuleComponentSelector)) {
            throw new IllegalStateException("Substitution with artifacts for something else than a module is not supported");
        }
        return ((ModuleComponentSelector) target).getModule();
    }

    /**
     * Represents all information from a dependency metadata required for executing substitution rules.
     */
    private static class SubstitutionCacheKey {

        private final ComponentSelector target;
        private final ImmutableList<IvyArtifactName> artifacts;
        private final int hashCode;

        public SubstitutionCacheKey(ComponentSelector target, ImmutableList<IvyArtifactName> artifacts) {
            this.target = target;
            this.artifacts = artifacts;
            this.hashCode = computeHashCode(artifacts, target);
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (o == null || getClass() != o.getClass()) {
                return false;
            }

            SubstitutionCacheKey that = (SubstitutionCacheKey) o;
            return target.equals(that.target) &&
                artifacts.equals(that.artifacts);
        }

        @Override
        public int hashCode() {
            return hashCode;
        }

        private static int computeHashCode(List<IvyArtifactName> artifacts, ComponentSelector selector) {
            int result = selector.hashCode();
            result = 31 * result + artifacts.hashCode();
            return result;
        }

    }

}
