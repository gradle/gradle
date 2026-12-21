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

import org.jspecify.annotations.Nullable;

import java.lang.annotation.Annotation;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides in a test worker how a failed test is selected when it is retried, before the failure of the test is created.
 *
 * <p>The test framework says how it wants the test to be selected, by the method of this service that it calls.
 * This service creates the selector, so that the build process can select the test from the selector alone, and applies what the classes of the test ask for:
 * a class that is excluded from the retry is not retried, and a class that is retried as a whole is not retried test by test.</p>
 *
 * <p>The decision needs the annotations of the test classes. The test framework provides the classes that it has loaded to run the test.</p>
 */
public final class TestRetrySelectorResolver {
    private static final Pattern PARAMETERIZED_SUFFIX_PATTERN = Pattern.compile("(?:\\([^)]*?\\))?(?:\\[[^]]*?])*$");

    private final ClassNameGlobs includeClasses;
    private final ClassNameGlobs includeAnnotationClasses;
    private final ClassNameGlobs excludeClasses;
    private final ClassNameGlobs excludeAnnotationClasses;
    private final ClassNameGlobs classRetryIncludeClasses;
    private final ClassNameGlobs classRetryIncludeAnnotationClasses;

    public TestRetrySelectorResolver(TestRetryClassCriteria criteria) {
        this.includeClasses = new ClassNameGlobs(criteria.getIncludeClasses());
        this.includeAnnotationClasses = new ClassNameGlobs(criteria.getIncludeAnnotationClasses());
        this.excludeClasses = new ClassNameGlobs(criteria.getExcludeClasses());
        this.excludeAnnotationClasses = new ClassNameGlobs(criteria.getExcludeAnnotationClasses());
        this.classRetryIncludeClasses = new ClassNameGlobs(criteria.getClassRetryIncludeClasses());
        this.classRetryIncludeAnnotationClasses = new ClassNameGlobs(criteria.getClassRetryIncludeAnnotationClasses());
    }

    /**
     * Selects a failed test by the names that it is reported with.
     *
     * @param className the name that the test is reported with as the name of its class, or {@code null} when the test is not a test of a class
     * @param testName the name that the test is reported with
     * @param testClasses the classes that the test is part of, as loaded by the test framework, starting with the outermost class.
     * The outermost class is the class that a test worker processes when it runs the test. Empty when the test framework has no such classes.
     */
    public TestRetrySelector selectTest(@Nullable String className, String testName, List<Class<?>> testClasses) {
        if (isNullOrEmpty(className)) {
            return TestRetrySelector.notRetryable();
        }
        return select(className, testClasses, namePatterns(className, testName), null);
    }

    /**
     * Selects exactly a failed test, by its unique identifier for the test framework.
     * The test is selected by the names that it is reported with when it cannot be selected in this way.
     */
    public TestRetrySelector selectTestByUniqueId(String uniqueId, @Nullable String className, String testName, List<Class<?>> testClasses) {
        if (isNullOrEmpty(className)) {
            return TestRetrySelector.notRetryable();
        }
        // The unique identifier can only be used together with a class that a test worker processes
        return select(className, testClasses, namePatterns(className, testName), testClasses.isEmpty() ? null : uniqueId);
    }

    private static Set<String> namePatterns(String className, String testName) {
        Set<String> includedTests = new LinkedHashSet<String>();
        // strips trailing "(params)" and "[index]" suffixes so parameterized and dynamic tests are selected by method
        includedTests.add(testPattern(className, PARAMETERIZED_SUFFIX_PATTERN.matcher(testName).replaceAll("")));
        includedTests.add(testPattern(className, testName));
        return includedTests;
    }

    /**
     * Selects the given methods of the class of a failed test, such as the method of the test together with the methods that it depends on.
     */
    public TestRetrySelector selectMethods(String className, Set<String> methodNames, List<Class<?>> testClasses) {
        Set<String> includedTests = new LinkedHashSet<String>();
        for (String methodName : methodNames) {
            includedTests.add(testPattern(className, methodName));
        }
        return select(className, testClasses, includedTests, null);
    }

    /**
     * Selects all tests of the class of a failed test, for a failure of the class as a whole, such as a failed method that runs before the tests.
     * All tests run again when the failure cannot be attributed to a class.
     */
    public TestRetrySelector selectClass(@Nullable String className, List<Class<?>> testClasses) {
        if (isNullOrEmpty(className)) {
            return TestRetrySelector.allTests();
        }
        return select(className, testClasses, Collections.singleton(className), null);
    }

    /**
     * Selects all tests of the file that defines a failed test, for a test that is not part of a class.
     *
     * @param className the name that the test is reported with as the name of its class
     * @param fileName the name that a test filter selects the file by
     */
    public TestRetrySelector selectFile(@Nullable String className, String fileName) {
        if (!isNullOrEmpty(className) && !isRetryable(className, Collections.<Class<?>>emptyList())) {
            return TestRetrySelector.notRetryable();
        }
        return TestRetrySelector.tests(null, Collections.singleton(fileName), null);
    }

    private TestRetrySelector select(String className, List<Class<?>> testClasses, Set<String> includedTests, @Nullable String uniqueId) {
        if (!isRetryable(className, testClasses)) {
            return TestRetrySelector.notRetryable();
        }
        // Without a class from the test framework, the test is not known to be part of a class that a test worker can process
        String rootClassName = testClasses.isEmpty() ? null : testClasses.get(0).getName();
        String classRetriedAsWhole = outermostClassRetriedAsWhole(className, testClasses);
        if (classRetriedAsWhole != null) {
            return TestRetrySelector.tests(rootClassName, Collections.singleton(classRetriedAsWhole), null);
        }
        return TestRetrySelector.tests(rootClassName, includedTests, uniqueId);
    }

    /**
     * The test name pattern that selects the test of the class with the given name, or all tests of the class when the name is empty.
     */
    private static String testPattern(String className, String testName) {
        return testName.trim().isEmpty() ? className : className + "." + testName;
    }

    private static boolean isNullOrEmpty(@Nullable String value) {
        return value == null || value.isEmpty();
    }

    private boolean isRetryable(String className, List<Class<?>> testClasses) {
        if (!includeClasses.isEmpty() && !includeClasses.anyMatch(className)) {
            return false;
        }
        if (excludeClasses.anyMatch(className)) {
            return false;
        }
        if (includeAnnotationClasses.isEmpty() && excludeAnnotationClasses.isEmpty()) {
            return true;
        }
        Set<String> annotations = annotationsOf(className, testClasses);
        if (!includeAnnotationClasses.isEmpty() && !includeAnnotationClasses.anyMatch(annotations)) {
            return false;
        }
        return !excludeAnnotationClasses.anyMatch(annotations);
    }

    @Nullable
    private String outermostClassRetriedAsWhole(String className, List<Class<?>> testClasses) {
        for (Class<?> testClass : testClasses) {
            if (isRetriedAsWhole(testClass.getName(), annotationsOf(testClass))) {
                return testClass.getName();
            }
        }
        return isRetriedAsWhole(className, Collections.<String>emptySet()) ? className : null;
    }

    private boolean isRetriedAsWhole(String className, Set<String> annotations) {
        return classRetryIncludeClasses.anyMatch(className) || classRetryIncludeAnnotationClasses.anyMatch(annotations);
    }

    /**
     * The names of the annotations of the class with the given name. Empty when the test framework did not provide the class.
     */
    private static Set<String> annotationsOf(String className, List<Class<?>> testClasses) {
        for (Class<?> testClass : testClasses) {
            if (testClass.getName().equals(className)) {
                return annotationsOf(testClass);
            }
        }
        return Collections.emptySet();
    }

    /**
     * The names of the annotations of the class, including the inherited annotations of its super classes.
     */
    private static Set<String> annotationsOf(Class<?> testClass) {
        Set<String> names = new HashSet<String>();
        try {
            for (Annotation annotation : testClass.getAnnotations()) {
                names.add(annotation.annotationType().getName());
            }
        } catch (LinkageError | RuntimeException e) {
            // annotations that cannot be read are ignored
        }
        return names;
    }
}
