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
import org.gradle.api.initialization.files.FileSystemSettings;
import org.gradle.internal.file.excludes.GradleDefaultExcludes;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The patterns of {@link FileSystemSettings} of every settings script of one Gradle invocation.
 *
 * <p>Each build has its own settings, and the default excludes are global, so the patterns of all builds add up.
 * A build run by a {@code GradleBuild} task has its own build session. It shares this state with the outer build,
 * so it starts from the patterns of the outer build.</p>
 *
 * <p>Each method that changes the patterns hands the default excludes that result to a consumer while it holds the lock of this state.
 * Build sessions that run at the same time therefore publish their lists in the order in which they changed the patterns.</p>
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
     * @param publisher receives the default excludes that result
     */
    public synchronized void reset(Consumer<? super ImmutableList<String>> publisher) {
        excludedPatterns.clear();
        includedPatterns.clear();
        publisher.accept(resolve());
    }

    /**
     * Adds the patterns of one settings script.
     *
     * @param publisher receives the default excludes that result
     */
    public synchronized void add(Set<String> excluded, Set<String> included, Consumer<? super ImmutableList<String>> publisher) {
        excludedPatterns.addAll(excluded);
        includedPatterns.addAll(included);
        publisher.accept(resolve());
    }

    /**
     * Replaces all patterns with the ones that give the given default excludes.
     *
     * @param publisher receives the default excludes that result
     */
    public synchronized void replaceWith(Set<String> defaultExcludes, Consumer<? super ImmutableList<String>> publisher) {
        excludedPatterns.clear();
        includedPatterns.clear();
        excludedPatterns.addAll(Sets.difference(defaultExcludes, GradleDefaultExcludes.DEFAULT_EXCLUDES_SET));
        includedPatterns.addAll(Sets.difference(GradleDefaultExcludes.DEFAULT_EXCLUDES_SET, defaultExcludes));
        publisher.accept(resolve());
    }

    /**
     * The default excludes that the patterns give now.
     * A new build session starts from this list.
     */
    public synchronized ImmutableList<String> getDefaultExcludes() {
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
        return ImmutableList.copyOf(resolved);
    }
}
