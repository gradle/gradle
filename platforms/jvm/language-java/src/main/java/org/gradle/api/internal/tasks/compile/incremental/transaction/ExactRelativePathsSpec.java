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

package org.gradle.api.internal.tasks.compile.incremental.transaction;

import org.gradle.api.file.FileTreeElement;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.util.PatternSet;
import org.jspecify.annotations.NullMarked;

import java.util.HashSet;
import java.util.Set;

/**
 * Matches an exact set of relative file paths, and the directories leading to them.
 * <p>
 * This is a replacement for adding each path as a separate include pattern to a {@link PatternSet}:
 * matching an element is a hash lookup instead of a scan over all patterns.
 * <p>
 * Directories are matched when they are an ancestor of one of the files, so that walking a file tree with this spec
 * only descends into directories that can contain one of the files, in the same way as with include patterns.
 * Matching is case-sensitive.
 */
@NullMarked
public final class ExactRelativePathsSpec implements Spec<FileTreeElement> {
    private final Set<String> files = new HashSet<>();
    private final Set<String> parentDirs = new HashSet<>();

    /**
     * Adds the given file path, which is relative to the root of the file tree this spec is applied to and uses {@code /} as the separator.
     */
    public void add(String relativePath) {
        if (!files.add(relativePath)) {
            return;
        }
        for (int i = relativePath.lastIndexOf('/'); i > 0; i = relativePath.lastIndexOf('/', i - 1)) {
            if (!parentDirs.add(relativePath.substring(0, i))) {
                // All the ancestors of a known directory are known as well
                break;
            }
        }
    }

    public boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * Adds this spec as an include to the given pattern set, unless this spec does not contain any path.
     * <p>
     * An empty spec is not added, so that the pattern set stays {@link PatternSet#isEmpty() empty}
     * when it would have been empty with one include pattern per path.
     */
    public void includeIn(PatternSet patternSet) {
        if (!isEmpty()) {
            patternSet.include(this);
        }
    }

    @Override
    public boolean isSatisfiedBy(FileTreeElement element) {
        String path = element.getRelativePath().getPathString();
        return element.isDirectory() ? parentDirs.contains(path) : files.contains(path);
    }
}
