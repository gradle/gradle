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
import org.gradle.api.artifacts.DependencyArtifactSelector;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.result.ComponentSelectionDescriptorInternal;
import org.gradle.internal.component.model.IvyArtifactName;
import org.jspecify.annotations.Nullable;

/**
 * Maps the {@link ComponentSelector} and requested artifacts of a declared dependency to the
 * selector and artifacts to resolve.
 */
@FunctionalInterface
public interface DependencySubstitutionRule {

    /**
     * Returns what this rule selects for the requested dependency, or null if the rule does not apply to it.
     *
     * @param requested the requested dependency
     * @param requestedArtifacts the artifacts of the requested dependency
     * @param previousTarget the target selected by the rules before this one, or the requested dependency if none did
     */
    @Nullable Selection apply(
        ComponentSelector requested,
        ImmutableList<IvyArtifactName> requestedArtifacts,
        ComponentSelector previousTarget
    );

    /**
     * What one rule selects for a requested dependency.
     *
     * @param target the new target to use, or null to keep the previous target
     * @param reason why the target was selected. Must be present if target is specified
     * @param artifacts the artifacts use, or null to keep the previous artifacts
     */
    record Selection(
        @Nullable ComponentSelector target,
        @Nullable ComponentSelectionDescriptorInternal reason,
        @Nullable ArtifactSelection artifacts
    ) {

        public Selection {
            if ((target == null) != (reason == null)) {
                throw new IllegalArgumentException("A reason must be specified for a substituted target.");
            }
        }

    }

    /**
     * The artifacts one rule selects on the target.
     *
     * @param replacesPrevious whether the selectors replace those of the rules before this one, rather than adding to them
     * @param selectors the artifacts to select
     */
    record ArtifactSelection(
        boolean replacesPrevious,
        ImmutableList<DependencyArtifactSelector> selectors
    ) { }

}
