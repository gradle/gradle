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

import org.gradle.api.internal.provider.EagerViews;
import org.gradle.api.tasks.testing.TestFilter;
import org.gradle.internal.state.ModelObjectView;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The eager filter of the old test task type, backed by the lazy filter of the v2 type.
 * Extends {@link DefaultTestFilter}, because the test frameworks and external plugins cast to it.
 */
@NullMarked
public class TestFilterAdapter extends DefaultTestFilter implements ModelObjectView {
    private final DefaultLazyTestFilter lazy;

    @Inject
    public TestFilterAdapter(DefaultLazyTestFilter lazy) {
        this.lazy = lazy;
    }

    @Override
    public TestFilter includeTestsMatching(String testNamePattern) {
        lazy.includeTestsMatching(testNamePattern);
        return this;
    }

    @Override
    public TestFilter excludeTestsMatching(String testNamePattern) {
        lazy.excludeTestsMatching(testNamePattern);
        return this;
    }

    @Override
    public TestFilter includeTest(String className, @Nullable String methodName) {
        lazy.includeTest(className, methodName);
        return this;
    }

    @Override
    public TestFilter excludeTest(String className, @Nullable String methodName) {
        lazy.excludeTest(className, methodName);
        return this;
    }

    @Override
    public void setFailOnNoMatchingTests(boolean failOnNoMatchingTests) {
        lazy.getFailOnNoMatchingTests().set(failOnNoMatchingTests);
    }

    @Override
    public boolean isFailOnNoMatchingTests() {
        return lazy.getFailOnNoMatchingTests().get();
    }

    @Override
    public Set<String> getIncludePatterns() {
        return EagerViews.get(lazy.getIncludePatterns());
    }

    @Override
    public Set<String> getExcludePatterns() {
        return EagerViews.get(lazy.getExcludePatterns());
    }

    @Override
    public TestFilter setIncludePatterns(String... testNamePatterns) {
        lazy.getIncludePatterns().set(validNames(Arrays.asList(testNamePatterns)));
        return this;
    }

    @Override
    public TestFilter setExcludePatterns(String... testNamePatterns) {
        lazy.getExcludePatterns().set(validNames(Arrays.asList(testNamePatterns)));
        return this;
    }

    @Override
    public Set<String> getCommandLineIncludePatterns() {
        return EagerViews.get(lazy.getCommandLineIncludePatterns());
    }

    @Override
    public TestFilter setCommandLineIncludePatterns(Collection<String> testNamePatterns) {
        lazy.getCommandLineIncludePatterns().set(validNames(testNamePatterns));
        return this;
    }

    @Override
    public TestFilter includeCommandLineTest(String className, @Nullable String methodName) {
        lazy.includeCommandLineTest(className, methodName);
        return this;
    }

    @Override
    public TestFilterSpec toSpec() {
        // The spec goes to the test workers, so it must not hold views of properties
        return new TestFilterSpec(
            new LinkedHashSet<>(lazy.getIncludePatterns().get()),
            new LinkedHashSet<>(lazy.getExcludePatterns().get()),
            new LinkedHashSet<>(lazy.getCommandLineIncludePatterns().get())
        );
    }

    @Override
    public boolean hasPatterns() {
        return lazy.hasPatterns();
    }

    private static Set<String> validNames(Collection<String> names) {
        Set<String> result = new LinkedHashSet<>();
        for (String name : names) {
            result.add(DefaultLazyTestFilter.validName(name));
        }
        return result;
    }
}
