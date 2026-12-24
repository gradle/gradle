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
import com.google.common.collect.ImmutableSet;
import org.apache.tools.ant.DirectoryScanner;
import org.gradle.BuildAdapter;
import org.gradle.api.initialization.Settings;
import org.gradle.api.initialization.files.FileSystemSettings;
import org.gradle.api.provider.SetProperty;
import org.gradle.initialization.RootBuildLifecycleListener;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.event.AnonymousListenerBroadcast;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;
import org.jspecify.annotations.NonNull;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class DefaultFileSystemDefaultExcludesProvider implements FileSystemDefaultExcludesProvider {

    private ImmutableList<String> currentDefaultExcludes = GradleDefaultExcludes.DEFAULT_EXCLUDES;

    /**
     * What Gradle last wrote to {@link DirectoryScanner}. Any other state there is a change by the user,
     * the deprecated legacy path.
     *
     * <p>Static like the state it describes: a build run by a GradleBuild task has its own build session
     * and so its own provider, and what one provider writes is no change by the user for the other.
     * Guarded by {@link #DIRECTORY_SCANNER_LOCK}, as such builds can run in parallel.</p>
     */
    private static ImmutableSet<String> lastWrittenDirectoryScannerState = GradleDefaultExcludes.DEFAULT_EXCLUDES_SET;
    private static final Object DIRECTORY_SCANNER_LOCK = new Object();

    /**
     * The DirectoryScanner state that this provider has taken into account. What differs from it came from
     * the user or from a build in another session, and is added to the accumulated changes.
     */
    private ImmutableSet<String> lastObservedDirectoryScannerState = GradleDefaultExcludes.DEFAULT_EXCLUDES_SET;

    /**
     * The changes made through {@link DirectoryScanner}, the deprecated path, and the patterns of builds
     * in other sessions. A later script can undo what an earlier one did, so a pattern is in at most one
     * of the two sets.
     *
     * <p>The sets keep their order, because the file system access compares the resulting lists and drops
     * its state when they differ.</p>
     */
    private final Set<String> accumulatedAdditions = new LinkedHashSet<>();
    private final Set<String> accumulatedRemovals = new LinkedHashSet<>();

    /**
     * The patterns of {@link FileSystemSettings} of every settings script seen in this build
     * invocation. Each build has its own settings, and the default excludes are global, so the
     * patterns of all builds add up. They apply on top of the {@link DirectoryScanner} changes,
     * and an included pattern wins over the same excluded pattern.
     */
    private final Set<String> excludedPatterns = new LinkedHashSet<>();
    private final Set<String> includedPatterns = new LinkedHashSet<>();

    private final AnonymousListenerBroadcast<FileSystemDefaultExcludesListener> broadcast;

    public DefaultFileSystemDefaultExcludesProvider(ListenerManager listenerManager) {
        broadcast = listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener.class);

        listenerManager.addListener(new RootBuildLifecycleListener() {
            @Override
            public void afterStart() {
                currentDefaultExcludes = GradleDefaultExcludes.DEFAULT_EXCLUDES;
                // Snapshot the freshly-reset DirectoryScanner state rather than assuming it
                // matches GradleDefaultExcludes.DEFAULT_EXCLUDES_SET. If Ant's DEFAULTEXCLUDES
                // ever drifts from our port, the user-mutation diff still works correctly and
                // we don't emit false-positive deprecations.
                synchronized (DIRECTORY_SCANNER_LOCK) {
                    DirectoryScanner.resetDefaultExcludes();
                    lastObservedDirectoryScannerState = ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());
                    lastWrittenDirectoryScannerState = lastObservedDirectoryScannerState;
                }
                accumulatedAdditions.clear();
                accumulatedRemovals.clear();
                excludedPatterns.clear();
                includedPatterns.clear();
                broadcast.getSource().onDefaultExcludesChanged(currentDefaultExcludes);
            }
        });

        listenerManager.addListener(new BuildAdapter() {

            @Override
            public void settingsEvaluated(@NonNull Settings settings) {
                FileSystemSettings fileSystem = settings.getFileSystem();
                Set<String> excluded = finalValueOf(fileSystem.getExcludedPatterns());
                Set<String> included = finalValueOf(fileSystem.getIncludedPatterns());
                excludedPatterns.addAll(excluded);
                includedPatterns.addAll(included);

                boolean changedByUser;
                Set<String> resolved;
                synchronized (DIRECTORY_SCANNER_LOCK) {
                    Set<String> fromAnt = ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());
                    changedByUser = !fromAnt.equals(lastWrittenDirectoryScannerState);
                    accumulateDelta(lastObservedDirectoryScannerState, fromAnt);
                    resolved = resolveDefaultExcludes();
                    syncDirectoryScanner(resolved);
                }
                // The change may come from an init script or another build, so it counts even
                // if these settings use the new API.
                if (changedByUser) {
                    warnAntMutationDeprecated();
                }
                applyDefaultExcludes(resolved);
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

    private Set<String> resolveDefaultExcludes() {
        Set<String> resolved = new LinkedHashSet<>(GradleDefaultExcludes.DEFAULT_EXCLUDES);
        resolved.addAll(accumulatedAdditions);
        resolved.removeAll(accumulatedRemovals);
        resolved.addAll(excludedPatterns);
        resolved.removeAll(includedPatterns);
        return resolved;
    }

    private void applyDefaultExcludes(Set<String> resolved) {
        currentDefaultExcludes = ImmutableList.copyOf(resolved);
        broadcast.getSource().onDefaultExcludesChanged(currentDefaultExcludes);
    }

    @Override
    public List<String> getCurrentDefaultExcludes() {
        return currentDefaultExcludes;
    }

    @Override
    public void updateCurrentDefaultExcludes(Set<String> excludes) {
        synchronized (DIRECTORY_SCANNER_LOCK) {
            syncDirectoryScanner(excludes);
        }

        // Re-derive the accumulators from the supplied state so a later settingsEvaluated
        // call (which is unusual after this point but defensible) stacks correctly on top.
        accumulatedAdditions.clear();
        accumulatedRemovals.clear();
        excludedPatterns.clear();
        includedPatterns.clear();
        accumulateDelta(GradleDefaultExcludes.DEFAULT_EXCLUDES_SET, excludes);

        applyDefaultExcludes(excludes);
    }

    /**
     * Records the diff between {@code before} and {@code after} into the running accumulators.
     * A pattern that was added cancels an earlier removal of it, and a pattern that was removed
     * cancels an earlier addition of it.
     */
    private void accumulateDelta(Set<String> before, Set<String> after) {
        for (String e : after) {
            if (!before.contains(e)) {
                accumulatedAdditions.add(e);
                accumulatedRemovals.remove(e);
            }
        }
        for (String e : before) {
            if (!after.contains(e)) {
                accumulatedRemovals.add(e);
                accumulatedAdditions.remove(e);
            }
        }
    }

    private void syncDirectoryScanner(Set<String> excludes) {
        for (String oldExclude : DirectoryScanner.getDefaultExcludes()) {
            if (!excludes.contains(oldExclude)) {
                DirectoryScanner.removeDefaultExclude(oldExclude);
            }
        }
        for (String exclude : excludes) {
            DirectoryScanner.addDefaultExclude(exclude);
        }
        // These differ only while a build run by a GradleBuild task has its own provider
        lastObservedDirectoryScannerState = ImmutableSet.copyOf(excludes);
        lastWrittenDirectoryScannerState = lastObservedDirectoryScannerState;
    }

    private static void warnAntMutationDeprecated() {
        DeprecationLogger.deprecateAction("Mutating org.apache.tools.ant.DirectoryScanner default excludes")
            .withAdvice("Use settings.fileSystem in settings.gradle(.kts) instead. " +
                "For example: fileSystem.excludedPatterns.add(\"**/node_modules/**\") to exclude files, " +
                "or fileSystem.includedPatterns.add(\"**/.gitignore\") to switch off a default exclude.")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "directoryscanner_default_excludes_deprecation")
            .nagUser();
    }
}
