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
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import org.apache.tools.ant.DirectoryScanner;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.file.FileSystemDefaultExcludesProvider.Patterns;
import org.gradle.internal.file.FileSystemDefaultExcludesProvider.State;
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.util.Path;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The default excludes of all builds of a build invocation.
 *
 * <p>A build that a {@code GradleBuild} task runs has a build session of its own, but reads the same file snapshots
 * and the same {@link DirectoryScanner} as the build that runs it. So the sessions of an invocation share this state,
 * and each one has a {@link FileSystemDefaultExcludesProvider} on top of it.</p>
 */
@ServiceScope(Scope.CrossBuildSession.class)
public class BuildInvocationDefaultExcludes {

    private final List<FileSystemDefaultExcludesListener> listeners = new CopyOnWriteArrayList<>();

    private volatile Resolved current = Resolved.of(GradleDefaultExcludes.DEFAULT_EXCLUDES, ImmutableMap.of());

    /**
     * The {@link DirectoryScanner} state that is part of the shared excludes. Any other state there is a change
     * by build logic, which is the deprecated way to configure the shared excludes.
     */
    private ImmutableSet<String> lastObservedDirectoryScannerState = GradleDefaultExcludes.DEFAULT_EXCLUDES_SET;

    private boolean initialized;

    /**
     * Counts the changes: odd from the start of a change until all listeners know it.
     */
    private final AtomicLong generation = new AtomicLong();

    /**
     * Adds a listener for the changes. It reads the current excludes itself, see {@link #getSnapshotExcludes()}.
     */
    public void addListener(FileSystemDefaultExcludesListener listener) {
        listeners.add(listener);
    }

    public void removeListener(FileSystemDefaultExcludesListener listener) {
        listeners.remove(listener);
    }

    /**
     * Tells the listener the current excludes. No change happens during the call.
     */
    public synchronized void notifyCurrent(FileSystemDefaultExcludesListener listener) {
        listener.onDefaultExcludesChanged(current.shared, current.snapshotExcludes);
    }

    public long getGeneration() {
        return generation.get();
    }

    /**
     * Takes the default excludes from the {@link DirectoryScanner} as they are, for a build that has no settings
     * script to set them in: a project that {@code ProjectBuilder} creates.
     */
    public synchronized void useDirectoryScannerState() {
        initialized = true;
        lastObservedDirectoryScannerState = ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());
        update(inStableOrder(lastObservedDirectoryScannerState), ImmutableMap.of(Path.ROOT, Patterns.NONE));
    }

    /**
     * The shared excludes that no build switches off. Shared snapshots leave out only these.
     */
    public ImmutableList<String> getSnapshotExcludes() {
        return current.snapshotExcludes;
    }

    public synchronized void reset() {
        initialized = true;
        DirectoryScanner.resetDefaultExcludes();
        // Ant's list may differ from Gradle's copy of it
        lastObservedDirectoryScannerState = ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());
        // The root build is registered before it starts
        update(GradleDefaultExcludes.DEFAULT_EXCLUDES, ImmutableMap.of(Path.ROOT, Patterns.NONE));
    }

    public synchronized void applySettings(Path buildPath, Patterns patterns) {
        ImmutableList<String> shared = current.shared;
        ImmutableSet<String> fromAnt = ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());
        if (!fromAnt.equals(lastObservedDirectoryScannerState)) {
            warnAntMutationDeprecated();
            shared = inStableOrder(fromAnt);
            lastObservedDirectoryScannerState = fromAnt;
        }
        update(shared, withPatterns(buildPath, patterns));
    }

    public synchronized void registerBuild(Path buildPath) {
        if (!initialized) {
            // The daemon keeps the changes that an earlier build made to the DirectoryScanner. The configuration cache
            // reads files to check its entry before the root build starts, so this cannot wait for the start.
            reset();
        }
        if (!current.patternsByBuild.containsKey(buildPath)) {
            update(current.shared, withPatterns(buildPath, Patterns.NONE));
        }
    }

    public @Nullable ImmutableList<String> getOwnDefaultExcludes(Path buildPath) {
        return current.ownExcludes.get(buildPath);
    }

    public ImmutableList<String> getExcludesMissingFromSnapshots(Path buildPath) {
        Resolved resolved = current;
        return resolved.missingFromSnapshots.getOrDefault(buildPath, resolved.sharedMissingFromSnapshots);
    }

    public ImmutableList<String> getCommonExcludesMissingFromSnapshots() {
        return current.commonMissingFromSnapshots;
    }

    public ImmutableList<String> getCommonDefaultExcludes() {
        return current.commonExcludes;
    }

    public ImmutableList<String> getExcludesMissingFromSnapshots(Collection<String> defaultExcludes) {
        return Resolved.minus(ImmutableList.copyOf(defaultExcludes), current.snapshotExcludes);
    }

    public ImmutableList<String> getOutputExcludesMissingFromSnapshots(Path buildPath) {
        Resolved resolved = current;
        return Resolved.minus(resolved.getOutputExcludes(buildPath), resolved.snapshotExcludes);
    }

    public @Nullable ImmutableList<String> getCustomOutputExcludes(Path buildPath) {
        ImmutableList<String> excludes = current.getOutputExcludes(buildPath);
        return ImmutableSet.copyOf(excludes).equals(GradleDefaultExcludes.DEFAULT_EXCLUDES_SET) ? null : excludes;
    }

    public State getState() {
        Resolved resolved = current;
        return new State(resolved.shared, resolved.patternsByBuild);
    }

    public synchronized void restoreState(State state) {
        initialized = true;
        syncDirectoryScanner(state.getSharedExcludes());
        update(state.getSharedExcludes(), ImmutableMap.copyOf(state.getPatternsByBuild()));
    }

    private ImmutableMap<Path, Patterns> withPatterns(Path buildPath, Patterns patterns) {
        Map<Path, Patterns> result = new LinkedHashMap<>(current.patternsByBuild);
        result.put(buildPath, patterns);
        return ImmutableMap.copyOf(result);
    }

    private synchronized void update(ImmutableList<String> shared, ImmutableMap<Path, Patterns> patternsByBuild) {
        generation.incrementAndGet();
        try {
            current = Resolved.of(shared, patternsByBuild);
            for (FileSystemDefaultExcludesListener listener : listeners) {
                listener.onDefaultExcludesChanged(current.shared, current.snapshotExcludes);
            }
        } finally {
            generation.incrementAndGet();
        }
    }

    /**
     * Ant keeps its default excludes in a set without an order.
     */
    private static ImmutableList<String> inStableOrder(Set<String> excludes) {
        ImmutableList.Builder<String> result = ImmutableList.builder();
        GradleDefaultExcludes.DEFAULT_EXCLUDES.stream().filter(excludes::contains).forEach(result::add);
        excludes.stream().filter(it -> !GradleDefaultExcludes.DEFAULT_EXCLUDES_SET.contains(it)).sorted().forEach(result::add);
        return result.build();
    }

    private void syncDirectoryScanner(Collection<String> excludes) {
        for (String oldExclude : DirectoryScanner.getDefaultExcludes()) {
            if (!excludes.contains(oldExclude)) {
                DirectoryScanner.removeDefaultExclude(oldExclude);
            }
        }
        for (String exclude : excludes) {
            DirectoryScanner.addDefaultExclude(exclude);
        }
        lastObservedDirectoryScannerState = ImmutableSet.copyOf(excludes);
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

    /**
     * The default excludes of all builds, derived from the shared excludes and the patterns of each build.
     */
    private static final class Resolved {
        private final ImmutableList<String> shared;
        private final ImmutableMap<Path, Patterns> patternsByBuild;
        private final ImmutableMap<Path, ImmutableList<String>> ownExcludes;

        /**
         * The shared excludes that no build switches off. Snapshots are shared by all builds and also used for outputs,
         * so they can leave out only these.
         */
        private final ImmutableList<String> snapshotExcludes;
        private final ImmutableList<String> commonExcludes;
        private final ImmutableMap<Path, ImmutableList<String>> missingFromSnapshots;
        private final ImmutableList<String> commonMissingFromSnapshots;
        private final ImmutableList<String> sharedMissingFromSnapshots;

        private Resolved(
            ImmutableList<String> shared,
            ImmutableMap<Path, Patterns> patternsByBuild,
            ImmutableMap<Path, ImmutableList<String>> ownExcludes,
            ImmutableList<String> snapshotExcludes,
            ImmutableList<String> commonExcludes,
            ImmutableMap<Path, ImmutableList<String>> missingFromSnapshots,
            ImmutableList<String> commonMissingFromSnapshots,
            ImmutableList<String> sharedMissingFromSnapshots
        ) {
            this.shared = shared;
            this.patternsByBuild = patternsByBuild;
            this.ownExcludes = ownExcludes;
            this.snapshotExcludes = snapshotExcludes;
            this.commonExcludes = commonExcludes;
            this.missingFromSnapshots = missingFromSnapshots;
            this.commonMissingFromSnapshots = commonMissingFromSnapshots;
            this.sharedMissingFromSnapshots = sharedMissingFromSnapshots;
        }

        static Resolved of(ImmutableList<String> shared, ImmutableMap<Path, Patterns> patternsByBuild) {
            ImmutableMap.Builder<Path, ImmutableList<String>> ownExcludes = ImmutableMap.builder();
            Set<String> common = null;
            for (Map.Entry<Path, Patterns> entry : patternsByBuild.entrySet()) {
                ImmutableList<String> excludes = shared;
                if (!entry.getValue().isEmpty()) {
                    excludes = resolve(shared, entry.getValue());
                    ownExcludes.put(entry.getKey(), excludes);
                }
                if (common == null) {
                    common = new LinkedHashSet<>(excludes);
                } else {
                    common.retainAll(ImmutableSet.copyOf(excludes));
                }
            }
            ImmutableList<String> commonExcludes = common == null ? shared : ImmutableList.copyOf(common);
            ImmutableSet<String> sharedSet = ImmutableSet.copyOf(shared);
            ImmutableList<String> snapshotExcludes = commonExcludes.stream().filter(sharedSet::contains).collect(ImmutableList.toImmutableList());

            ImmutableMap<Path, ImmutableList<String>> own = ownExcludes.build();
            ImmutableMap.Builder<Path, ImmutableList<String>> missing = ImmutableMap.builder();
            own.forEach((build, excludes) -> missing.put(build, minus(excludes, snapshotExcludes)));
            return new Resolved(shared, patternsByBuild, own, snapshotExcludes, commonExcludes, missing.build(), minus(commonExcludes, snapshotExcludes), minus(shared, snapshotExcludes));
        }

        /**
         * Outputs ignore the excluded patterns of a build, but contain the files that it includes.
         */
        private ImmutableList<String> getOutputExcludes(Path buildPath) {
            return minus(shared, patternsByBuild.getOrDefault(buildPath, Patterns.NONE).getIncluded());
        }

        private static ImmutableList<String> resolve(ImmutableList<String> shared, Patterns patterns) {
            Set<String> result = new LinkedHashSet<>(shared);
            result.addAll(patterns.getExcluded());
            patterns.getIncluded().forEach(result::remove);
            return ImmutableList.copyOf(result);
        }

        private static ImmutableList<String> minus(ImmutableList<String> excludes, ImmutableList<String> others) {
            Set<String> result = new LinkedHashSet<>(excludes);
            others.forEach(result::remove);
            return ImmutableList.copyOf(result);
        }
    }
}
