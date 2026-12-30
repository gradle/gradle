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

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Sets;
import org.gradle.BuildAdapter;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.initialization.Settings;
import org.gradle.api.initialization.files.FileSystemSettings;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.util.internal.DirectoryScannerExcludes;
import org.gradle.initialization.RootBuildLifecycleListener;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.event.AnonymousListenerBroadcast;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;

import java.util.List;
import java.util.Set;

public class DefaultFileSystemDefaultExcludesProvider implements FileSystemDefaultExcludesProvider {

    private final FileSystemExcludesState state;
    private final AnonymousListenerBroadcast<FileSystemDefaultExcludesListener> broadcast;

    public DefaultFileSystemDefaultExcludesProvider(ListenerManager listenerManager, FileSystemExcludesState state) {
        this.state = state;
        broadcast = listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener.class);

        listenerManager.addListener(new RootBuildLifecycleListener() {
            @Override
            public void afterStart() {
                state.reset(broadcast.getSource());
            }
        });

        listenerManager.addListener(new BuildAdapter() {

            @Override
            public void settingsEvaluated(Settings settings) {
                FileSystemSettings fileSystem = settings.getFileSystem();
                Set<String> disabled = finalValueOf(fileSystem.getDisabledDefaultExcludePatterns());
                Set<String> excluded = finalValueOf(fileSystem.getExcludedPatterns());
                validateDisabledPatterns(disabled);
                boolean changedInAnt = DirectoryScannerExcludes.hasUserChanges();
                state.update(
                    current -> {
                        Set<String> withAnt = DirectoryScannerExcludes.applyUserChanges(current);
                        return Sets.union(Sets.difference(withAnt, disabled), excluded).immutableCopy();
                    },
                    broadcast.getSource()
                );
                if (changedInAnt) {
                    warnAntMutationDeprecated();
                }
            }
        });
    }

    /**
     * Reads the property and locks it, so that a later change fails.
     */
    private static Set<String> finalValueOf(SetProperty<String> property) {
        property.finalizeValue();
        return property.get();
    }

    private static void validateDisabledPatterns(Set<String> disabled) {
        Set<String> unknown = Sets.difference(disabled, GradleDefaultExcludes.DEFAULT_EXCLUDES);
        if (!unknown.isEmpty()) {
            throw new InvalidUserDataException(String.format(
                "Cannot disable default exclude patterns %s, because they are not built-in patterns. The built-in patterns are %s.",
                unknown, GradleDefaultExcludes.DEFAULT_EXCLUDES));
        }
    }

    @Override
    public List<String> getCurrentDefaultExcludes() {
        return state.getExcludes();
    }

    @Override
    public void updateCurrentDefaultExcludes(Set<String> excludes) {
        state.update(current -> ImmutableSet.copyOf(excludes), broadcast.getSource());
    }

    private static void warnAntMutationDeprecated() {
        DeprecationLogger.deprecateAction("Mutating org.apache.tools.ant.DirectoryScanner default excludes")
            .withAdvice("Use settings.fileSystem in settings.gradle(.kts) instead. " +
                "For example: fileSystem.disabledDefaultExcludePatterns.add(\"**/.gitignore\") to disable a built-in default exclude, " +
                "or fileSystem.excludedPatterns.add(\"**/node_modules/**\") to exclude files.")
            .willBecomeAnErrorInGradle10()
            .withUpgradeGuideSection(9, "directoryscanner_default_excludes_deprecation")
            .nagUser();
    }
}
