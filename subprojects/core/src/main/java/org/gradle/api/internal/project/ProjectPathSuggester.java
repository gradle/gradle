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

package org.gradle.api.internal.project;

import org.gradle.api.UnknownProjectException;
import org.gradle.api.initialization.ProjectDescriptor;
import org.gradle.api.problems.Severity;
import org.gradle.api.problems.internal.ExceptionProblemRegistry;
import org.gradle.api.problems.internal.GeneralDataSpec;
import org.gradle.api.problems.internal.ProblemInternal;
import org.gradle.api.problems.internal.ProblemsInternal;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.util.Path;
import org.gradle.util.internal.GUtil;
import org.gradle.util.internal.NameMatcher;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.SortedSet;
import java.util.stream.Collectors;

/**
 * Creates the exception for a project path that could not be found, suggesting existing project paths close to it.
 * <p>
 * The exception is associated with a problem rather than reported, as callers of {@code project(path)} may catch it.
 * The problem is therefore only visible on the build failure, in the console and to Tooling API clients,
 * and not in the problems report or as a problem event.
 * Its additional data holds the {@code requestedPath}, the {@code buildPath} if any,
 * and one {@code candidate.<index>} entry per candidate, starting at 0.
 * <p>
 * A caught exception still costs the matching against the existing paths and the creation of the problem,
 * which stays associated with the exception until the end of the build session.
 * Code probing for optional projects should use {@code findProject(path)} instead.
 */
@ServiceScope(Scope.BuildTree.class)
public final class ProjectPathSuggester {
    private final ProblemsInternal problems;
    private final ExceptionProblemRegistry exceptionProblemRegistry;

    public ProjectPathSuggester(ProblemsInternal problems, ExceptionProblemRegistry exceptionProblemRegistry) {
        this.problems = problems;
        this.exceptionProblemRegistry = exceptionProblemRegistry;
    }

    /**
     * For a path, possibly relative, requested from a build script, as in {@code project(path)}.
     *
     * @param location the description of the requesting project, such as {@code root project 'example'}
     * @param referrer the requesting project, which relative paths are resolved against
     */
    public UnknownProjectException unknownProject(String path, String location, ProjectState referrer) {
        ProjectIdentity identity = referrer.getIdentity();
        return unknownProject(
            String.format("Project with path '%s' could not be found in %s.", path, location),
            path,
            identity.resolveProjectPath(path).asString(),
            identity.getBuildPath(),
            projectPathsOf(referrer.getOwner().getProjects().getAllProjects(), identity.getBuildPath())
        );
    }

    /**
     * For a path, possibly relative to the root project, requested from a settings script.
     *
     * @param buildPath the path of the build of the settings
     */
    public UnknownProjectException unknownProjectInSettings(@Nullable String path, Path buildPath, Collection<? extends ProjectDescriptor> projects) {
        return unknownProject(
            String.format("Project with path '%s' could not be found.", path),
            String.valueOf(path),
            path == null || path.isEmpty() ? "" : Path.ROOT.absolutePath(path),
            buildPath,
            projects.stream().map(ProjectDescriptor::getPath).collect(Collectors.toList())
        );
    }

    /**
     * For a project of a build, such as the target of a project dependency.
     * Only the projects of that build are suggested, and paths are reported relative to it.
     *
     * @param identityPath the build tree path of the project that could not be found
     * @param buildPath the path of the build of the project
     */
    public UnknownProjectException unknownProjectInBuild(Path identityPath, Path buildPath, Collection<? extends ProjectState> projects) {
        String projectPath = identityPath.removeFirstSegments(buildPath.segmentCount()).asString();
        String message = buildPath.equals(Path.ROOT)
            ? String.format("Project with path '%s' could not be found.", projectPath)
            : String.format("Project with path '%s' could not be found in build '%s'.", projectPath, buildPath.asString());
        return unknownProject(message, projectPath, projectPath, buildPath, projectPathsOf(projects, buildPath));
    }

    /**
     * For a build tree path, which includes the path of its build. The projects of all builds are suggested.
     */
    public UnknownProjectException unknownProjectInBuildTree(Path identityPath, Collection<? extends ProjectState> projects) {
        String path = identityPath.asString();
        List<String> existingPaths = projects.stream()
            .map(projectState -> projectState.getIdentityPath().asString())
            .collect(Collectors.toList());
        return unknownProject(String.format("Project with path '%s' could not be found.", path), path, path, null, existingPaths);
    }

    private static List<String> projectPathsOf(Collection<? extends ProjectState> projects, Path buildPath) {
        return projects.stream()
            .filter(projectState -> projectState.getIdentity().getBuildPath().equals(buildPath))
            .map(projectState -> projectState.getProjectPath().asString())
            .collect(Collectors.toList());
    }

    /**
     * @param requestedPath the path as requested, possibly relative
     * @param absoluteRequestedPath the requested path made absolute, or an empty string if it can't be
     * @param buildPath the path of the build that the existing paths belong to, or null for build tree paths
     * @param existingPaths the absolute paths of the projects that could have been meant
     */
    UnknownProjectException unknownProject(String message, String requestedPath, String absoluteRequestedPath, @Nullable Path buildPath, Collection<String> existingPaths) {
        SortedSet<String> candidates = NameMatcher.findCandidates(absoluteRequestedPath, existingPaths);
        // The root path is close to every single-character path
        candidates.remove(Path.SEPARATOR);
        String fullMessage = candidates.isEmpty() ? message : message + " Some candidates are: " + GUtil.toString(candidates) + ".";
        UnknownProjectException exception = new UnknownProjectException(fullMessage);
        ProblemInternal problem = problems.getInternalReporter().internalCreate(spec -> spec
            .id(problems.getGroups().getGradle().getBuildDefinition().problemId("Project not found"))
            .contextualLabel(fullMessage)
            .withException(exception)
            .additionalDataInternal(GeneralDataSpec.class, data -> {
                data.put("requestedPath", requestedPath);
                if (buildPath != null) {
                    data.put("buildPath", buildPath.asString());
                }
                int index = 0;
                for (String candidate : candidates) {
                    data.put("candidate." + index++, candidate);
                }
            })
        ).toBuilder(problems.getInfrastructure()).internalSeverity(Severity.ERROR).build();
        // Associated rather than reported, so that it only surfaces if the exception fails the build
        exceptionProblemRegistry.onProblem(exception, problem);
        return exception;
    }
}
