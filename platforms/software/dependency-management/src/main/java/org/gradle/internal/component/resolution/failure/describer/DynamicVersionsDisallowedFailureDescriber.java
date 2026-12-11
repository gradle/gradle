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

import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.internal.component.resolution.failure.exception.GraphValidationException;
import org.gradle.internal.component.resolution.failure.type.DynamicVersionsDisallowedFailure;

import java.util.ArrayList;
import java.util.List;

/**
 * A {@link ResolutionFailureDescriber} that describes a {@link DynamicVersionsDisallowedFailure}.
 */
public abstract class DynamicVersionsDisallowedFailureDescriber extends AbstractResolutionFailureDescriber<DynamicVersionsDisallowedFailure> {
    private static final String DYNAMIC_VERSIONS_PREFIX = "Dynamic versions are explained in more detail at ";

    @Override
    public GraphValidationException describeFailure(DynamicVersionsDisallowedFailure failure) {
        String msg = buildFailureMsg(failure);
        ModuleVersionIdentifier selected = failure.getSelectedModuleVersion();
        List<String> resolutions = new ArrayList<>();
        if (failure.getNeverAllowedSelectors().isEmpty()) {
            // Only ranges remain, which are allowed when a static version accepts the selected version
            if (!failure.isSelectedVersionAcceptedByStaticVersion()) {
                resolutions.add("Declare a static version for " + selected.getModule() + ", such as the currently selected version '" + selected.getVersion() + "'.");
            }
            resolutions.add("Add a dependency constraint with a static version of " + selected.getModule() + " that the version ranges accept, such as '" + selected.getVersion() + "'.");
        } else {
            if (failure.isNeverAllowedVersionDeclaredInBuild()) {
                resolutions.add("Replace the dynamic versions with a static version, such as the currently selected version: '" + selected + "'.");
            }
            for (DynamicVersionsDisallowedFailure.TransitiveSelector transitive : failure.getTransitiveNeverAllowedSelectors()) {
                resolutions.add(transitive.getSelector() + " is selected transitively via " + transitive.getDeclaringComponent() + ". Modify the resolution using a component metadata rule.");
            }
            if (!failure.getTransitiveNeverAllowedSelectors().isEmpty()) {
                resolutions.add("Exclude the transitive dependency and declare a direct dependency on the static version " + selected + ".");
            }
        }
        resolutions.add(suggestSpecificDocumentation(DYNAMIC_VERSIONS_PREFIX, failure.getProblemId().getDocumentationPage(), failure.getProblemId().getDocumentationSection()));
        return new GraphValidationException(msg, failure, resolutions);
    }

    private static String buildFailureMsg(DynamicVersionsDisallowedFailure failure) {
        StringBuilder sb = new StringBuilder("The resolution strategy disallows dynamic versions, but ")
            .append(failure.describeRequestTarget())
            .append(" was selected using dynamic versions:");
        for (String selector : failure.getDynamicSelectors()) {
            sb.append("\n   - ").append(selector);
        }
        return sb.toString();
    }
}
