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

import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.internal.catalog.problems.ResolutionFailureProblemId;

import java.util.Set;

/**
 * An {@link AbstractVersionDisallowedFailure} that represents the situation when a changing component was selected,
 * or a component was requested as changing, but the resolution strategy disallows changing versions.
 */
public final class ChangingVersionsDisallowedFailure extends AbstractVersionDisallowedFailure {
    private final boolean componentChanging;

    public ChangingVersionsDisallowedFailure(ComponentIdentifier selectedComponentId, ModuleVersionIdentifier selectedModuleVersion, Set<String> failingNodeNames, boolean componentChanging) {
        super(ResolutionFailureProblemId.CHANGING_VERSIONS_DISALLOWED, selectedComponentId, selectedModuleVersion, failingNodeNames);
        this.componentChanging = componentChanging;
    }

    /**
     * Whether the selected component itself is changing, such as a snapshot version.
     * If not, the component was requested by a dependency declared as changing.
     */
    public boolean isComponentChanging() {
        return componentChanging;
    }
}
