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
import org.gradle.api.provider.SetProperty;
import org.gradle.initialization.RootBuildLifecycleListener;
import org.gradle.internal.event.AnonymousListenerBroadcast;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Set;

public class DefaultFileSystemDefaultExcludesProvider implements FileSystemDefaultExcludesProvider {

    private ImmutableList<String> currentDefaultExcludes = GradleDefaultExcludes.DEFAULT_EXCLUDES;

    private final FileSystemDefaultExcludesState state;
    private final AnonymousListenerBroadcast<FileSystemDefaultExcludesListener> broadcast;

    public DefaultFileSystemDefaultExcludesProvider(ListenerManager listenerManager, FileSystemDefaultExcludesState state) {
        this.state = state;
        broadcast = listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener.class);

        listenerManager.addListener(new RootBuildLifecycleListener() {
            @Override
            public void afterStart() {
                state.reset(DefaultFileSystemDefaultExcludesProvider.this::applyDefaultExcludes);
            }
        });

        listenerManager.addListener(new BuildAdapter() {

            @Override
            public void settingsEvaluated(@NonNull Settings settings) {
                FileSystemSettings fileSystem = settings.getFileSystem();
                Set<String> excluded = finalValueOf(fileSystem.getExcludedPatterns());
                Set<String> included = finalValueOf(fileSystem.getIncludedPatterns());
                state.add(excluded, included, DefaultFileSystemDefaultExcludesProvider.this::applyDefaultExcludes);
            }
        });
    }

    /**
     * Reads the property and locks it, so that a later change fails.
     */
    private static Set<String> finalValueOf(SetProperty<String> property) {
        property.finalizeValue();
        property.disallowChanges();
        return property.get();
    }

    /**
     * Runs while the shared state is locked.
     */
    private void applyDefaultExcludes(ImmutableList<String> excludes) {
        currentDefaultExcludes = excludes;
        broadcast.getSource().onDefaultExcludesChanged(excludes);
    }

    @Override
    public List<String> getCurrentDefaultExcludes() {
        return currentDefaultExcludes;
    }

    @Override
    public void updateCurrentDefaultExcludes(Set<String> excludes) {
        state.replaceWith(excludes, this::applyDefaultExcludes);
    }
}
