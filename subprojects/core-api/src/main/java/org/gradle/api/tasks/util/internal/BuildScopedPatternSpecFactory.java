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

import com.google.common.collect.ImmutableList;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.specs.Spec;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

/**
 * Applies the default excludes of one build. Everything else, including the cache of compiled patterns, comes from the
 * shared factory.
 */
public class BuildScopedPatternSpecFactory extends PatternSpecFactory {

    private final PatternSpecFactory shared;
    private final Supplier<@Nullable ImmutableList<String>> ownDefaultExcludes;

    /**
     * @param ownDefaultExcludes all default excludes of the build, or null when they are the shared ones
     */
    public BuildScopedPatternSpecFactory(PatternSpecFactory shared, Supplier<@Nullable ImmutableList<String>> ownDefaultExcludes) {
        this.shared = shared;
        this.ownDefaultExcludes = ownDefaultExcludes;
    }

    @Override
    public void onDefaultExcludesChanged(List<String> sharedExcludes, List<String> snapshotExcludes) {
        throw new UnsupportedOperationException("The shared factory tracks the shared default excludes");
    }

    @Override
    public @Nullable ImmutableList<String> getOwnDefaultExcludes() {
        return ownDefaultExcludes.get();
    }

    @Override
    public PatternSpecFactory withOwnDefaultExcludes(@Nullable ImmutableList<String> ownDefaultExcludes) {
        return shared.withOwnDefaultExcludes(ownDefaultExcludes);
    }

    @Override
    protected Spec<FileTreeElement> getDefaultExcludeSpec(boolean caseSensitive) {
        // Always ask the shared factory: it fails when the DirectoryScanner was changed too late.
        Spec<FileTreeElement> sharedSpec = shared.getDefaultExcludeSpec(caseSensitive);
        ImmutableList<String> own = ownDefaultExcludes.get();
        return own == null ? sharedSpec : shared.createSpec(own, false, caseSensitive);
    }

    @Override
    protected Spec<FileTreeElement> createSpec(Collection<String> patterns, boolean include, boolean caseSensitive) {
        return shared.createSpec(patterns, include, caseSensitive);
    }
}
