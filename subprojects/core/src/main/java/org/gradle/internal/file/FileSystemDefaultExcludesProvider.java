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
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener;
import org.gradle.internal.service.scopes.ListenerService;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.util.Path;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Map;

/**
 * Provides default excludes for file system traversing.
 *
 * <p>The shared excludes are Gradle's built-in ones plus the changes made through Ant's {@code DirectoryScanner}.
 * Each build can have its own patterns on top of them.</p>
 */
@ListenerService
@ServiceScope(Scope.BuildSession.class)
public interface FileSystemDefaultExcludesProvider {

    /**
     * Makes a build known before it reads files, so that snapshots keep all files that the build can see.
     */
    void registerBuild(Path buildPath);

    /**
     * The default excludes of the given build, or null when it has no patterns of its own and uses the shared excludes.
     */
    @Nullable
    ImmutableList<String> getOwnDefaultExcludes(Path buildPath);

    /**
     * The default excludes of the given build that shared snapshots do not apply. Shared snapshots contain the files they match.
     */
    ImmutableList<String> getExcludesMissingFromSnapshots(Path buildPath);

    /**
     * The default excludes that all builds have in common and that shared snapshots do not apply.
     */
    ImmutableList<String> getCommonExcludesMissingFromSnapshots();

    /**
     * The default excludes that all builds have in common. They apply to files that belong to no build.
     *
     * <p>They change while the builds are configured: a build has no patterns until its settings script has run.</p>
     */
    ImmutableList<String> getCommonDefaultExcludes();

    /**
     * Of the given default excludes, those that shared snapshots do not apply.
     */
    ImmutableList<String> getExcludesMissingFromSnapshots(Collection<String> defaultExcludes);

    /**
     * The default excludes for the outputs of the given build that shared snapshots do not apply.
     *
     * <p>Outputs contain the files that match the excluded patterns of the build. Another build can load the outputs
     * from the build cache, and must get all files.</p>
     */
    ImmutableList<String> getOutputExcludesMissingFromSnapshots(Path buildPath);

    /**
     * The default excludes for the outputs of the given build, or null when they are the built-in ones.
     */
    @Nullable
    ImmutableList<String> getCustomOutputExcludes(Path buildPath);

    /**
     * The default excludes that shared snapshots apply: the shared excludes that no build switches off.
     */
    ImmutableList<String> getSnapshotExcludes();

    /**
     * The number of the current state of the default excludes. It is odd from the start of a change until the
     * shared snapshots apply it. A reader that combines snapshots with a list of this provider reads both again
     * when the number differs after the read.
     */
    long getGeneration();

    /**
     * Tells the listener the current excludes. No change happens during the call.
     */
    void notifyCurrent(FileSystemDefaultExcludesListener listener);

    State getState();

    void restoreState(State state);

    /**
     * What is needed to bring back the default excludes of all builds.
     */
    final class State {
        private final ImmutableList<String> sharedExcludes;
        private final Map<Path, Patterns> patternsByBuild;

        public State(Collection<String> sharedExcludes, Map<Path, Patterns> patternsByBuild) {
            this.sharedExcludes = ImmutableList.copyOf(sharedExcludes);
            this.patternsByBuild = patternsByBuild;
        }

        public ImmutableList<String> getSharedExcludes() {
            return sharedExcludes;
        }

        public Map<Path, Patterns> getPatternsByBuild() {
            return patternsByBuild;
        }
    }

    /**
     * The patterns that a build sets in its settings.
     */
    final class Patterns {
        public static final Patterns NONE = new Patterns(ImmutableList.of(), ImmutableList.of());

        private final ImmutableList<String> excluded;
        private final ImmutableList<String> included;

        public Patterns(Collection<String> excluded, Collection<String> included) {
            this.excluded = ImmutableList.copyOf(excluded);
            this.included = ImmutableList.copyOf(included);
        }

        public ImmutableList<String> getExcluded() {
            return excluded;
        }

        public ImmutableList<String> getIncluded() {
            return included;
        }

        public boolean isEmpty() {
            return excluded.isEmpty() && included.isEmpty();
        }
    }
}
