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

package org.gradle.internal.snapshot.impl;

import org.gradle.internal.file.FileType;
import org.gradle.internal.snapshot.SnapshottingFilter;

import java.util.Collection;

/**
 * Leaves out the files that match the given default excludes, in the same way as {@link DirectorySnapshotter} does.
 */
public class DefaultExcludesSnapshottingFilter implements SnapshottingFilter {

    private final DirectorySnapshotter.DefaultExcludes excludes;
    private final SnapshottingFilter delegate;

    private DefaultExcludesSnapshottingFilter(DirectorySnapshotter.DefaultExcludes excludes, SnapshottingFilter delegate) {
        this.excludes = excludes;
        this.delegate = delegate;
    }

    public static SnapshottingFilter of(Collection<String> defaultExcludes) {
        return defaultExcludes.isEmpty()
            ? SnapshottingFilter.EMPTY
            : new DefaultExcludesSnapshottingFilter(new DirectorySnapshotter.DefaultExcludes(defaultExcludes), SnapshottingFilter.EMPTY);
    }

    /**
     * Applies the given filter to the files that {@code defaultExcludes} lets through.
     */
    public static SnapshottingFilter intersect(SnapshottingFilter defaultExcludes, SnapshottingFilter filter) {
        if (defaultExcludes.isEmpty()) {
            return filter;
        }
        return new DefaultExcludesSnapshottingFilter(((DefaultExcludesSnapshottingFilter) defaultExcludes).excludes, filter);
    }

    @Override
    public boolean isEmpty() {
        return false;
    }

    @Override
    public FileSystemSnapshotPredicate getAsSnapshotPredicate() {
        FileSystemSnapshotPredicate predicate = delegate.getAsSnapshotPredicate();
        return (snapshot, relativePath) ->
            !isExcluded(snapshot.getName(), snapshot.getType() == FileType.Directory) && predicate.test(snapshot, relativePath);
    }

    @Override
    public DirectoryWalkerPredicate getAsDirectoryWalkerPredicate() {
        DirectoryWalkerPredicate predicate = delegate.getAsDirectoryWalkerPredicate();
        return (path, name, isDirectory, relativePath) ->
            !isExcluded(name, isDirectory) && predicate.test(path, name, isDirectory, relativePath);
    }

    private boolean isExcluded(String name, boolean isDirectory) {
        return isDirectory ? excludes.excludeDir(name) : excludes.excludeFile(name);
    }
}
