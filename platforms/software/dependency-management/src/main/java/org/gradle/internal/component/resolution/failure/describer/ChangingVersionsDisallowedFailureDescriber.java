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

import org.gradle.internal.component.resolution.failure.exception.GraphValidationException;
import org.gradle.internal.component.resolution.failure.type.ChangingVersionsDisallowedFailure;

import java.util.List;

/**
 * A {@link ResolutionFailureDescriber} that describes a {@link ChangingVersionsDisallowedFailure}.
 */
public abstract class ChangingVersionsDisallowedFailureDescriber extends AbstractResolutionFailureDescriber<ChangingVersionsDisallowedFailure> {
    private static final String CHANGING_VERSIONS_PREFIX = "Changing versions are explained in more detail at ";
    private static final String ALLOW_CHANGING_VERSIONS = "If changing versions are expected, remove failOnChangingVersions() or failOnNonReproducibleResolution() from the resolution strategy.";

    @Override
    public GraphValidationException describeFailure(ChangingVersionsDisallowedFailure failure) {
        String target = failure.describeRequestTarget();
        String msg;
        String fix;
        if (failure.isComponentChanging()) {
            msg = "The resolution strategy disallows changing versions, but " + target + " is a changing version.";
            fix = "Depend on a version of " + failure.getSelectedModuleVersion().getModule() + " that is not changing, such as a release instead of a snapshot, and ensure it is not marked as changing by a component metadata rule.";
        } else {
            msg = "The resolution strategy disallows changing versions, but " + target + " was requested as changing.";
            fix = "If " + target + " does not change, remove 'changing = true' from the dependency declaration.";
        }
        List<String> resolutions = buildResolutions(fix, ALLOW_CHANGING_VERSIONS, suggestSpecificDocumentation(CHANGING_VERSIONS_PREFIX, failure.getProblemId().getDocumentationPage(), failure.getProblemId().getDocumentationSection()));
        return new GraphValidationException(msg, failure, resolutions);
    }
}
