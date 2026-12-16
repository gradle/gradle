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
     * The default excludes of the given build that some other build does not have. Shared snapshots contain the files they match.
     */
    ImmutableList<String> getExcludesMissingFromSnapshots(Path buildPath);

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
