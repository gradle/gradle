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

package org.gradle.internal.cc.impl.isolated;

import org.gradle.tooling.BuildAction;
import org.gradle.tooling.BuildController;
import org.gradle.tooling.model.GradleProject;
import org.gradle.tooling.model.gradle.BasicGradleProject;
import org.gradle.tooling.model.gradle.GradleBuild;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fetches the {@link GradleProject} model of the given projects, in the given order, and returns the task names of each project.
 */
public class FetchGradleProjectsInOrder implements BuildAction<Map<String, List<String>>> {

    private final List<String> buildTreePaths;

    public FetchGradleProjectsInOrder(List<String> buildTreePaths) {
        this.buildTreePaths = buildTreePaths;
    }

    @Override
    public Map<String, List<String>> execute(BuildController controller) {
        GradleBuild buildModel = controller.getBuildModel();
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (String buildTreePath : buildTreePaths) {
            GradleProject model = controller.getModel(findProject(buildModel, buildTreePath), GradleProject.class);
            List<String> taskNames = new ArrayList<>();
            model.getTasks().forEach(task -> taskNames.add(task.getName()));
            result.put(model.getBuildTreePath(), taskNames);
        }
        return result;
    }

    private static BasicGradleProject findProject(GradleBuild build, String buildTreePath) {
        for (BasicGradleProject project : build.getProjects()) {
            if (buildTreePath.equals(project.getBuildTreePath())) {
                return project;
            }
        }
        for (GradleBuild editableBuild : build.getEditableBuilds()) {
            for (BasicGradleProject project : editableBuild.getProjects()) {
                if (buildTreePath.equals(project.getBuildTreePath())) {
                    return project;
                }
            }
        }
        throw new IllegalArgumentException("Project not found: " + buildTreePath);
    }
}
