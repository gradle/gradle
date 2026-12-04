/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.internal.component.resolution.failure.describer;

import org.gradle.api.artifacts.capability.CapabilitySelector;
import org.gradle.api.artifacts.capability.FeatureCapabilitySelector;
import org.gradle.api.internal.artifacts.capability.DefaultFeatureCapabilitySelector;
import org.gradle.internal.component.resolution.failure.ResolutionCandidateAssessor;
import org.gradle.internal.component.resolution.failure.exception.VariantSelectionByAttributesException;
import org.gradle.internal.component.resolution.failure.formatting.CapabilitiesDescriber;
import org.gradle.internal.component.resolution.failure.type.NoVariantsWithMatchingCapabilitiesFailure;
import org.gradle.util.internal.TextUtil;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A {@link ResolutionFailureDescriber} that describes a {@link NoVariantsWithMatchingCapabilitiesFailure}.
 */
public abstract class NoVariantsWithMatchingCapabilitiesFailureDescriber extends AbstractResolutionFailureDescriber<NoVariantsWithMatchingCapabilitiesFailure> {
    @Override
    public VariantSelectionByAttributesException describeFailure(NoVariantsWithMatchingCapabilitiesFailure failure) {
        String message = buildFailureMsg(failure);
        List<String> resolutions = new ArrayList<>(suggestKebabCaseFeatureNames(failure));
        resolutions.add(suggestReviewAlgorithm());
        return new VariantSelectionByAttributesException(message, failure, resolutions);
    }

    /**
     * Suggests the kebab case form of a requested feature name, like 'test-fixtures' for 'testFixtures',
     * when a candidate provides that feature.
     */
    private static Set<String> suggestKebabCaseFeatureNames(NoVariantsWithMatchingCapabilitiesFailure failure) {
        Set<String> suggestions = new LinkedHashSet<>();
        for (CapabilitySelector selector : failure.getCapabilitySelectors()) {
            if (!(selector instanceof FeatureCapabilitySelector featureSelector)) {
                continue;
            }
            String requestedFeatureName = featureSelector.getFeatureName();
            String kebabCaseName = TextUtil.camelToKebabCase(requestedFeatureName);
            if (kebabCaseName.equals(requestedFeatureName)) {
                continue;
            }
            DefaultFeatureCapabilitySelector suggested = new DefaultFeatureCapabilitySelector(kebabCaseName);
            boolean provided = failure.getCandidates().stream()
                .flatMap(candidate -> candidate.getCandidateCapabilities().asSet().stream())
                .anyMatch(capability -> suggested.matches(capability.getGroup(), capability.getName(), failure.getImplicitCapability()));
            if (provided) {
                suggestions.add("Did you mean to require the feature '" + kebabCaseName + "'?");
            }
        }
        return suggestions;
    }

    private static String buildFailureMsg(NoVariantsWithMatchingCapabilitiesFailure failure) {
        StringBuilder sb = new StringBuilder();

        Set<CapabilitySelector> capabilities = failure.getCapabilitySelectors();
        if (capabilities.size() == 1) {
            sb.append("Unable to find a variant of '")
                .append(failure.getTargetComponent())
                .append("' with the requested capability: ")
                .append(capabilities.iterator().next().getDisplayName());
        } else {
            sb.append("Unable to find a variant of '")
                .append(failure.getTargetComponent())
                .append("' with the requested capabilities: ")
                .append("[").append(capabilities.stream().map(CapabilitySelector::getDisplayName).collect(Collectors.joining(", "))).append("]");
        }

        sb.append(":\n");
        for (ResolutionCandidateAssessor.AssessedCandidate candidate : failure.getCandidates()) {
            sb.append("   - Variant '").append(candidate.getDisplayName()).append("' provides ");
            sb.append(CapabilitiesDescriber.describeCapabilities(candidate.getCandidateCapabilities().asSet())).append("\n");
        }

        return sb.toString();
    }
}
