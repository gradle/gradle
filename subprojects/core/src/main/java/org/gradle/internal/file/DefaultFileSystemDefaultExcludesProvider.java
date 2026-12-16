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
     * The DirectoryScanner state we last observed or wrote ourselves. Used to detect user-side
     * mutations to {@link DirectoryScanner} (the deprecated legacy path) without false-positives
     * from the mirror writes this class performs in {@link #syncDirectoryScanner(Set)}.
     *
     * <p>Initialized to {@link DirectoryScanner#getDefaultExcludes()} immediately after
     * {@link DirectoryScanner#resetDefaultExcludes()} in {@code afterStart}, so the user-mutation
     * diff stays correct even if Ant's {@code DEFAULTEXCLUDES} ever drifts from
     * {@link GradleDefaultExcludes#DEFAULT_EXCLUDES_SET} (the parity test would catch the drift,
     * but we shouldn't emit false-positive deprecation warnings if it slips through).</p>
     */
    private ImmutableSet<String> lastObservedDirectoryScannerState = GradleDefaultExcludes.DEFAULT_EXCLUDES_SET;

    /**
     * The changes made through {@link DirectoryScanner}, the deprecated path, in the order the
     * settings scripts made them. That state is process-global, so a later script can undo what
     * an earlier one did.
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
                DirectoryScanner.resetDefaultExcludes();
                currentDefaultExcludes = GradleDefaultExcludes.DEFAULT_EXCLUDES;
                // Snapshot the freshly-reset DirectoryScanner state rather than assuming it
                // matches GradleDefaultExcludes.DEFAULT_EXCLUDES_SET. If Ant's DEFAULTEXCLUDES
                // ever drifts from our port, the user-mutation diff still works correctly and
                // we don't emit false-positive deprecations.
                lastObservedDirectoryScannerState = ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());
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
                ImmutableSet<String> fromAnt = ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());

                // Compare against what we last wrote/observed, not against the original baseline:
                // otherwise our own mirror writes from a previous settings.gradle would look like
                // user-side Ant mutations and trigger false-positive deprecations.
                // The change may come from an init script or another build, so it counts even
                // if these settings use the new API.
                if (!fromAnt.equals(lastObservedDirectoryScannerState)) {
                    warnAntMutationDeprecated();
                    accumulateDelta(lastObservedDirectoryScannerState, fromAnt);
                }
                excludedPatterns.addAll(excluded);
                includedPatterns.addAll(included);

                Set<String> resolved = new LinkedHashSet<>(GradleDefaultExcludes.DEFAULT_EXCLUDES);
                resolved.addAll(accumulatedAdditions);
                resolved.removeAll(accumulatedRemovals);
                resolved.addAll(excludedPatterns);
                resolved.removeAll(includedPatterns);

                syncDirectoryScanner(resolved);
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

    private void applyDefaultExcludes(Set<String> resolved) {
        lastObservedDirectoryScannerState = ImmutableSet.copyOf(resolved);
        currentDefaultExcludes = ImmutableList.copyOf(resolved);
        broadcast.getSource().onDefaultExcludesChanged(currentDefaultExcludes);
    }

    @Override
    public List<String> getCurrentDefaultExcludes() {
        return currentDefaultExcludes;
    }

    @Override
    public void updateCurrentDefaultExcludes(Set<String> excludes) {
        syncDirectoryScanner(excludes);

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

    private static void syncDirectoryScanner(Set<String> excludes) {
        for (String oldExclude : DirectoryScanner.getDefaultExcludes()) {
            if (!excludes.contains(oldExclude)) {
                DirectoryScanner.removeDefaultExclude(oldExclude);
            }
        }
        for (String exclude : excludes) {
            DirectoryScanner.addDefaultExclude(exclude);
        }
    }

    private static void warnAntMutationDeprecated() {
        DeprecationLogger.deprecateAction("Mutating org.apache.tools.ant.DirectoryScanner default excludes")
            .withAdvice("Use settings.fileSystem in settings.gradle(.kts) instead. " +
                "For example: fileSystem.excludedPatterns.add(\"**/node_modules/**\").")
            .willBeRemovedInGradle10()
            .withUpgradeGuideSection(9, "directoryscanner_default_excludes_deprecation")
            .nagUser();
    }
}
