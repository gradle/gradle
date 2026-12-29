/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.internal.fingerprint.impl;

import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.file.DelegatingFileCollectionStructureVisitor;
import org.gradle.api.internal.file.FileCollectionInternal;
import org.gradle.api.internal.file.FileCollectionStructureVisitor;
import org.gradle.api.internal.file.FileTreeInternal;
import org.gradle.api.internal.file.collections.FileSystemMirroringFileTree;
import org.gradle.api.tasks.util.PatternSet;
import org.gradle.internal.execution.FileCollectionSnapshotter;
import org.gradle.internal.file.Stat;
import org.gradle.internal.snapshot.CompositeFileSystemSnapshot;
import org.gradle.internal.snapshot.FileSystemSnapshot;
import org.gradle.internal.snapshot.SnapshottingFilter;
import org.gradle.internal.snapshot.impl.DefaultExcludesSnapshottingFilter;
import org.gradle.internal.vfs.FileSystemAccess;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public class DefaultFileCollectionSnapshotter implements FileCollectionSnapshotter {
    private final FileSystemAccess fileSystemAccess;
    private final Stat stat;
    private final Supplier<SnapshottingFilter> additionalExcludes;
    private final LongSupplier excludesGeneration;

    public DefaultFileCollectionSnapshotter(FileSystemAccess fileSystemAccess, Stat stat) {
        this(fileSystemAccess, stat, () -> SnapshottingFilter.EMPTY, () -> 0);
    }

    /**
     * @param additionalExcludes leaves out the default excludes that the snapshots of {@code fileSystemAccess} still contain
     * @param excludesGeneration the number of the current state of the default excludes, odd while they change,
     * see {@link org.gradle.internal.file.FileSystemDefaultExcludesProvider#getGeneration()}
     */
    public DefaultFileCollectionSnapshotter(FileSystemAccess fileSystemAccess, Stat stat, Supplier<SnapshottingFilter> additionalExcludes, LongSupplier excludesGeneration) {
        this.fileSystemAccess = fileSystemAccess;
        this.stat = stat;
        this.additionalExcludes = additionalExcludes;
        this.excludesGeneration = excludesGeneration;
    }

    @Override
    public FileSystemSnapshot snapshot(FileCollection fileCollection, FileCollectionStructureVisitor visitor) {
        FileCollectionStructureVisitor delegate = visitor;
        while (true) {
            long generation = excludesGeneration.getAsLong();
            if (generation % 2 != 0) {
                // Another build changes the default excludes right now
                LockSupport.parkNanos(100_000);
                continue;
            }
            SnapshottingVisitor snapshottingVisitor = new SnapshottingVisitor(delegate, additionalExcludes.get());
            ((FileCollectionInternal) fileCollection).visitStructure(snapshottingVisitor);
            if (excludesGeneration.getAsLong() == generation) {
                return CompositeFileSystemSnapshot.of(snapshottingVisitor.getRoots());
            }
            // The snapshots and the additional excludes come from two states of the default excludes: read again.
            // The visitor has seen the structure.
            delegate = FileCollectionStructureVisitor.NO_OP;
        }
    }

    private class SnapshottingVisitor extends DelegatingFileCollectionStructureVisitor {
        private final List<FileSystemSnapshot> roots = new ArrayList<>();

        private final SnapshottingFilter excludes;

        private SnapshottingVisitor(FileCollectionStructureVisitor delegate, SnapshottingFilter excludes) {
            super(delegate);
            this.excludes = excludes;
        }

        @Override
        public void visitCollection(FileCollectionInternal.Source source, Iterable<File> contents) {
            super.visitCollection(source, contents);
            for (File file : contents) {
                String location = file.getAbsolutePath();
                // Default excludes never leave out the root itself
                roots.add(fileSystemAccess.read(location, excludes)
                    .orElseGet(() -> fileSystemAccess.read(location)));
            }
        }

        @Override
        public void visitFileTree(File root, PatternSet patterns, FileTreeInternal fileTree) {
            super.visitFileTree(root, patterns, fileTree);
            fileSystemAccess.read(
                    root.getAbsolutePath(),
                    DefaultExcludesSnapshottingFilter.intersect(excludes, new PatternSetSnapshottingFilter(patterns, stat))
                )
                .ifPresent(roots::add);
        }

        @Override
        public void visitFileTreeBackedByFile(File file, FileTreeInternal fileTree, FileSystemMirroringFileTree sourceTree) {
            super.visitFileTreeBackedByFile(file, fileTree, sourceTree);
            roots.add(fileSystemAccess.read(file.getAbsolutePath()));
        }

        public List<FileSystemSnapshot> getRoots() {
            return roots;
        }
    }
}
