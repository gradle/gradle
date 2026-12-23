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

package org.gradle.api.internal.artifacts.ivyservice.resolveengine.graph.builder;

import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.internal.deprecation.DeprecationLogger;

/**
 * Deprecations for dependencies that resolve to the root component because it has the
 * module coordinates of the project performing resolution.
 * <p>
 * Starting in Gradle 10, the root component no longer has the module identity of that project.
 * Dependencies on its module coordinates will then resolve from repositories, and dependencies
 * on other projects with the same coordinates will resolve to those projects.
 */
public final class RootComponentDeprecations {

    private RootComponentDeprecations() {
    }

    /**
     * A dependency on the root component's module coordinates resolved to the root component.
     */
    public static void nagDependingOnRootCoordinates() {
        DeprecationLogger.deprecateAction("Depending on the current project by its module coordinates")
            .withAdvice("To continue resolving to the current project, use a project dependency instead.")
            .startingWithGradle10("this dependency will be resolved from repositories instead")
            .withUpgradeGuideSection(9, "module_identity_for_root_component")
            .nagUser();
    }

    /**
     * A dependency on another project resolved to the root component, because both have the same module coordinates.
     */
    public static void nagDependingOnProjectWithRootCoordinates(ProjectComponentIdentifier otherProject) {
        DeprecationLogger.deprecateAction("Depending on another project with the same module coordinates as the current project")
            .withContext("The dependency is on " + otherProject.getDisplayName() + ".")
            .withAdvice("Give each project distinct module coordinates.")
            .startingWithGradle10("this dependency will resolve to the other project instead of the current project")
            .withUpgradeGuideSection(9, "module_identity_for_root_component")
            .nagUser();
    }

}
