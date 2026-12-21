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

package org.gradle.internal.file;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Sets;
import org.apache.tools.ant.DirectoryScanner;
import org.gradle.api.initialization.files.FileSystemSettings;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The patterns of {@link FileSystemSettings} of every settings script of one Gradle invocation.
 *
 * <p>Each build has its own settings, and the default excludes are global, so the patterns of all builds add up.
 * A build run by a {@code GradleBuild} task has its own build session. It shares this state with the outer build,
 * so each of the two sees the patterns of the other.</p>
 *
 * <p>The sets keep their order, because the file system access compares the resulting lists and drops
 * its state when they differ.</p>
 */
@ServiceScope(Scope.CrossBuildSession.class)
public class FileSystemDefaultExcludesState {

    private final Set<String> excludedPatterns = new LinkedHashSet<>();
    private final Set<String> includedPatterns = new LinkedHashSet<>();

    /**
     * Forgets all patterns.
     *
     * @return the default excludes that result
     */
    public synchronized ImmutableList<String> reset() {
        excludedPatterns.clear();
        includedPatterns.clear();
        return resolve();
    }

    /**
     * Adds the patterns of one settings script.
     *
     * @return the default excludes that result
     */
    public synchronized ImmutableList<String> add(Set<String> excluded, Set<String> included) {
        excludedPatterns.addAll(excluded);
        includedPatterns.addAll(included);
        return resolve();
    }

    /**
     * Replaces all patterns with the ones that give the given default excludes.
     *
     * @return the default excludes that result
     */
    public synchronized ImmutableList<String> replaceWith(Set<String> defaultExcludes) {
        excludedPatterns.clear();
        includedPatterns.clear();
        excludedPatterns.addAll(Sets.difference(defaultExcludes, GradleDefaultExcludes.DEFAULT_EXCLUDES_SET));
        includedPatterns.addAll(Sets.difference(GradleDefaultExcludes.DEFAULT_EXCLUDES_SET, defaultExcludes));
        return resolve();
    }

    /**
     * The built-in patterns, plus the excluded patterns, minus the included patterns.
     * An included pattern wins over the same excluded pattern.
     */
    private ImmutableList<String> resolve() {
        Set<String> resolved = new LinkedHashSet<>(GradleDefaultExcludes.DEFAULT_EXCLUDES);
        resolved.addAll(excludedPatterns);
        resolved.removeAll(includedPatterns);
        copyToDirectoryScanner(resolved);
        return ImmutableList.copyOf(resolved);
    }

    /**
     * Gives Ant tasks that run in this process the same default excludes.
     */
    private static void copyToDirectoryScanner(Set<String> excludes) {
        for (String oldExclude : DirectoryScanner.getDefaultExcludes()) {
            if (!excludes.contains(oldExclude)) {
                DirectoryScanner.removeDefaultExclude(oldExclude);
            }
        }
        for (String exclude : excludes) {
            DirectoryScanner.addDefaultExclude(exclude);
        }
    }
}
