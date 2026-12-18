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

package org.gradle.configuration;

import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.util.Path;
import org.gradle.internal.service.scopes.ServiceScope;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.function.Function;

/**
 * Lets the configuration cache prepare the root build without configuring its projects,
 * so it can configure only the projects it needs. Used by incremental configuration.
 */
@NullMarked
@ServiceScope(Scope.BuildTree.class)
public class ProjectConfigurationDeferral {

    private volatile boolean isDeferred;
    private volatile @Nullable Runnable deferredConfiguration;
    private volatile @Nullable Function<Path, @Nullable Object> taskPlaceholders;
    private volatile @Nullable Function<Path, @Nullable ModuleVersionIdentifier> storedModuleIds;

    public boolean isDeferred() {
        return isDeferred;
    }

    public void setDeferred(boolean deferred) {
        isDeferred = deferred;
    }

    void defer(Runnable configuration) {
        deferredConfiguration = configuration;
    }

    /**
     * Configures the projects as the build would have done without the deferral.
     */
    public void runDeferredConfiguration() {
        Runnable configuration = deferredConfiguration;
        deferredConfiguration = null;
        if (configuration != null) {
            configuration.run();
        }
    }

    public void discardDeferredConfiguration() {
        deferredConfiguration = null;
    }

    /**
     * Lets task paths of projects that are not configured resolve to stand-ins, see {@link #placeholderFor(Path)}.
     */
    public void setTaskPlaceholders(@Nullable Function<Path, @Nullable Object> taskPlaceholders) {
        this.taskPlaceholders = taskPlaceholders;
    }

    /**
     * A stand-in for the task with the given absolute path, or {@code null} when the task must be resolved as usual.
     */
    public @Nullable Object placeholderFor(Path taskPath) {
        Function<Path, @Nullable Object> placeholders = taskPlaceholders;
        return placeholders == null ? null : placeholders.apply(taskPath);
    }

    /**
     * Lets the group and version of projects that are not configured come from their stored metadata, see {@link #storedModuleIdOf(Path)}.
     */
    public void setStoredModuleIds(@Nullable Function<Path, @Nullable ModuleVersionIdentifier> storedModuleIds) {
        this.storedModuleIds = storedModuleIds;
    }

    public boolean isRestoringProjects() {
        return storedModuleIds != null;
    }

    /**
     * The stored module identity of a project that is not configured, or {@code null} when the project must be configured to know it.
     */
    public @Nullable ModuleVersionIdentifier storedModuleIdOf(Path projectIdentityPath) {
        Function<Path, @Nullable ModuleVersionIdentifier> ids = storedModuleIds;
        return ids == null ? null : ids.apply(projectIdentityPath);
    }
}
