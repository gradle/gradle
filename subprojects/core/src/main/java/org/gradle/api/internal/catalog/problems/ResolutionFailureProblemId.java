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

package org.gradle.api.internal.catalog.problems;

import org.gradle.api.Describable;
import org.gradle.api.problems.DependenciesProblemGroup;
import org.gradle.api.problems.ProblemGroups;
import org.gradle.api.problems.ProblemId;
import org.gradle.api.problems.SecondLevelProblemGroup;
import org.jspecify.annotations.NullMarked;

/**
 * Problem IDs for Variant Selection resolution failure problems.
 *
 * These should correspond with the <em>non-abstract failures classes</em> of the {@code ResolutionFailure} type hierarchy.
 * in the {@code org.gradle.internal.component.resolution.failure.type} package.
 * <p>
 * The problems are reported in {@code Dependencies > Graph Resolution} or, for failures selecting artifacts after graph
 * resolution, {@code Dependencies > Artifact Resolution}, named by their display name.
 */
@NullMarked
public enum ResolutionFailureProblemId implements Describable {
    // Component Selection failures
    NO_VERSION_SATISFIES("No version satisfies the constraints", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    CAPABILITY_CONFLICT("Module rejected due to a capability conflict", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),

    // Variant Selection failures
    CONFIGURATION_NOT_COMPATIBLE("Configuration selected by name is not compatible", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    CONFIGURATION_NOT_CONSUMABLE("Configuration selected by name is not consumable", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    CONFIGURATION_DOES_NOT_EXIST("Configuration selected by name does not exist", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    AMBIGUOUS_VARIANTS("Multiple variants exist that would match the request", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    NO_COMPATIBLE_VARIANTS("No variants exist that would match the request", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    NO_VARIANTS_WITH_MATCHING_CAPABILITIES("No variants exist with capabilities that would match the request", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),

    // Graph Validation failures
    DYNAMIC_VERSIONS_DISALLOWED("Resolution strategy disallows dynamic versions", Phase.GRAPH_RESOLUTION, "dependency_versions", "sec:declaring-dependency-with-dynamic-version"),
    CHANGING_VERSIONS_DISALLOWED("Resolution strategy disallows changing versions", Phase.GRAPH_RESOLUTION, "dependency_versions", "sec:declaring-dependency-with-changing-version"),

    // Artifact Selection failures
    AMBIGUOUS_ARTIFACT_TRANSFORM("Multiple artifact transforms exist that would satisfy the request", Phase.ARTIFACT_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    NO_COMPATIBLE_ARTIFACT("No artifacts exist that would match the request", Phase.ARTIFACT_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    AMBIGUOUS_ARTIFACTS("Multiple artifacts exist that would match the request", Phase.ARTIFACT_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),
    UNKNOWN_ARTIFACT_SELECTION_FAILURE("Unknown artifact selection failure", Phase.ARTIFACT_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION),

    /**
     * Indicates that the resolution failed for an unknown reason not enumerated above.
     */
    UNKNOWN_RESOLUTION_FAILURE("Unknown resolution failure", Phase.GRAPH_RESOLUTION, ResolutionFailureProblemId.VARIANT_AWARE_RESOLUTION_PAGE, ResolutionFailureProblemId.ATTRIBUTE_MATCHING_SECTION);

    /**
     * The user manual page explaining variant aware resolution, which documents most resolution failures.
     */
    private static final String VARIANT_AWARE_RESOLUTION_PAGE = "variant_aware_resolution";

    /**
     * The section of {@link #VARIANT_AWARE_RESOLUTION_PAGE} explaining the attribute matching algorithm.
     */
    private static final String ATTRIBUTE_MATCHING_SECTION = "sec:abm-algorithm";

    private final String displayName;
    private final Phase phase;
    private final String documentationPage;
    private final String documentationSection;

    ResolutionFailureProblemId(String displayName, Phase phase, String documentationPage, String documentationSection) {
        this.displayName = displayName;
        this.phase = phase;
        this.documentationPage = documentationPage;
        this.documentationSection = documentationSection;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }

    /**
     * The user manual page documenting this problem.
     */
    public String getDocumentationPage() {
        return documentationPage;
    }

    /**
     * The section of {@link #getDocumentationPage()} documenting this problem.
     */
    public String getDocumentationSection() {
        return documentationSection;
    }

    public ProblemId problemId(ProblemGroups groups) {
        return phase.group(groups.getDependencies()).problemId(displayName);
    }

    private enum Phase {
        GRAPH_RESOLUTION {
            @Override
            SecondLevelProblemGroup group(DependenciesProblemGroup dependencies) {
                return dependencies.getGraphResolution();
            }
        },
        ARTIFACT_RESOLUTION {
            @Override
            SecondLevelProblemGroup group(DependenciesProblemGroup dependencies) {
                return dependencies.getArtifactResolution();
            }
        };

        abstract SecondLevelProblemGroup group(DependenciesProblemGroup dependencies);
    }
}
