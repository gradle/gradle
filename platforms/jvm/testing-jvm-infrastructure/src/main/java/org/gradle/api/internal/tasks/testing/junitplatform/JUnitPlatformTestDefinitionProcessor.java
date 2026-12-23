/*
 * Copyright 2018 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.junitplatform;

import org.gradle.api.internal.tasks.testing.ClassTestDefinition;
import org.gradle.api.internal.tasks.testing.DirectoryBasedTestDefinition;
import org.gradle.api.internal.tasks.testing.TestDefinition;
import org.gradle.api.internal.tasks.testing.TestDefinitionConsumer;
import org.gradle.api.internal.tasks.testing.TestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.filter.TestFilterSpec;
import org.gradle.api.internal.tasks.testing.filter.TestSelectionMatcher;
import org.gradle.api.internal.tasks.testing.junit.AbstractJUnitTestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.retry.TestRetrySelectorResolver;
import org.gradle.api.internal.tasks.testing.junitplatform.filters.ClassMethodNameFilter;
import org.gradle.api.internal.tasks.testing.junitplatform.filters.DelegatingByTypeFilter;
import org.gradle.api.internal.tasks.testing.junitplatform.filters.FilePathFilter;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.actor.Actor;
import org.gradle.internal.actor.ActorFactory;
import org.gradle.internal.id.IdGenerator;
import org.gradle.internal.time.Clock;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.support.descriptor.DirectorySource;
import org.junit.platform.engine.support.descriptor.FileSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.PostDiscoveryFilter;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import javax.annotation.WillCloseWhenClosed;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.gradle.api.internal.tasks.testing.junit.JUnitTestExecutor.isNestedClassInsideEnclosedRunner;
import static org.junit.platform.launcher.EngineFilter.excludeEngines;
import static org.junit.platform.launcher.EngineFilter.includeEngines;
import static org.junit.platform.launcher.TagFilter.excludeTags;
import static org.junit.platform.launcher.TagFilter.includeTags;

/**
 * A {@link TestDefinitionProcessor} for JUnit Platform.
 * <p>
 * This class is instantiated by reflection from {@link JUnitPlatformTestDefinitionProcessorFactory}.
 */
@SuppressWarnings("unused")
@NullMarked
public final class JUnitPlatformTestDefinitionProcessor extends AbstractJUnitTestDefinitionProcessor<TestDefinition> {
    private final JUnitPlatformSpec spec;
    private final IdGenerator<?> idGenerator;
    private final Clock clock;

    @Nullable
    private CollectThenExecuteTestDefinitionConsumer testClassExecutor;
    @Nullable
    private BackwardsCompatibleLauncherSession launcherSession;
    @Nullable
    private ClassLoader junitClassLoader;

    public JUnitPlatformTestDefinitionProcessor(JUnitPlatformSpec spec, IdGenerator<?> idGenerator, ActorFactory actorFactory, Clock clock, TestRetrySelectorResolver retrySelectorResolver) {
        super(actorFactory, retrySelectorResolver);
        this.spec = spec;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    @Override
    public void assertTestFrameworkAvailable() {
        try {
            Class.forName("org.junit.platform.launcher.core.LauncherFactory");
        } catch (ClassNotFoundException e) {
            throw new TestFrameworkNotAvailableException("Failed to load JUnit Platform.  Please ensure that all JUnit Platform dependencies are available on the test's runtime classpath, including the JUnit Platform launcher.");
        }
    }

    @Override
    protected TestDefinitionConsumer<TestDefinition> createTestExecutor(Actor resultProcessorActor) {
        TestResultProcessor threadSafeResultProcessor = resultProcessorActor.getProxy(TestResultProcessor.class);
        launcherSession = BackwardsCompatibleLauncherSession.open();
        ClassLoader junitClassLoader = Thread.currentThread().getContextClassLoader();
        testClassExecutor = new CollectThenExecuteTestDefinitionConsumer(threadSafeResultProcessor, launcherSession, junitClassLoader, spec, idGenerator, clock, retrySelectorResolver);
        return testClassExecutor;
    }

    @Override
    public void stop() {
        if (startedProcessing) {
            Objects.requireNonNull(testClassExecutor).processAllTestDefinitions();
            Objects.requireNonNull(launcherSession).close();
            super.stop();
        }
    }

    private static final class CollectThenExecuteTestDefinitionConsumer implements TestDefinitionConsumer<TestDefinition> {
        private final List<DiscoverySelector> selectors = new ArrayList<>();
        private final List<Path> testDefinitionDirs = new ArrayList<>();
        // The classes whose failed tests are retried, with the unique ids of these tests
        private final Map<Class<?>, Set<String>> retriedClasses = new LinkedHashMap<>();

        private final TestResultProcessor resultProcessor;
        private final TestRetrySelectorResolver retrySelectorResolver;
        private final BackwardsCompatibleLauncherSession launcherSession;
        private final ClassLoader junitClassLoader;
        private final JUnitPlatformSpec spec;
        private final IdGenerator<?> idGenerator;
        private final Clock clock;
        // The test name patterns of the test definitions that run failed tests again
        private final Set<String> retryIncludedTests = new LinkedHashSet<>();
        // The unique ids that select the failed tests to run again
        private final Set<String> retrySelectedUniqueIds = new LinkedHashSet<>();
        @Nullable
        private TestSelectionMatcher cachedMatcher;

        CollectThenExecuteTestDefinitionConsumer(TestResultProcessor resultProcessor, BackwardsCompatibleLauncherSession launcherSession, ClassLoader junitClassLoader, JUnitPlatformSpec spec, IdGenerator<?> idGenerator, Clock clock, TestRetrySelectorResolver retrySelectorResolver) {
            this.retrySelectorResolver = retrySelectorResolver;
            this.resultProcessor = resultProcessor;
            this.launcherSession = launcherSession;
            this.junitClassLoader = junitClassLoader;
            this.spec = spec;
            this.idGenerator = idGenerator;
            this.clock = clock;
        }

        @Override
        public void accept(TestDefinition testDefinition) {
            if (testDefinition instanceof ClassTestDefinition) {
                executeClass((ClassTestDefinition) testDefinition);
            } else if (testDefinition instanceof DirectoryBasedTestDefinition) {
                executeDirectory((DirectoryBasedTestDefinition) testDefinition);
            } else {
                throw new IllegalStateException("Unexpected test definition type " + testDefinition.getClass().getName());
            }
        }

        private void executeClass(ClassTestDefinition testDefinition) {
            Class<?> klass = loadClass(testDefinition.getTestClassName());
            if (isInnerClass(klass) || (supportsVintageTests() && isNestedClassInsideEnclosedRunner(klass))) {
                return;
            }
            retryIncludedTests.addAll(testDefinition.getIncludedTests());
            Set<String> retryUniqueIds = testDefinition.getUniqueIds();
            if (!retryUniqueIds.isEmpty()) {
                // Only the failed tests of this class are retried
                retriedClasses.put(klass, retryUniqueIds);
                return;
            }
            if (isExcludedAndHasNoNestedClasses(klass)) {
                // Class is explicitly excluded by name and has no nested classes that would
                // need it as a discovery root. Skipping it as a selector avoids discovering
                // tests that the post-discovery filter would exclude anyway.
                return;
            }
            selectors.add(DiscoverySelectors.selectClass(klass));
        }

        private boolean isExcludedAndHasNoNestedClasses(Class<?> klass) {
            TestFilterSpec filterSpec = spec.getFilter();
            if (filterSpec.getExcludedTests().isEmpty()) {
                return false;
            }
            // Conservative: any declared class (even non-test inner classes) is treated as a
            // potential nested test class, so we keep the selector to let JUnit Platform discover
            // nested tests. The post-discovery filter handles any extra class that slips through.
            return matcher().matchesExcludeClassExactly(klass.getName()) && klass.getDeclaredClasses().length == 0;
        }

        private TestSelectionMatcher matcher() {
            if (cachedMatcher == null) {
                cachedMatcher = new TestSelectionMatcher(spec.getFilter());
            }
            return cachedMatcher;
        }

        private void executeDirectory(DirectoryBasedTestDefinition testDefinition) {
            selectors.add(DiscoverySelectors.selectDirectory(testDefinition.getTestDefinitionsDir()));
            retryIncludedTests.addAll(testDefinition.getIncludedTests());
            try {
                testDefinitionDirs.add(testDefinition.getTestDefinitionsDir().toPath().toRealPath());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        private void processAllTestDefinitions() {
            Launcher launcher = Objects.requireNonNull(launcherSession).getLauncher();
            selectFailedTestsOfRetriedClasses(launcher);
            LauncherDiscoveryRequest discoveryRequest = createLauncherDiscoveryRequest();
            JUnitPlatformTestExecutionListener executionListener = new JUnitPlatformTestExecutionListener(resultProcessor, clock, idGenerator, testDefinitionDirs, retrySelectorResolver);
            if (spec.isDryRun()) {
                TestPlan testPlan = launcher.discover(discoveryRequest);
                executeDryRun(testPlan, executionListener);
            } else {
                launcher.execute(discoveryRequest, executionListener);
            }
            executionListener.throwAnyFatalExceptions();
        }

        /**
         * Selects the failed tests of the retried classes by their unique ids.
         * Not every test engine finds a test by its unique id. All tests of a class run again when one of its failed tests is not found.
         */
        private void selectFailedTestsOfRetriedClasses(Launcher launcher) {
            if (retriedClasses.isEmpty()) {
                return;
            }
            List<DiscoverySelector> uniqueIdSelectors = new ArrayList<>();
            for (Set<String> uniqueIds : retriedClasses.values()) {
                for (String uniqueId : uniqueIds) {
                    uniqueIdSelectors.add(DiscoverySelectors.selectUniqueId(uniqueId));
                }
            }
            LauncherDiscoveryRequestBuilder requestBuilder = LauncherDiscoveryRequestBuilder.request().selectors(uniqueIdSelectors);
            addEnginesFilter(requestBuilder);
            TestPlan testPlan = launcher.discover(requestBuilder.build());
            Map<String, TestIdentifier> found = new HashMap<>();
            for (TestIdentifier root : testPlan.getRoots()) {
                for (TestIdentifier descendant : testPlan.getDescendants(root)) {
                    found.put(descendant.getUniqueId(), descendant);
                }
            }
            for (Map.Entry<Class<?>, Set<String>> entry : retriedClasses.entrySet()) {
                boolean allFound = true;
                for (String uniqueId : entry.getValue()) {
                    allFound &= isFound(uniqueId, found);
                }
                if (allFound) {
                    for (String uniqueId : entry.getValue()) {
                        selectors.add(DiscoverySelectors.selectUniqueId(uniqueId));
                    }
                    retrySelectedUniqueIds.addAll(entry.getValue());
                } else {
                    selectors.add(DiscoverySelectors.selectClass(entry.getKey()));
                    retryIncludedTests.add(entry.getKey().getName());
                }
            }
        }

        /**
         * Whether the test engine found the test, or the method that registers the test when it runs,
         * as for an invocation of a parameterized test.
         */
        private static boolean isFound(String uniqueId, Map<String, TestIdentifier> found) {
            if (found.containsKey(uniqueId)) {
                return true;
            }
            String ancestorId = uniqueId;
            while (true) {
                // The values of the segments of a unique id do not contain these characters
                int lastSegment = ancestorId.lastIndexOf("/[");
                if (lastSegment <= 0) {
                    return false;
                }
                ancestorId = ancestorId.substring(0, lastSegment);
                TestIdentifier ancestor = found.get(ancestorId);
                if (ancestor != null) {
                    return ancestor.getSource().filter(source -> source instanceof MethodSource).isPresent();
                }
            }
        }

        private Class<?> loadClass(String className) {
            try {
                return Class.forName(className, false, junitClassLoader);
            } catch (ClassNotFoundException e) {
                throw UncheckedException.throwAsUncheckedException(e);
            }
        }

        private boolean isInnerClass(Class<?> klass) {
            return klass.getEnclosingClass() != null && !Modifier.isStatic(klass.getModifiers());
        }

        /**
         * Test whether {@code org.junit.vintage:junit-vintage-engine} and {@code junit:junit} are
         * available on the classpath. This allows us to enable or disable certain behavior
         * which may attempt to load classes from these modules.
         */
        private boolean supportsVintageTests() {
            try {
                Class.forName("org.junit.vintage.engine.VintageTestEngine", false, junitClassLoader);
                Class.forName("org.junit.runner.Request", false, junitClassLoader);
                return true;
            } catch (ClassNotFoundException e) {
                return false;
            }
        }

        private LauncherDiscoveryRequest createLauncherDiscoveryRequest() {
            LauncherDiscoveryRequestBuilder requestBuilder = LauncherDiscoveryRequestBuilder.request()
                .selectors(selectors);

            addTestNameFilters(requestBuilder);
            addEnginesFilter(requestBuilder);
            addTagsFilter(requestBuilder);

            return requestBuilder.build();
        }

        /**
         * Builds the post-discovery filter applying this task's include and exclude patterns. Nothing is
         * added to the request when there are no patterns.
         * <p>
         * Descriptors are routed by {@link org.junit.platform.engine.TestSource} type:
         * <ul>
         *   <li>{@link FileSource} and {@link DirectorySource} to {@link FilePathFilter}, matched by path
         *       relative to this task's test definition directories.
         *   <li>Everything else, including descriptors with no source, to {@link ClassMethodNameFilter},
         *       matched by class and method name.
         * </ul>
         * <p>
         * {@link FilePathFilter} falls back to the class filter for a file under none of those
         * directories, so it is registered whether or not the run has directory selectors.
         *
         * @see FilePathFilter
         * @see ClassMethodNameFilter
         */
        private void addTestNameFilters(LauncherDiscoveryRequestBuilder requestBuilder) {
            PostDiscoveryFilter filter = testNameFilter(spec.getFilter());
            if (filter != null) {
                requestBuilder.filters(filter);
            }
            // The test definitions that run failed tests again select the tests to run. These tests must also pass the filter of this task.
            PostDiscoveryFilter retryFilter = testNameFilter(new TestFilterSpec(retryIncludedTests, Collections.<String>emptySet(), Collections.<String>emptySet()));
            if (retryFilter != null) {
                // The tests that are selected by their unique ids are selected exactly, whatever their names are
                requestBuilder.filters((PostDiscoveryFilter) descriptor -> isSelectedByUniqueId(descriptor.getUniqueId().toString())
                    ? FilterResult.included("Selected by unique id")
                    : retryFilter.apply(descriptor));
            }
        }

        /**
         * Whether the test or container with the given unique id is selected to run again by a unique id, is part of such a container, or contains such a test.
         */
        private boolean isSelectedByUniqueId(String uniqueId) {
            for (String selected : retrySelectedUniqueIds) {
                if (uniqueId.equals(selected) || uniqueId.startsWith(selected + "/") || selected.startsWith(uniqueId + "/")) {
                    return true;
                }
            }
            return false;
        }

        @Nullable
        private PostDiscoveryFilter testNameFilter(TestFilterSpec filterSpec) {
            if (isNotEmpty(filterSpec)) {
                TestSelectionMatcher matcher = new TestSelectionMatcher(filterSpec, testDefinitionDirs);

                ClassMethodNameFilter classFilter = new ClassMethodNameFilter(matcher);
                DelegatingByTypeFilter delegatingFilter = new DelegatingByTypeFilter(classFilter);

                FilePathFilter fileFilter = new FilePathFilter(matcher, classFilter);
                delegatingFilter.addDelegate(FileSource.class, fileFilter);
                delegatingFilter.addDelegate(DirectorySource.class, fileFilter);

                return delegatingFilter;
            }
            return null;
        }

        private void addEnginesFilter(LauncherDiscoveryRequestBuilder requestBuilder) {
            List<String> includeEngines = spec.getIncludeEngines();
            if (!includeEngines.isEmpty()) {
                requestBuilder.filters(includeEngines(includeEngines));
            }
            List<String> excludeEngines = spec.getExcludeEngines();
            if (!excludeEngines.isEmpty()) {
                requestBuilder.filters(excludeEngines(excludeEngines));
            }
        }

        private void addTagsFilter(LauncherDiscoveryRequestBuilder requestBuilder) {
            List<String> includeTags = spec.getIncludeTags();
            if (!includeTags.isEmpty()) {
                requestBuilder.filters(includeTags(includeTags));
            }
            List<String> excludeTags = spec.getExcludeTags();
            if (!excludeTags.isEmpty()) {
                requestBuilder.filters(excludeTags(excludeTags));
            }
        }

        private void executeDryRun(TestPlan testPlan, TestExecutionListener listener) {
            listener.testPlanExecutionStarted(testPlan);

            for (TestIdentifier root : testPlan.getRoots()) {
                dryRun(root, testPlan, listener);
            }

            listener.testPlanExecutionFinished(testPlan);
        }

        private void dryRun(TestIdentifier testIdentifier, TestPlan testPlan, TestExecutionListener listener) {
            Set<TestIdentifier> children = testPlan.getChildren(testIdentifier);
            if (testIdentifier.isTest() || (testIdentifier.getParentId().isPresent() && children.isEmpty())) {
                listener.executionSkipped(testIdentifier, "Gradle test execution dry run");
            } else {
                listener.executionStarted(testIdentifier);

                for (TestIdentifier child : children) {
                    dryRun(child, testPlan, listener);
                }
                listener.executionFinished(testIdentifier, TestExecutionResult.successful());
            }
        }

        private boolean isNotEmpty(TestFilterSpec filter) {
            return !filter.getIncludedTests().isEmpty()
                || !filter.getIncludedTestsCommandLine().isEmpty()
                || !filter.getExcludedTests().isEmpty();
        }
    }

    private static final class BackwardsCompatibleLauncherSession implements AutoCloseable {

        static BackwardsCompatibleLauncherSession open() {
            try {
                LauncherSession launcherSession = LauncherFactory.openSession();
                return new BackwardsCompatibleLauncherSession(launcherSession);
            } catch (NoSuchMethodError ignore) {
                // JUnit Platform version on test classpath does not yet support launcher sessions
                return new BackwardsCompatibleLauncherSession(LauncherFactory.create(), () -> {});
            }
        }

        private final Launcher launcher;
        private final Runnable onClose;

        BackwardsCompatibleLauncherSession(@WillCloseWhenClosed LauncherSession session) {
            this(session.getLauncher(), session::close);
        }

        BackwardsCompatibleLauncherSession(Launcher launcher, Runnable onClose) {
            this.launcher = launcher;
            this.onClose = onClose;
        }

        Launcher getLauncher() {
            return launcher;
        }

        @Override
        public void close() {
            onClose.run();
        }
    }
}
