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

package org.gradle.api.internal.tasks.testing.filter;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.v2.TestFilter;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;

@NullMarked
public abstract class DefaultLazyTestFilter implements TestFilter {

    @Inject
    @SuppressWarnings("this-escape")
    public DefaultLazyTestFilter() {
        getFailOnNoMatchingTests().convention(true);
    }

    /**
     * The patterns of the {@code --tests} command line option and of the tooling API.
     */
    @Input
    public abstract SetProperty<String> getCommandLineIncludePatterns();

    @Override
    public void includeTestsMatching(String testNamePattern) {
        getIncludePatterns().add(validName(testNamePattern));
    }

    @Override
    public void excludeTestsMatching(String testNamePattern) {
        getExcludePatterns().add(validName(testNamePattern));
    }

    @Override
    public void includeTest(String className, @Nullable String methodName) {
        getIncludePatterns().add(testName(className, methodName));
    }

    @Override
    public void excludeTest(String className, @Nullable String methodName) {
        getExcludePatterns().add(testName(className, methodName));
    }

    public void includeCommandLineTest(String className, @Nullable String methodName) {
        getCommandLineIncludePatterns().add(testName(className, methodName));
    }

    public boolean hasPatterns() {
        return !getCommandLineIncludePatterns().get().isEmpty() || !getIncludePatterns().get().isEmpty() || !getExcludePatterns().get().isEmpty();
    }

    static String testName(String className, @Nullable String methodName) {
        validName(className);
        return methodName == null || methodName.trim().isEmpty() ? className : className + "." + methodName;
    }

    static String validName(@Nullable String name) {
        if (name == null || name.isEmpty()) {
            throw new InvalidUserDataException("Selected test name cannot be null or empty.");
        }
        return name;
    }
}
