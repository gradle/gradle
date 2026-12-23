/*
 * Copyright 2014 the original author or authors.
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

package org.gradle.api.internal.tasks.compile.incremental.classpath;

import org.gradle.api.internal.file.FileCollectionFactory;
import org.gradle.api.internal.tasks.compile.incremental.deps.ClassSetAnalysisData;
import org.gradle.cache.Cache;
import org.gradle.internal.execution.FileCollectionSnapshotter;
import org.gradle.internal.hash.HashCode;
import org.gradle.internal.hash.Hasher;
import org.gradle.internal.hash.Hashing;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.List;
import java.util.function.Supplier;

public class CachingClassSetAnalyzer implements ClassSetAnalyzer {

    private final ClassSetAnalyzer delegate;
    private final FileCollectionSnapshotter snapshotter;
    private final FileCollectionFactory fileCollectionFactory;
    private final Supplier<? extends @Nullable List<String>> ownDefaultExcludes;
    private final Cache<HashCode, ClassSetAnalysisData> cache;

    /**
     * @param snapshotter the snapshotter of the build that {@code delegate} belongs to. The cache is shared by all
     * builds, and the delegate leaves out the files that its build excludes by default, so the key must do the same.
     * @param ownDefaultExcludes the default excludes of that build when it has its own, else null. The delegate
     * matches them against paths and the snapshotter against names, so they are part of the key as well.
     */
    public CachingClassSetAnalyzer(ClassSetAnalyzer delegate,
                                   FileCollectionSnapshotter snapshotter,
                                   FileCollectionFactory fileCollectionFactory,
                                   Supplier<? extends @Nullable List<String>> ownDefaultExcludes,
                                   Cache<HashCode, ClassSetAnalysisData> cache) {
        this.delegate = delegate;
        this.snapshotter = snapshotter;
        this.fileCollectionFactory = fileCollectionFactory;
        this.ownDefaultExcludes = ownDefaultExcludes;
        this.cache = cache;
    }

    @Override
    public ClassSetAnalysisData analyzeClasspathEntry(final File classpathEntry) {
        return cache.get(hashOf(classpathEntry), hash -> delegate.analyzeClasspathEntry(classpathEntry));
    }

    private HashCode hashOf(File classpathEntry) {
        Hasher hasher = Hashing.newHasher();
        snapshotter.snapshot(fileCollectionFactory.fixed(classpathEntry)).roots()
            .forEach(root -> hasher.putHash(root.getHash()));
        List<String> excludes = ownDefaultExcludes.get();
        if (excludes != null) {
            hasher.putInt(excludes.size());
            excludes.forEach(hasher::putString);
        }
        return hasher.hash();
    }

    @Override
    public ClassSetAnalysisData analyzeOutputFolder(File outputFolder) {
        return delegate.analyzeOutputFolder(outputFolder);
    }
}
