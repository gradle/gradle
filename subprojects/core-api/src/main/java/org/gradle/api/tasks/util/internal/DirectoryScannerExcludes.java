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

package org.gradle.api.tasks.util.internal;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Sets;
import org.apache.tools.ant.DirectoryScanner;
import org.gradle.api.InvalidUserCodeException;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;
import org.jspecify.annotations.NullMarked;

import java.util.Set;
import java.util.TreeSet;

/**
 * Connects Gradle's default excludes to Ant's {@link DirectoryScanner}.
 * <p>
 * Settings scripts may change the patterns of the {@link DirectoryScanner}, and Gradle applies the changes. Any later
 * change is an error.
 * <p>
 * The state is static because the state of the {@link DirectoryScanner} is static. Remove this class in Gradle 10.
 */
@NullMarked
public final class DirectoryScannerExcludes {

    /**
     * The patterns that Gradle last wrote. If the {@link DirectoryScanner} has other patterns, the user changed them.
     */
    private static ImmutableSet<String> lastWritten = GradleDefaultExcludes.DEFAULT_EXCLUDES;

    /**
     * Whether a change by the user is an error.
     */
    private static boolean frozen;

    private DirectoryScannerExcludes() {
    }

    /**
     * Writes the patterns, and allows users to change the patterns. Must be called when a root build starts.
     */
    public static synchronized void reset(ImmutableSet<String> excludes) {
        write(excludes);
        frozen = false;
    }

    /**
     * Writes the patterns, and makes any later change by the user an error. Must be called after each settings script runs.
     */
    public static synchronized void freeze(ImmutableSet<String> excludes) {
        write(excludes);
        frozen = true;
    }

    /**
     * Applies the user's additions and removals to the given patterns, and returns the result.
     */
    public static synchronized ImmutableSet<String> applyUserChanges(Set<String> excludes) {
        Set<String> current = current();
        Set<String> removed = Sets.difference(lastWritten, current);
        Set<String> added = Sets.difference(current, lastWritten);
        return Sets.union(Sets.difference(excludes, removed), added).immutableCopy();
    }

    public static synchronized boolean hasUserChanges() {
        return !lastWritten.equals(current());
    }

    /**
     * Fails if the user changed the patterns after {@link #freeze}. Must be called at each use of the default
     * excludes, so that the build fails before Gradle uses outdated patterns.
     */
    public static synchronized void assertUnchanged() {
        if (frozen && hasUserChanges()) {
            throw new InvalidUserCodeException(String.format(
                "Cannot change default excludes during the build. They were changed from %s to %s. Use settings.fileSystem in settings.gradle(.kts) instead.",
                new TreeSet<>(lastWritten), new TreeSet<>(current())));
        }
    }

    private static void write(ImmutableSet<String> excludes) {
        for (String exclude : DirectoryScanner.getDefaultExcludes()) {
            if (!excludes.contains(exclude)) {
                DirectoryScanner.removeDefaultExclude(exclude);
            }
        }
        excludes.forEach(DirectoryScanner::addDefaultExclude);
        lastWritten = excludes;
    }

    private static ImmutableSet<String> current() {
        return ImmutableSet.copyOf(DirectoryScanner.getDefaultExcludes());
    }

}
