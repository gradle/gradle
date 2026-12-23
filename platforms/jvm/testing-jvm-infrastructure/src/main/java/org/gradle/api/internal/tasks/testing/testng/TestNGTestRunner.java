/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.testng;

import org.gradle.api.GradleException;
import org.gradle.api.internal.tasks.testing.ClassTestDefinition;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.retry.TestRetrySelectorResolver;
import org.gradle.api.internal.tasks.testing.filter.TestFilterSpec;
import org.gradle.api.internal.tasks.testing.filter.TestSelectionMatcher;
import org.gradle.internal.id.IdGenerator;
import org.gradle.internal.reflect.JavaMethod;
import org.gradle.internal.reflect.JavaReflectionUtil;
import org.gradle.internal.reflect.NoSuchMethodException;
import org.gradle.internal.time.Clock;
import org.gradle.util.internal.CollectionUtils;
import org.gradle.util.internal.GFileUtils;
import org.testng.IMethodInstance;
import org.testng.IMethodInterceptor;
import org.testng.ISuite;
import org.testng.ITestContext;
import org.testng.ITestListener;
import org.testng.TestNG;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

/**
 * Responsible for executing TestNG tests.
 * <p>
 * This is separate from {@link TestNGTestDefinitionProcessor}, as this class relies
 * on TestNG classes, and the processor needs to first verify that those classes
 * are present on the test runtime classpath.
 */
public class TestNGTestRunner {

    public static final String DEFAULT_CONFIG_FAILURE_POLICY = "skip";

    private final File testReportDir;
    private final List<File> suiteFiles;
    private final IdGenerator<?> idGenerator;
    private final Clock clock;
    private final TestResultProcessor resultProcessor;
    private final ClassLoader applicationClassLoader;
    private final TestNGSpec spec;
    private final List<ClassTestDefinition> testDefinitions;
    private final TestRetrySelectorResolver retrySelectorResolver;

    public TestNGTestRunner(
        File testReportDir,
        List<File> suiteFiles,
        IdGenerator<?> idGenerator,
        Clock clock,
        TestResultProcessor resultProcessor,
        ClassLoader applicationClassLoader,
        TestNGSpec spec,
        List<ClassTestDefinition> testDefinitions,
        TestRetrySelectorResolver retrySelectorResolver
    ) {
        this.retrySelectorResolver = retrySelectorResolver;
        this.testReportDir = testReportDir;
        this.suiteFiles = suiteFiles;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.resultProcessor = resultProcessor;
        this.applicationClassLoader = applicationClassLoader;
        this.spec = spec;
        this.testDefinitions = testDefinitions;
    }

    public void runTests() {
        TestNG testNg = new TestNG();
        testNg.setOutputDirectory(testReportDir.getAbsolutePath());
        testNg.setDefaultSuiteName(spec.getDefaultSuiteName());
        testNg.setDefaultTestName(spec.getDefaultTestName());
        if (spec.getParallel() != null) {
            testNg.setParallel(spec.getParallel());
        }
        if (spec.getThreadCount() > 0) {
            testNg.setThreadCount(spec.getThreadCount());
        }
        setSuiteThreadPoolSize(testNg, spec.getSuiteThreadPoolSize());
        setConfigFailurePolicy(testNg, spec.getConfigFailurePolicy());
        setPreserveOrder(testNg, spec.getPreserveOrder());
        setGroupByInstances(testNg, spec.getGroupByInstances());

        String className = spec.getThreadPoolFactoryClass();
        if (className != null && !className.isEmpty()) {
            setThreadPoolFactoryClass(testNg, spec.getThreadPoolFactoryClass());
        }

        testNg.setUseDefaultListeners(spec.getUseDefaultListeners());
        testNg.setVerbose(0);
        testNg.setGroups(CollectionUtils.join(",", spec.getIncludeGroups()));
        testNg.setExcludedGroups(CollectionUtils.join(",", spec.getExcludeGroups()));

        // Adding custom test listeners before Gradle's listeners.
        // This way, custom listeners are more powerful and, for example, they can change test status.
        for (String listenerClass : spec.getListeners()) {
            try {
                testNg.addListener(JavaReflectionUtil.newInstance(applicationClassLoader.loadClass(listenerClass)));
            } catch (Throwable e) {
                throw new GradleException(String.format("Could not add a test listener with class '%s'.", listenerClass), e);
            }
        }

        List<Class<?>> testClasses = new ArrayList<Class<?>>();
        // The test name patterns of the test definitions that run failed tests again
        Set<String> retryIncludedTests = new LinkedHashSet<String>();
        for (ClassTestDefinition testDefinition : testDefinitions) {
            try {
                testClasses.add(applicationClassLoader.loadClass(testDefinition.getTestClassName()));
            } catch (Throwable e) {
                throw new GradleException(String.format("Could not load %s.", testDefinition.getDisplayName()), e);
            }
            retryIncludedTests.addAll(testDefinition.getIncludedTests());
        }

        // Not all versions of TestNG support more than one method interceptor, so one interceptor applies all filters
        List<TestSelectionMatcher> matchers = new ArrayList<TestSelectionMatcher>();
        TestFilterSpec filter = spec.getFilter();
        if (!filter.getIncludedTests().isEmpty() || !filter.getIncludedTestsCommandLine().isEmpty() || !filter.getExcludedTests().isEmpty()) {
            matchers.add(new TestSelectionMatcher(filter));
        }
        if (!retryIncludedTests.isEmpty()) {
            // The test definitions that run failed tests again select the tests to run. These tests must also pass the filter of the spec.
            matchers.add(new TestSelectionMatcher(new TestFilterSpec(retryIncludedTests, Collections.<String>emptySet(), Collections.<String>emptySet())));
        }
        if (!matchers.isEmpty()) {
            testNg.addListener(new SelectedTestsFilter(matchers));
        }

        if (!suiteFiles.isEmpty()) {
            testNg.setTestSuites(GFileUtils.toPaths(suiteFiles));
        } else {
            testNg.setTestClasses(testClasses.toArray(new Class<?>[0]));
        }
        ITestListener listener = new TestNGTestResultProcessorAdapter(resultProcessor, idGenerator, clock, retrySelectorResolver);
        TestNGListenerAdapterFactory factory = new TestNGListenerAdapterFactory(applicationClassLoader);
        testNg.addListener((Object) factory.createAdapter(listener));
        testNg.run();
    }
    /**
     * The setter for {@code configFailurePolicy} has a different signature depending on TestNG version.
     * This method uses reflection to detect the API and calls the version with the correct signature.
     *
     * If the TestNG version is greater than or equal to 6.9.12, the provided {@code value} is coerced to
     * an Enum, otherwise the method which accepts a {@code String} is called with the unmodified {@code value}.
     *
     * @param testNg the TestNG instance.
     * @param value The configured value to set, as a string.
     */
    private void setConfigFailurePolicy(TestNG testNg, String value) {
        Class<?> argType;
        Object argValue;
        try {
            argType = Class.forName("org.testng.xml.XmlSuite$FailurePolicy", false, testNg.getClass().getClassLoader());
            argValue = argType.getMethod("getValidPolicy", String.class).invoke(null, value);
        } catch (Exception e) {
            // New API not found. Fallback to legacy String argument.
            argType = String.class;
            argValue = value;
        }

        try {
            JavaMethod.of(TestNG.class, Object.class, "setConfigFailurePolicy", argType).invoke(testNg, argValue);
        } catch (org.gradle.internal.reflect.NoSuchMethodException e) {
            if (!argValue.equals(DEFAULT_CONFIG_FAILURE_POLICY)) {
                String message = String.format("The version of TestNG used does not support setting config failure policy to '%s'.", value);
                throw new InvalidUserDataException(message);
            }
        }
    }

    private void setPreserveOrder(TestNG testNg, boolean value) {
        try {
            JavaMethod.of(TestNG.class, Object.class, "setPreserveOrder", boolean.class).invoke(testNg, value);
        } catch (org.gradle.internal.reflect.NoSuchMethodException e) {
            if (value) {
                throw new InvalidUserDataException("Preserving the order of tests is not supported by this version of TestNG.");
            }
        }
    }

    private void setGroupByInstances(TestNG testNg, boolean value) {
        try {
            JavaMethod.of(TestNG.class, Object.class, "setGroupByInstances", boolean.class).invoke(testNg, value);
        } catch (org.gradle.internal.reflect.NoSuchMethodException e) {
            if (value) {
                throw new InvalidUserDataException("Grouping tests by instances is not supported by this version of TestNG.");
            }
        }
    }

    /**
     * The setter for the thread pool factory has a different signature depending on TestNG version.
     * This method uses reflection to detect the API and calls the version with the correct signature.
     *
     * TestNG >= 7.10 uses {@code setExecutorServiceFactory(IExecutorServiceFactory)}.
     * TestNG 7.0–7.9 uses {@code setExecutorFactoryClass(String)}.
     */
    private void setThreadPoolFactoryClass(TestNG testNg, String threadPoolFactoryClass) {
        Class<?> factoryInterface;
        try {
            factoryInterface = Class.forName("org.testng.IExecutorServiceFactory", false, applicationClassLoader);
        } catch (ClassNotFoundException e) {
            factoryInterface = null;
        }

        if (factoryInterface != null) {
            Class<?> factoryClass;
            try {
                factoryClass = applicationClassLoader.loadClass(threadPoolFactoryClass);
            } catch (ClassNotFoundException e) {
                throw new InvalidUserDataException(String.format(
                    "Could not load thread pool factory class '%s'.", threadPoolFactoryClass));
            }
            if (!factoryInterface.isAssignableFrom(factoryClass)) {
                throw new InvalidUserDataException(String.format(
                    "The thread pool factory class '%s' does not implement org.testng.IExecutorServiceFactory.", threadPoolFactoryClass));
            }
            Object factoryInstance = JavaReflectionUtil.newInstance(factoryClass);
            JavaMethod.of(TestNG.class, Object.class, "setExecutorServiceFactory", factoryInterface).invoke(testNg, factoryInstance);
            return;
        }

        try {
            JavaMethod.of(TestNG.class, Object.class, "setExecutorFactoryClass", String.class).invoke(testNg, threadPoolFactoryClass);
        } catch (org.gradle.internal.reflect.NoSuchMethodException e) {
            throw new InvalidUserDataException("The version of TestNG used does not support setting thread pool factory class.");
        }
    }

    private void setSuiteThreadPoolSize(TestNG testNg, Integer suiteThreadPoolSize) {
        if (suiteThreadPoolSize < 1) {
            throw new InvalidUserDataException("suiteThreadPoolSize must be greater than or equal to 1.");
        }

        try {
            JavaMethod.of(TestNG.class, Object.class, "setSuiteThreadPoolSize", Integer.class).invoke(testNg, suiteThreadPoolSize);
        } catch (NoSuchMethodException e) {
            if (suiteThreadPoolSize != 1) {
                throw new InvalidUserDataException("The version of TestNG used does not support setting thread pool size.");
            }
        }
    }

    private static class SelectedTestsFilter implements IMethodInterceptor {

        private final List<TestSelectionMatcher> matchers;

        public SelectedTestsFilter(List<TestSelectionMatcher> matchers) {
            this.matchers = matchers;
        }

        @Override
        public List<IMethodInstance> intercept(List<IMethodInstance> methods, ITestContext context) {
            ISuite suite = context.getSuite();
            List<IMethodInstance> filtered = new LinkedList<IMethodInstance>();
            for (IMethodInstance candidate : methods) {
                if (matchesAll(candidate, suite)) {
                    filtered.add(candidate);
                }
            }
            return filtered;
        }

        private boolean matchesAll(IMethodInstance candidate, ISuite suite) {
            for (TestSelectionMatcher matcher : matchers) {
                if (!matcher.matchesTest(candidate.getMethod().getTestClass().getName(), candidate.getMethod().getMethodName())
                    && !matcher.matchesTest(suite.getName(), null)) {
                    return false;
                }
            }
            return true;
        }
    }

}
