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

package org.gradle.api.internal.notations;

import org.gradle.api.InvalidUserCodeException;
import org.gradle.api.problems.ProblemId;
import org.gradle.api.problems.Problems;
import org.gradle.internal.deprecation.Documentation;
import org.jspecify.annotations.NullMarked;

/**
 * Reports the error raised when a {@link org.gradle.api.Project} object is used as a dependency or
 * dependency constraint notation. This notation was deprecated in Gradle 9.6.0 and is an error since
 * Gradle 10.0.0.
 */
@NullMarked
final class ProjectDependencyNotationErrors {

    private ProjectDependencyNotationErrors() {
    }

    /**
     * Reports and throws the error for using a {@link org.gradle.api.Project} object as a notation.
     *
     * @param problems the service used to report the problem
     * @param notationKind the kind of notation, for example {@code "dependency notation"} or
     * {@code "dependency constraint notation"}
     */
    static RuntimeException projectUsedAsNotation(Problems problems, String notationKind) {
        String message = "Using a Project instance as a " + notationKind + " is not supported.";
        ProblemId problemId = problems.getGroups().getDependencies().getDeclaration()
            .problemId("Project used as " + notationKind);
        String documentationUrl = Documentation.upgradeMajorGuide(10, "removal_of_project_dependency_notation").getUrl();
        return problems.getReporter().throwing(new InvalidUserCodeException(message), problemId, spec -> spec
            .contextualLabel(message)
            .details("A Project object can no longer be used to declare a " + notationKind + ".")
            .solution("Use the project(String) method, for example project(\":some:project:path\").")
            .solution("Call asDependency() on the project you want to depend on, for example someProject.asDependency().")
            .solution("Use the createProjectDependency(String) method on DependencyFactory, for example dependencyFactory.createProjectDependency(\":some:project:path\").")
            .documentedAt(documentationUrl));
    }
}
