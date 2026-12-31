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

package org.gradle.internal.component.resolution.failure.describer;

import org.gradle.api.attributes.Usage;
import org.gradle.internal.component.resolution.failure.ResolutionCandidateAssessor.AssessedAttribute;
import org.gradle.internal.component.resolution.failure.ResolutionCandidateAssessor.AssessedCandidate;
import org.gradle.internal.component.resolution.failure.exception.VariantSelectionByNameException;
import org.gradle.internal.component.resolution.failure.type.ConfigurationNotCompatibleFailure;
import org.gradle.internal.logging.text.StyledTextOutput;

import java.util.List;
import java.util.Objects;

import static org.gradle.internal.exceptions.StyledException.style;

/**
 * A {@link ResolutionFailureDescriber} that describes a {@link ConfigurationNotCompatibleFailure} where the
 * configuration requested by name is incompatible with the request <strong>only</strong> because of
 * its {@link Usage#USAGE_ATTRIBUTE} attribute.
 * <p>
 * This is the typical result of pinning a dependency to a configuration such as {@code apiElements}
 * and then resolving that dependency for a different usage, such as on a runtime classpath.
 */
public abstract class IncompatibleUsageConfigurationNotCompatibleFailureDescriber extends AbstractResolutionFailureDescriber<ConfigurationNotCompatibleFailure> {
    private static final String INCOMPATIBLE_VARIANTS_PREFIX = "Incompatible variant errors are explained in more detail at ";
    private static final String INCOMPATIBLE_VARIANTS_PAGE = "variant_aware_resolution";
    private static final String INCOMPATIBLE_VARIANTS_SECTION = "sec:step_6_failure_condition";

    @Override
    public boolean canDescribeFailure(ConfigurationNotCompatibleFailure failure) {
        if (failure.getCandidates().size() != 1) {
            return false;
        }
        List<AssessedAttribute<?>> incompatible = failure.getCandidates().get(0).getIncompatibleAttributes();
        return incompatible.size() == 1 && isUsage(incompatible.get(0));
    }

    @Override
    public VariantSelectionByNameException describeFailure(ConfigurationNotCompatibleFailure failure) {
        AssessedCandidate candidate = failure.getCandidates().get(0);
        AssessedAttribute<?> usage = candidate.getIncompatibleAttributes().get(0);

        String provided = Objects.requireNonNull(usage.getProvided());
        String requested = Objects.requireNonNull(usage.getRequested());

        String configuration = candidate.getDisplayName();
        String component = failure.getTargetComponent().getDisplayName();

        String message = "Configuration '" + configuration + "' in " + style(StyledTextOutput.Style.Info, component) + " was requested by name, but its usage is not compatible with the consumer. "
            + "The configuration declares " + style(StyledTextOutput.Style.FailureHeader, formatUsage(provided))
            + " and the consumer needed " + style(StyledTextOutput.Style.FailureHeader, formatUsage(requested)) + ".";

        List<String> resolutions = buildResolutions(
            "Remove the explicit configuration '" + configuration + "' from the dependency on " + component + " to let Gradle select a variant with a compatible usage.",
            "Request a different configuration of " + component + " that declares a usage compatible with '" + requested + "'.",
            suggestSpecificDocumentation(INCOMPATIBLE_VARIANTS_PREFIX, INCOMPATIBLE_VARIANTS_PAGE, INCOMPATIBLE_VARIANTS_SECTION),
            suggestReviewAlgorithm()
        );
        return new VariantSelectionByNameException(message, failure, resolutions);
    }

    private static boolean isUsage(AssessedAttribute<?> attribute) {
        return attribute.getAttribute().getName().equals(Usage.USAGE_ATTRIBUTE.getName());
    }

    private static String formatUsage(String value) {
        return Usage.USAGE_ATTRIBUTE.getName() + "=" + value;
    }
}
