/*
 * Copyright 2013 the original author or authors.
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
package org.gradle.api.internal.tasks.testing.filter;


import org.jspecify.annotations.Nullable;

import java.io.File;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.Optional;

/**
 * Entry point for matching test descriptors against include and exclude patterns.
 *
 * <p>For example, class 'org.gradle.Test' can't be matched by pattern 'org.apache.Test', so
 * {@link #mayIncludeClass(String)} will return false when given 'org.gradle.Test'.
 *
 * <p>In all cases, if the pattern starts with an uppercase letter, matching is performed on the
 * simple name of the test. For classes, this is the class name. For resource files, this is
 * the file name without an extension. Otherwise, the pattern matches the fully qualified name.
 *
 * @see ClassTestSelectionMatcher
 * @see FileTestSelectionMatcher
 */
public class TestSelectionMatcher {

    private final ClassTestSelectionMatcher classTestSelectionMatcher;
    private final FileTestSelectionMatcher fileTestSelectionMatcher;

    public TestSelectionMatcher(TestFilterSpec filter) {
        this(filter, Collections.emptyList());
    }

    /**
     * Create a test matcher.
     * @param filter the include and exclude patterns to use as a filter
     * @param roots the roots to search when matching on file paths
     */
    public TestSelectionMatcher(TestFilterSpec filter, Collection<Path> roots) {
        classTestSelectionMatcher = new ClassTestSelectionMatcher(filter.getIncludedTests(), filter.getExcludedTests(), filter.getIncludedTestsCommandLine());
        fileTestSelectionMatcher = new FileTestSelectionMatcher(classTestSelectionMatcher, roots);
    }

    /**
     * Returns true if the given file matches any given include patterns and is not discarded by any exclude patterns.
     *
     * <p>A file that cannot be matched by path at all, because it lies under none of this matcher's
     * roots, is reported as not matching. Callers that need to tell that apart from a file that was
     * judged and found not to match want {@link #nameForFile(File)} instead, and every production
     * caller does: this method has no callers outside tests, which use it as the combination of
     * {@link #nameForFile(File)} and {@link #matchesTest(String, String)} that documents the
     * quasi-class-name matching rules.
     *
     * @see FileTestSelectionMatcher
     */
    public boolean matchesFile(File file) {
        return fileTestSelectionMatcher.matchesFile(file);
    }

    /**
     * Returns the name the given file can be matched by, to be passed to
     * {@link #matchesTest(String, String)} with an empty method name, or empty when the file has no
     * such name and cannot be matched by path at all.
     *
     * <p>{@link #matchesFile(File)} answers both cases with false, so a caller that needs to tell
     * "does not match" from "not mine to judge" has to ask for the name instead.
     *
     * @see FileTestSelectionMatcher#nameFor(File)
     */
    public Optional<String> nameForFile(File file) {
        return fileTestSelectionMatcher.nameFor(file);
    }

    /**
     * The name that a test filter selects the given file by, when the file is in one of the given directories of test definitions.
     *
     * @see FileTestSelectionMatcher#nameFor(File)
     */
    public static Optional<String> nameForFile(File file, Collection<Path> testDefinitionDirs) {
        return FileTestSelectionMatcher.nameFor(file, testDefinitionDirs);
    }

    /**
     * Returns true if the given class and method matches any include pattern and is not discarded by any exclude pattern.
     *
     * @see ClassTestSelectionMatcher
     */
    public boolean matchesTest(String className, @Nullable String methodName) {
        return classTestSelectionMatcher.matchesTest(className, methodName);
    }

    /**
     * Returns true if the given class and method matches the include patterns.
     * Exclude patterns are <strong>not</strong> consulted.
     *
     * @see ClassTestSelectionMatcher#matchesIncludeTest(String, String)
     */
    public boolean matchesIncludeTest(String className, @Nullable String methodName) {
        return classTestSelectionMatcher.matchesIncludeTest(className, methodName);
    }

    /**
     * Returns true if the given class and method matches any exclude pattern. Include patterns are not consulted.
     *
     * @see ClassTestSelectionMatcher#matchesExcludeTest(String, String)
     */
    public boolean matchesExcludeTest(String className, @Nullable String methodName) {
        return classTestSelectionMatcher.matchesExcludeTest(className, methodName);
    }

    /**
     * Returns true if the given class name exactly matches an exclude pattern's class component.
     * Unlike {@link #matchesExcludeTest(String, String)}, this does <em>not</em> apply the fuzzy
     * {@code mayMatchClass} heuristic.
     *
     * @see ClassTestSelectionMatcher#matchesExcludeClassExactly(String)
     */
    public boolean matchesExcludeClassExactly(String className) {
        return classTestSelectionMatcher.matchesExcludeClassExactly(className);
    }

    /**
     * Returns true if the given fully qualified class name may be included in test execution. This is more optimistic than {@link #matchesTest(String, String)}
     * because some classes may still be excluded later for other reasons.
     *
     * @see ClassTestSelectionMatcher
     */
    public boolean mayIncludeClass(String fullQualifiedClassName) {
        return classTestSelectionMatcher.mayIncludeClass(fullQualifiedClassName);
    }
}
