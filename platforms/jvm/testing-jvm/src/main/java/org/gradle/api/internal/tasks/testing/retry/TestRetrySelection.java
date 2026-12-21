/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.retry;

import org.gradle.api.internal.tasks.testing.ClassTestDefinition;
import org.gradle.api.internal.tasks.testing.DirectoryBasedTestDefinition;
import org.gradle.api.internal.tasks.testing.TestDefinition;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The tests of a retry round, as selected by the {@link TestRetrySelector}s of the tests that failed in the previous round.
 *
 * <p>The tests are expressed as test definitions that carry what to run: the test workers run the selected tests of each definition,
 * so the test classes are not scanned again and the test filter of the task stays as it is.</p>
 */
public final class TestRetrySelection {

    private TestRetrySelection() {
    }

    /**
     * Returns the test definitions that run the tests that the given selectors select.
     *
     * @param selectors the selectors of the failed tests, all of which are retryable
     * @param testDefinitionDirs the directories with the definitions of the tests that are not defined by classes
     * @return the test definitions, or {@code null} when all tests run again, because a failure cannot be attributed to a test definition
     */
    @Nullable
    public static List<TestDefinition> testDefinitionsFor(Collection<TestRetrySelector> selectors, Collection<File> testDefinitionDirs) {
        // A test worker processes a test class and runs the tests of the class, of its nested classes and of the classes of its suite
        Map<String, List<TestRetrySelector>> selectorsByRootClassName = new LinkedHashMap<>();
        Set<String> includedTestsWithoutClass = new LinkedHashSet<>();
        for (TestRetrySelector selector : selectors) {
            if (selector.isAllTests()) {
                return null;
            }
            String rootClassName = selector.getRootClassName();
            if (rootClassName == null) {
                includedTestsWithoutClass.addAll(selector.getIncludedTests());
            } else {
                selectorsByRootClassName.computeIfAbsent(rootClassName, ignored -> new ArrayList<>()).add(selector);
            }
        }
        if (!includedTestsWithoutClass.isEmpty() && testDefinitionDirs.isEmpty()) {
            // The failed tests are neither part of a class nor defined in a directory
            return null;
        }

        List<TestDefinition> testDefinitions = new ArrayList<>();
        for (Map.Entry<String, List<TestRetrySelector>> entry : selectorsByRootClassName.entrySet()) {
            testDefinitions.add(classTestDefinitionFor(entry.getKey(), entry.getValue()));
        }
        if (!includedTestsWithoutClass.isEmpty()) {
            for (File testDefinitionDir : testDefinitionDirs) {
                testDefinitions.add(new DirectoryBasedTestDefinition(testDefinitionDir, includedTestsWithoutClass));
            }
        }
        return testDefinitions;
    }

    private static TestDefinition classTestDefinitionFor(String rootClassName, List<TestRetrySelector> selectors) {
        Set<String> includedTests = new LinkedHashSet<>();
        Set<String> uniqueIds = new LinkedHashSet<>();
        // A test worker runs either the tests with the given unique identifiers or the tests that the patterns select.
        // So the failed tests of a class are only selected by their unique identifiers when this is possible for all of them.
        boolean selectedByUniqueId = true;
        for (TestRetrySelector selector : selectors) {
            includedTests.addAll(selector.getIncludedTests());
            String uniqueId = selector.getUniqueId();
            if (uniqueId == null) {
                selectedByUniqueId = false;
            } else {
                uniqueIds.add(uniqueId);
            }
        }
        // The test worker selects the tests by their unique identifiers, or the whole class when it cannot find one of them
        return new ClassTestDefinition(rootClassName, includedTests, selectedByUniqueId ? uniqueIds : new LinkedHashSet<>());
    }
}
