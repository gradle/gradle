/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.internal.file;

import com.google.common.collect.ImmutableList;
import org.gradle.BuildAdapter;
import org.gradle.api.initialization.Settings;
import org.gradle.api.initialization.files.FileSystemSettings;
import org.gradle.api.internal.GradleInternal;
import org.gradle.api.provider.SetProperty;
import org.gradle.initialization.RootBuildLifecycleListener;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener;
import org.gradle.util.Path;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.Closeable;
import java.util.Collection;
import java.util.Set;

/**
 * Connects a build session to the {@linkplain BuildInvocationDefaultExcludes default excludes of the invocation}:
 * takes the patterns from the settings of its builds, and tells its listeners about each change.
 */
public class DefaultFileSystemDefaultExcludesProvider implements FileSystemDefaultExcludesProvider, Closeable {

    private final BuildInvocationDefaultExcludes defaultExcludes;
    private final FileSystemDefaultExcludesListener broadcast;

    public DefaultFileSystemDefaultExcludesProvider(ListenerManager listenerManager, BuildInvocationDefaultExcludes defaultExcludes) {
        this.defaultExcludes = defaultExcludes;
        this.broadcast = listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener.class).getSource();

        listenerManager.addListener(new RootBuildLifecycleListener() {
            @Override
            public void afterStart() {
                defaultExcludes.reset();
            }
        });

        listenerManager.addListener(new BuildAdapter() {

            @Override
            public void settingsEvaluated(@NonNull Settings settings) {
                FileSystemSettings fileSystem = settings.getFileSystem();
                Patterns patterns = new Patterns(finalValueOf(fileSystem.getExcludedPatterns()), finalValueOf(fileSystem.getIncludedPatterns()));
                Path buildPath = ((GradleInternal) settings.getGradle()).getIdentityPath();
                defaultExcludes.applySettings(buildPath, patterns);
            }
        });

        defaultExcludes.addListener(broadcast);
    }

    @Override
    public void close() {
        defaultExcludes.removeListener(broadcast);
    }

    /**
     * Reads the property and locks it, so that a later change fails.
     */
    private static Set<String> finalValueOf(SetProperty<String> property) {
        property.finalizeValue();
        property.disallowChanges();
        return property.get();
    }

    @Override
    public void registerBuild(Path buildPath) {
        defaultExcludes.registerBuild(buildPath);
    }

    @Override
    public @Nullable ImmutableList<String> getOwnDefaultExcludes(Path buildPath) {
        return defaultExcludes.getOwnDefaultExcludes(buildPath);
    }

    @Override
    public ImmutableList<String> getExcludesMissingFromSnapshots(Path buildPath) {
        return defaultExcludes.getExcludesMissingFromSnapshots(buildPath);
    }

    @Override
    public ImmutableList<String> getCommonExcludesMissingFromSnapshots() {
        return defaultExcludes.getCommonExcludesMissingFromSnapshots();
    }

    @Override
    public ImmutableList<String> getCommonDefaultExcludes() {
        return defaultExcludes.getCommonDefaultExcludes();
    }

    @Override
    public ImmutableList<String> getExcludesMissingFromSnapshots(Collection<String> excludes) {
        return defaultExcludes.getExcludesMissingFromSnapshots(excludes);
    }

    @Override
    public ImmutableList<String> getOutputExcludesMissingFromSnapshots(Path buildPath) {
        return defaultExcludes.getOutputExcludesMissingFromSnapshots(buildPath);
    }

    @Override
    public @Nullable ImmutableList<String> getCustomOutputExcludes(Path buildPath) {
        return defaultExcludes.getCustomOutputExcludes(buildPath);
    }

    @Override
    public ImmutableList<String> getSnapshotExcludes() {
        return defaultExcludes.getSnapshotExcludes();
    }

    @Override
    public long getGeneration() {
        return defaultExcludes.getGeneration();
    }

    @Override
    public void notifyCurrent(FileSystemDefaultExcludesListener listener) {
        defaultExcludes.notifyCurrent(listener);
    }

    @Override
    public State getState() {
        return defaultExcludes.getState();
    }

    @Override
    public void restoreState(State state) {
        defaultExcludes.restoreState(state);
    }
}
