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

package org.gradle.initialization.buildsrc;

import org.gradle.api.Action;
import org.gradle.api.internal.GradleInternal;
import org.gradle.api.internal.SettingsInternal;
import org.gradle.api.internal.project.ProjectInternal;
import org.gradle.initialization.BuildLoader;
import org.gradle.internal.build.BuildState;
import org.gradle.internal.build.BuildStateRegistry;
import org.gradle.internal.build.StandAloneNestedBuild;

/**
 * Applies the {@link BuildSrcProjectConfigurationAction}s to the root project of a `buildSrc` build, once its projects are loaded.
 *
 * <p>This happens regardless of what caused the `buildSrc` build to be configured: building `buildSrc` for its containing build,
 * or a Tooling API client requesting a model for a project of `buildSrc` first.</p>
 */
public class BuildSrcConfiguringBuildLoader implements BuildLoader {
    private final BuildLoader delegate;
    private final BuildState currentBuild;
    private final BuildStateRegistry buildRegistry;
    private final Action<ProjectInternal> buildSrcRootProjectConfiguration;

    public BuildSrcConfiguringBuildLoader(
        BuildLoader delegate,
        BuildState currentBuild,
        BuildStateRegistry buildRegistry,
        Action<ProjectInternal> buildSrcRootProjectConfiguration
    ) {
        this.delegate = delegate;
        this.currentBuild = currentBuild;
        this.buildRegistry = buildRegistry;
        this.buildSrcRootProjectConfiguration = buildSrcRootProjectConfiguration;
    }

    @Override
    public void load(SettingsInternal settings, GradleInternal gradle) {
        delegate.load(settings, gradle);
        if (isBuildSrc()) {
            gradle.getOwner().getRootProject().applyToMutableState(buildSrcRootProjectConfiguration::execute);
        }
    }

    private boolean isBuildSrc() {
        return currentBuild instanceof StandAloneNestedBuild
            && buildRegistry.getBuildSrcNestedBuild(((StandAloneNestedBuild) currentBuild).getOwner()) == currentBuild;
    }
}
