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

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.DefaultSetProperty;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.TestFilter;
import org.gradle.internal.scan.UsedByScanPlugin;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@UsedByScanPlugin("test-retry")
public class DefaultTestFilter implements TestFilter {

    private final DefaultSetProperty<String> includeTestNames = emptyPatterns();
    private final DefaultSetProperty<String> excludeTestNames = emptyPatterns();
    private final Set<String> commandLineIncludeTestNames = new HashSet<String>();
    private final Property<Boolean> failOnNoMatching = new DefaultProperty<>(PropertyHost.NO_OP, Boolean.class).convention(true);

    private static DefaultSetProperty<String> emptyPatterns() {
        DefaultSetProperty<String> patterns = new DefaultSetProperty<>(PropertyHost.NO_OP, String.class);
        patterns.convention(Collections.emptySet());
        return patterns;
    }

    private void validateName(String name) {
        if (name == null || name.length() == 0) {
            throw new InvalidUserDataException("Selected test name cannot be null or empty.");
        }
    }

    @Override
    public TestFilter includeTestsMatching(String testNamePattern) {
        validateName(testNamePattern);
        includeTestNames.append(testNamePattern);
        return this;
    }

    @Override
    public TestFilter excludeTestsMatching(String testNamePattern) {
        validateName(testNamePattern);
        excludeTestNames.append(testNamePattern);
        return this;
    }

    @Override
    public TestFilter includeTest(String className, String methodName) {
        return addToFilteringSet(includeTestNames, className, methodName);
    }

    @Override
    public TestFilter excludeTest(String className, String methodName) {
        return addToFilteringSet(excludeTestNames, className, methodName);
    }

    private TestFilter addToFilteringSet(DefaultSetProperty<String> filter, String className, String methodName) {
        validateName(className);
        filter.append(testName(className, methodName));
        return this;
    }

    private TestFilter addToFilteringSet(Set<String> filter, String className, String methodName) {
        validateName(className);
        filter.add(testName(className, methodName));
        return this;
    }

    private static String testName(String className, String methodName) {
        if (methodName == null || methodName.trim().isEmpty()) {
            return className;
        } else {
            return className + "." + methodName;
        }
    }

    @Override
    public void setFailOnNoMatchingTests(boolean failOnNoMatchingTests) {
        this.failOnNoMatching.set(failOnNoMatchingTests);
    }

    @Override
    public Property<Boolean> getFailOnNoMatchingTests() {
        return failOnNoMatching;
    }

    @Override
    @Input
    public SetProperty<String> getIncludePatterns() {
        return includeTestNames;
    }

    @Override
    public SetProperty<String> getExcludePatterns() {
        return excludeTestNames;
    }

    @Override
    public TestFilter setIncludePatterns(String... testNamePatterns) {
        return setFilteringPatterns(includeTestNames, testNamePatterns);
    }

    @Override
    public TestFilter setExcludePatterns(String... testNamePatterns) {
        return setFilteringPatterns(excludeTestNames, testNamePatterns);
    }

    private TestFilter setFilteringPatterns(SetProperty<String> filter, String... testNamePatterns) {
        for (String name : testNamePatterns) {
            validateName(name);
        }
        filter.set(Arrays.asList(testNamePatterns));
        return this;
    }

    @Input
    public Set<String> getCommandLineIncludePatterns() {
        return commandLineIncludeTestNames;
    }

    public TestFilter setCommandLineIncludePatterns(Collection<String> testNamePatterns) {
        for (String name : testNamePatterns) {
            validateName(name);
        }
        this.commandLineIncludeTestNames.clear();
        this.commandLineIncludeTestNames.addAll(testNamePatterns);
        return this;
    }

    public TestFilter includeCommandLineTest(String className, String methodName) {
        return addToFilteringSet(commandLineIncludeTestNames, className, methodName);
    }

    public TestFilterSpec toSpec() {
        return new TestFilterSpec(new HashSet<>(getIncludePatterns().get()), new HashSet<>(getExcludePatterns().get()), getCommandLineIncludePatterns());
    }

    /**
     * Are there any include or exclude filters at all?
     */
    public boolean hasPatterns() {
        return !commandLineIncludeTestNames.isEmpty() || !includeTestNames.get().isEmpty() || !excludeTestNames.get().isEmpty();
    }
}
