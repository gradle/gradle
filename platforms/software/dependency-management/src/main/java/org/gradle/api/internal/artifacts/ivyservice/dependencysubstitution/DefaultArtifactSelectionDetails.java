/*
 * Copyright 2020 the original author or authors.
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
import com.google.common.collect.Lists;
import org.gradle.api.artifacts.ArtifactSelectionDetails;
import org.gradle.api.artifacts.DependencyArtifactSelector;
import org.gradle.internal.component.model.IvyArtifactName;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Records the artifacts a substitution rule selects for a requested dependency.
 */
public class DefaultArtifactSelectionDetails implements ArtifactSelectionDetails {

    private final ImmutableList<IvyArtifactName> requestedArtifacts;

    private boolean replacesPrevious;
    private ImmutableList.@Nullable Builder<DependencyArtifactSelector> selectors;

    public DefaultArtifactSelectionDetails(ImmutableList<IvyArtifactName> requestedArtifacts) {
        this.requestedArtifacts = requestedArtifacts;
    }

    @Override
    public boolean hasSelectors() {
        return !requestedArtifacts.isEmpty();
    }

    @Override
    public List<DependencyArtifactSelector> getRequestedSelectors() {
        return Lists.transform(requestedArtifacts, artifact ->
            new DefaultDependencyArtifactSelector(artifact.getType(), artifact.getExtension(), artifact.getClassifier())
        );
    }

    @Override
    public void withoutArtifactSelectors() {
        this.replacesPrevious = true;
        this.selectors = ImmutableList.builder();
    }

    @Override
    public void selectArtifact(String type, @Nullable String extension, @Nullable String classifier) {
        selectArtifact(new DefaultDependencyArtifactSelector(type, extension, classifier));
    }

    @Override
    public void selectArtifact(DependencyArtifactSelector selector) {
        if (selectors == null) {
            this.selectors = ImmutableList.builder();
        }
        selectors.add(selector);
    }

    /**
     * The artifacts selected so far, or null if none were.
     */
    public DependencySubstitutionRule.@Nullable ArtifactSelection toSelection() {
        if (selectors == null) {
            return null;
        }
        return new DependencySubstitutionRule.ArtifactSelection(replacesPrevious, selectors.build());
    }

}
