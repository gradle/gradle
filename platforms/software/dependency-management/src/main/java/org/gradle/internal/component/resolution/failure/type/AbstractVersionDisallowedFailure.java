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

package org.gradle.internal.component.resolution.failure.type;

import com.google.common.collect.ImmutableSet;
import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.internal.catalog.problems.ResolutionFailureProblemId;
import org.gradle.internal.component.resolution.failure.interfaces.GraphNodesValidationFailure;

import java.util.Set;

/**
 * An abstract {@link GraphNodesValidationFailure} that represents the situation when a component was selected
 * using a kind of version that the resolution strategy disallows.
 */
public abstract class AbstractVersionDisallowedFailure extends AbstractResolutionFailure implements GraphNodesValidationFailure {
    private final ComponentIdentifier selectedComponentId;
    private final ModuleVersionIdentifier selectedModuleVersion;
    private final ImmutableSet<String> failingNodeNames;

    protected AbstractVersionDisallowedFailure(ResolutionFailureProblemId problemId, ComponentIdentifier selectedComponentId, ModuleVersionIdentifier selectedModuleVersion, Set<String> failingNodeNames) {
        super(problemId);
        this.selectedComponentId = selectedComponentId;
        this.selectedModuleVersion = selectedModuleVersion;
        this.failingNodeNames = ImmutableSet.copyOf(failingNodeNames);
    }

    @Override
    public String describeRequestTarget() {
        return selectedComponentId.getDisplayName();
    }

    @Override
    public ComponentIdentifier getFailingComponentId() {
        return selectedComponentId;
    }

    @Override
    public Set<String> getFailingNodeNames() {
        return failingNodeNames;
    }

    /**
     * The module and version of the selected component.
     */
    public ModuleVersionIdentifier getSelectedModuleVersion() {
        return selectedModuleVersion;
    }
}
