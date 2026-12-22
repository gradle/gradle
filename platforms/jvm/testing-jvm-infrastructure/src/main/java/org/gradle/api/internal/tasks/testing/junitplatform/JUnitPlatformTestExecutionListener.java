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

package org.gradle.api.internal.tasks.testing.junitplatform;

import org.gradle.api.internal.tasks.testing.DefaultNestedTestSuiteDescriptor;
import org.gradle.api.internal.tasks.testing.DefaultParameterizedTestDescriptor;
import org.gradle.api.internal.tasks.testing.DefaultTestClassDescriptor;
import org.gradle.api.internal.tasks.testing.DefaultTestDescriptor;
import org.gradle.api.internal.tasks.testing.DefaultTestFailure;
import org.gradle.api.internal.tasks.testing.DefaultTestFileAttachmentDataEvent;
import org.gradle.api.internal.tasks.testing.DefaultTestKeyValueDataEvent;
import org.gradle.api.internal.tasks.testing.DefaultTestSuiteDescriptor;
import org.gradle.api.internal.tasks.testing.TestCompleteEvent;
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.filter.TestSelectionMatcher;
import org.gradle.api.internal.tasks.testing.retry.TestRetrySelector;
import org.gradle.api.internal.tasks.testing.retry.TestRetrySelectorResolver;
import org.gradle.api.internal.tasks.testing.TestStartEvent;
import org.gradle.api.internal.tasks.testing.failure.DefaultThrowableToTestFailureMapper;
import org.gradle.api.internal.tasks.testing.failure.TestFailureMapper;
import org.gradle.api.internal.tasks.testing.failure.mappers.AssertErrorMapper;
import org.gradle.api.internal.tasks.testing.failure.mappers.AssertjMultipleAssertionsErrorMapper;
import org.gradle.api.internal.tasks.testing.failure.mappers.JUnitComparisonTestFailureMapper;
import org.gradle.api.internal.tasks.testing.failure.mappers.OpenTestAssertionFailedMapper;
import org.gradle.api.internal.tasks.testing.failure.mappers.OpenTestMultipleFailuresErrorMapper;
import org.gradle.api.internal.tasks.testing.source.DefaultClassSource;
import org.gradle.api.internal.tasks.testing.source.DefaultClasspathResourceSource;
import org.gradle.api.internal.tasks.testing.source.DefaultDirectorySource;
import org.gradle.api.internal.tasks.testing.source.DefaultFilePosition;
import org.gradle.api.internal.tasks.testing.source.DefaultFileSource;
import org.gradle.api.internal.tasks.testing.source.DefaultMethodSource;
import org.gradle.api.internal.tasks.testing.source.DefaultNoSource;
import org.gradle.api.internal.tasks.testing.source.DefaultOtherSource;
import org.gradle.api.tasks.testing.TestFailure;
import org.gradle.api.tasks.testing.TestMetadataEvent;
import org.gradle.api.tasks.testing.TestResult.ResultType;
import org.gradle.api.tasks.testing.source.FilePosition;
import org.gradle.api.tasks.testing.source.TestSource;
import org.gradle.internal.MutableBoolean;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.exceptions.DefaultMultiCauseException;
import org.gradle.internal.id.CompositeIdGenerator;
import org.gradle.internal.id.IdGenerator;
import org.gradle.internal.time.Clock;
import org.gradle.util.internal.TextUtil;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.reporting.FileEntry;
import org.junit.platform.engine.reporting.ReportEntry;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.ClasspathResourceSource;
import org.junit.platform.engine.support.descriptor.DirectorySource;
import org.junit.platform.engine.support.descriptor.FileSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.gradle.api.tasks.testing.TestResult.ResultType.SKIPPED;
import static org.junit.platform.engine.TestExecutionResult.Status.ABORTED;
import static org.junit.platform.engine.TestExecutionResult.Status.FAILED;

/**
 * A {@link TestExecutionListener} that maps JUnit5 events to Gradle test events.
 * Most importantly, it will map assertion and platform failures to Gradle's {@link TestFailure} class, which we can send through the TAPI.
 */
@NullMarked
public class JUnitPlatformTestExecutionListener implements TestExecutionListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(JUnitPlatformTestExecutionListener.class);

    private final static List<TestFailureMapper> MAPPERS = Arrays.asList(
        new OpenTestAssertionFailedMapper(),
        new OpenTestMultipleFailuresErrorMapper(),
        new JUnitComparisonTestFailureMapper(),
        new AssertjMultipleAssertionsErrorMapper(),
        new AssertErrorMapper()
    );

    private static final DefaultThrowableToTestFailureMapper FAILURE_MAPPER = new DefaultThrowableToTestFailureMapper(MAPPERS);

    /**
     * Tracks if {@code getUniqueIdObject()} method exists in the current classloader.
     *
     * The method was added in JUnit Platform 1.8, so won't exist in earlier versions that might be the ones we're
     * using at runtime here.
     */
    private static final boolean HAS_GET_UNIQUE_ID_OBJECT_METHOD = Arrays.stream(TestIdentifier.class.getMethods())
        .anyMatch(method -> method.getName().equals("getUniqueIdObject"));

    private static UniqueId getUniqueIdObject(TestIdentifier testIdentifier) {
        return HAS_GET_UNIQUE_ID_OBJECT_METHOD
            ? testIdentifier.getUniqueIdObject()
            : UniqueId.parse(testIdentifier.getUniqueId());
    }

    private static UniqueId.Segment getLastUniqueIdSegment(TestIdentifier testIdentifier) {
        UniqueId uniqueIdObject = getUniqueIdObject(testIdentifier);
        List<UniqueId.Segment> segments = uniqueIdObject.getSegments();
        // No need to check, guaranteed to have at least one segment
        return segments.get(segments.size() - 1);
    }

    /**
     * Determines if the given TestIdentifier represents the test engine.
     *
     * @param testIdentifier the identifier to check
     * @return {@code true} if the TestIdentifier represents the test engine; {@code false} otherwise
     */
    private static boolean isEngineNode(TestIdentifier testIdentifier) {
        String lastSegmentType = getLastUniqueIdSegment(testIdentifier).getType();
        return "engine".equals(lastSegmentType);
    }

    private static final class TestNode {
        private final TestDescriptorInternal descriptor;
        private volatile boolean running;

        private TestNode(TestDescriptorInternal descriptor) {
            this.descriptor = descriptor;
        }
    }

    private final ConcurrentMap<String, TestNode> nodesByUniqueId = new ConcurrentHashMap<>();
    private final Set<Throwable> fatalExceptions = ConcurrentHashMap.newKeySet();
    private final TestResultProcessor resultProcessor;
    private final Clock clock;
    private final IdGenerator<?> idGenerator;
    private final Collection<Path> testDefinitionDirs;

    @Nullable
    private volatile TestPlan currentTestPlan;

    private final TestRetrySelectorResolver retrySelectorResolver;

    public JUnitPlatformTestExecutionListener(TestResultProcessor resultProcessor, Clock clock, IdGenerator<?> idGenerator, Collection<Path> testDefinitionDirs, TestRetrySelectorResolver retrySelectorResolver) {
        this.retrySelectorResolver = retrySelectorResolver;
        this.resultProcessor = resultProcessor;
        this.clock = clock;
        this.idGenerator = idGenerator;
        this.testDefinitionDirs = testDefinitionDirs;
    }

    public void throwAnyFatalExceptions() {
        if (fatalExceptions.isEmpty()) {
            return;
        }
        if (fatalExceptions.size() == 1) {
            throw UncheckedException.throwAsUncheckedException(fatalExceptions.iterator().next());
        } else {
            throw new DefaultMultiCauseException("Multiple fatal exceptions were encountered during test execution", fatalExceptions);
        }
    }

    @Override
    public void reportingEntryPublished(TestIdentifier testIdentifier, ReportEntry entry) {
        publish(testIdentifier, "report entry", new DefaultTestKeyValueDataEvent(convertToInstant(entry.getTimestamp()), entry.getKeyValuePairs()));
    }

    private static Instant convertToInstant(LocalDateTime dateTime) {
        return dateTime.atZone(ZoneId.systemDefault()).toInstant();
    }

    @Override
    public void fileEntryPublished(TestIdentifier testIdentifier, FileEntry entry) {
        // media type can be null if the file is a directory
        String mediaType = entry.getMediaType().orElse(null);
        publish(testIdentifier, "file entry", new DefaultTestFileAttachmentDataEvent(convertToInstant(entry.getTimestamp()), entry.getPath().toAbsolutePath(), mediaType));
    }

    private void publish(TestIdentifier testIdentifier, String entryKind, TestMetadataEvent event) {
        TestDescriptorInternal descriptor = getRunningDescriptor(testIdentifier);
        if (descriptor != null) {
            resultProcessor.published(descriptor.getId(), event);
            return;
        }
        // Entries published before a test starts (e.g. from a Jupiter test class constructor) or after it finishes go
        // to the closest running ancestor, usually the class
        TestDescriptorInternal closestRunningAncestor = findClosestRunningAncestor(testIdentifier);
        if (closestRunningAncestor != null) {
            resultProcessor.published(closestRunningAncestor.getId(), event);
        } else {
            LOGGER.info("Ignoring {} published for '{}' as neither it nor any of its ancestors were running: {}", entryKind, testIdentifier.getDisplayName(), event);
        }
    }

    @Nullable
    private TestDescriptorInternal findClosestRunningAncestor(TestIdentifier testIdentifier) {
        // An engine thread can publish while testPlanExecutionFinished clears the plan, so read it once
        TestPlan testPlan = currentTestPlan;
        if (testPlan == null) {
            return null;
        }
        Optional<TestIdentifier> ancestor = testPlan.getParent(testIdentifier);
        while (ancestor.isPresent()) {
            TestDescriptorInternal descriptor = getRunningDescriptor(ancestor.get());
            if (descriptor != null) {
                return descriptor;
            }
            ancestor = testPlan.getParent(ancestor.get());
        }
        return null;
    }

    @Nullable
    private TestDescriptorInternal getRunningDescriptor(TestIdentifier testIdentifier) {
        TestNode node = nodesByUniqueId.get(testIdentifier.getUniqueId());
        return node != null && node.running ? node.descriptor : null;
    }

    @Nullable
    private TestDescriptorInternal getDescriptor(String uniqueId) {
        TestNode node = nodesByUniqueId.get(uniqueId);
        return node != null ? node.descriptor : null;
    }

    private void markNotRunning(TestIdentifier testIdentifier) {
        TestNode node = nodesByUniqueId.get(testIdentifier.getUniqueId());
        if (node != null) {
            node.running = false;
        }
    }

    @Override
    public void testPlanExecutionStarted(TestPlan testPlan) {
        this.currentTestPlan = testPlan;
    }

    @Override
    public void testPlanExecutionFinished(TestPlan testPlan) {
        this.currentTestPlan = null;
        this.nodesByUniqueId.clear();
    }

    @Override
    public void executionSkipped(TestIdentifier testIdentifier, String reason) {
        executionSkipped(testIdentifier);
    }

    private void executionSkipped(TestIdentifier testIdentifier) {
        executionStarted(testIdentifier);
        reportSkipped(testIdentifier);
    }

    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        // The root node will be "JUnit Jupiter" which isn't expected
        // to be seen as a "real" test suite in many tests, so this
        // test is to make sure we're at least under this event
        // Also give the same treatment to the "engine" segments

        if (testIdentifier.getParentId().isPresent() && !isEngineNode(testIdentifier)) {
            reportStartedUnlessAlreadyStarted(testIdentifier);
        }
    }

    @Override
    public void executionFinished(TestIdentifier testIdentifier, TestExecutionResult testExecutionResult) {
        if (testExecutionResult.getStatus() == ABORTED) {
            testExecutionResult.getThrowable().ifPresent(throwable -> resultProcessor.failure(getId(testIdentifier), DefaultTestFailure.fromTestAssumptionFailure(throwable)));
            reportSkipped(testIdentifier);
            return;
        }
        if (testExecutionResult.getStatus() == FAILED) {
            reportStartedUnlessAlreadyStarted(testIdentifier);
            Throwable failure = testExecutionResult.getThrowable().orElseGet(() -> new AssertionError("test failed but did not report an exception"));
            if (testIdentifier.isTest()) {
                reportTestFailure(testIdentifier, failure);
            } else {
                // Container-level failure (e.g. @BeforeAll threw, class init blew up, no test method
                // ever got to run) — classify as a framework failure so the granularity bypass in
                // TestEventLogger surfaces it even under non-default testLogging configurations
                // that would otherwise filter the synthesized leaf. Symmetric with how
                // JUnitTestExecutor.accept emits the analogous JUnit 4 failure.
                TestDescriptorInternal syntheticTestDescriptor = createSyntheticTestDescriptorForContainer(testIdentifier);
                resultProcessor.started(syntheticTestDescriptor, startEvent(getId(testIdentifier)));
                TestRetrySelector retrySelector = retrySelectorFor(testIdentifier, syntheticTestDescriptor);
                resultProcessor.failure(syntheticTestDescriptor.getId(), DefaultTestFailure.fromTestFrameworkFailure(failure, null, retrySelector));
                resultProcessor.completed(syntheticTestDescriptor.getId(), completeEvent());
            }
        }
        if (wasStarted(testIdentifier)) {
            markNotRunning(testIdentifier);
            resultProcessor.completed(getId(testIdentifier), completeEvent());
        }
    }

    /**
     * Tells the test retry how to select the given failed test.
     */
    private TestRetrySelector retrySelectorFor(TestIdentifier testIdentifier, TestDescriptorInternal descriptor) {
        // The classes that the test engine has loaded for the test and for the containers that the test is part of, starting with the outermost.
        // The outermost class is what a test worker processes when it runs the test.
        List<Class<?>> testClasses = new ArrayList<>();
        File file = null;
        Optional<TestIdentifier> current = Optional.of(testIdentifier);
        while (current.isPresent()) {
            Optional<ClassSource> classSource = getClassSource(current.get());
            if (classSource.isPresent()) {
                try {
                    Class<?> testClass = classSource.get().getJavaClass();
                    if (!testClasses.contains(testClass)) {
                        testClasses.add(0, testClass);
                    }
                } catch (RuntimeException | LinkageError e) {
                    // The test engine names a class that cannot be loaded, so the class is only known by its name
                }
            }
            if (file == null) {
                file = getFileSource(current.get()).map(FileSource::getFile).orElse(null);
            }
            current = getParent(current.get());
        }

        if (!testIdentifier.isTest()) {
            // The tests of the container may not have run, so all of them run again
            return retrySelectorResolver.selectClass(descriptor.getClassName(), testClasses);
        }
        if (testClasses.isEmpty() && file != null) {
            // A test worker processes a directory of test definitions as a whole, and a test filter cannot select a part of a file.
            // So all tests of the file run again.
            Optional<String> fileName = TestSelectionMatcher.nameForFile(file, testDefinitionDirs);
            if (fileName.isPresent()) {
                return retrySelectorResolver.selectFile(descriptor.getClassName(), fileName.get());
            }
        }
        return retrySelectorResolver.selectTestByUniqueId(testIdentifier.getUniqueId(), descriptor.getClassName(), descriptor.getName(), testClasses);
    }

    private void reportTestFailure(TestIdentifier testIdentifier, Throwable failure) {
        Object testId = getId(testIdentifier);
        TestDescriptorInternal descriptor = Objects.requireNonNull(getDescriptor(testIdentifier.getUniqueId()));
        TestRetrySelector retrySelector = retrySelectorFor(testIdentifier, descriptor);
        resultProcessor.failure(testId, FAILURE_MAPPER.createFailure(failure, testIdentifier.isTest(), retrySelector));
    }

    private void reportStartedUnlessAlreadyStarted(TestIdentifier testIdentifier) {
        boolean wasNotAlreadyStarted = createDescriptorIfAbsent(testIdentifier);
        // guard against edge cases (e.g. JUnit 4 classes with custom runners that report the class as ignored after reporting it as started)
        if (wasNotAlreadyStarted) {
            TestNode node = Objects.requireNonNull(nodesByUniqueId.get(testIdentifier.getUniqueId()));
            resultProcessor.started(node.descriptor, startEvent(testIdentifier));
            // Set only once started is fully dispatched, as the daemon drops entries for a test it hasn't seen start
            node.running = true;
        }
    }

    private void reportSkipped(TestIdentifier testIdentifier) {
        Objects.requireNonNull(currentTestPlan);
        currentTestPlan.getChildren(testIdentifier).stream()
            .filter(child -> !wasStarted(child))
            .forEach(this::executionSkipped);
        markNotRunning(testIdentifier);
        if (testIdentifier.isTest()) {
            resultProcessor.completed(getId(testIdentifier), completeEvent(SKIPPED));
        } else if (hasClassSource(testIdentifier)) {
            resultProcessor.completed(getId(testIdentifier), completeEvent());
        }
    }

    private TestStartEvent startEvent(TestIdentifier testIdentifier) {
        TestDescriptorInternal closestRegisteredAncestor = getClosestRegisteredAncestor(testIdentifier).orElse(null);
        if (closestRegisteredAncestor == null) {
            return startEvent((Object) null);
        }
        if (!closestRegisteredAncestor.isComposite()) {
            List<String> allEngines = getUniqueIdObject(testIdentifier).getSegments().stream()
                .filter(s -> s.getType().equals("engine"))
                .map(UniqueId.Segment::getValue)
                .collect(Collectors.toList());
            String closestEngine = allEngines.isEmpty() ? "<unknown>" : allEngines.get(allEngines.size() - 1);
            fatalExceptions.add(new IllegalStateException(
                "Closest ancestor '" + closestRegisteredAncestor + "' is not a container." +
                    " This likely means the JUnit Platform TestEngine '" + closestEngine + "' tried to start a test under a non-container parent."
            ));
            // Start it under the root instead to try and avoid causing further issues down the line
            return startEvent((Object) null);
        }
        return startEvent(closestRegisteredAncestor.getId());
    }

    private Optional<TestDescriptorInternal> getClosestRegisteredAncestor(TestIdentifier testIdentifier) {
        return getAncestors(testIdentifier).stream()
            .map(ancestor -> getDescriptor(ancestor.getUniqueId()))
            .filter(Objects::nonNull)
            .findFirst();
    }

    private TestStartEvent startEvent(@Nullable Object parentId) {
        return new TestStartEvent(clock.getCurrentTime(), parentId);
    }

    private TestCompleteEvent completeEvent() {
        return completeEvent(null);
    }

    private TestCompleteEvent completeEvent(@Nullable ResultType resultType) {
        return new TestCompleteEvent(clock.getCurrentTime(), resultType);
    }

    private boolean wasStarted(TestIdentifier testIdentifier) {
        return nodesByUniqueId.containsKey(testIdentifier.getUniqueId());
    }

    private boolean createDescriptorIfAbsent(TestIdentifier node) {
        MutableBoolean wasCreated = new MutableBoolean(false);
        nodesByUniqueId.computeIfAbsent(node.getUniqueId(), uniqueId -> {
            wasCreated.set(true);
            return new TestNode(createDescriptor(node));
        });
        return wasCreated.get();
    }

    private TestDescriptorInternal createDescriptor(TestIdentifier node) {
        // Check for isContainer first
        // Some nodes may be CONTAINER_AND_TEST, and we need to treat them as containers
        if (node.getType().isContainer()) {
            boolean isTestClassId = isTestClassIdentifier(node);
            if (!isTestClassId) {
                // If this isn't obviously a test class, try to create a nested test suite node.
                String displayName = node.getDisplayName();
                Optional<TestDescriptorInternal> parentId = node.getParentId().map(this::getDescriptor);
                if (parentId.isPresent()) {
                    Object candidateId = parentId.get().getId();
                    if (candidateId instanceof CompositeIdGenerator.CompositeId) {
                        return createNestedTestSuite(node, displayName, (CompositeIdGenerator.CompositeId) candidateId);
                    }
                }
            }
            return createTestContainerDescriptor(node);
        }

        if (node.getType().isTest()) {
            return createTestDescriptor(node, node.getLegacyReportingName(), node.getDisplayName());
        }

        throw new IllegalStateException("Unknown TestIdentifier type: " + node.getType());
    }

    private DefaultTestSuiteDescriptor createNestedTestSuite(TestIdentifier node, String displayName, CompositeIdGenerator.CompositeId candidateId) {
        Optional<MethodSource> methodSource = getMethodSource(node);
        if (methodSource.isPresent()) {
            TestDescriptorInternal parentDescriptor = findTestParentDescriptor(node);
            String className = determineClassName(node, parentDescriptor);
            return new DefaultParameterizedTestDescriptor(idGenerator.generateId(), node.getLegacyReportingName(), className, displayName, candidateId);
        } else {
            return new DefaultNestedTestSuiteDescriptor(idGenerator.generateId(), node.getLegacyReportingName(), displayName, candidateId);
        }
    }

    private DefaultTestClassDescriptor createTestContainerDescriptor(TestIdentifier node) {
        String name = extractClassOrResourceName(node);
        String classDisplayName = node.getDisplayName();
        return new DefaultTestClassDescriptor(idGenerator.generateId(), name, classDisplayName, sourceOf(node));
    }

    @SuppressWarnings("all")
    private static TestSource sourceOf(TestIdentifier node) {
        return node.getSource().map(s -> sourceOf(s)).orElse(DefaultNoSource.getInstance());
    }

    public static TestSource sourceOf(org.junit.platform.engine.TestSource source) {
        if (source instanceof FileSource) {
            FileSource fileSource = (FileSource) source;
            FilePosition position = fileSource.getPosition().map(p -> new DefaultFilePosition(p.getLine(), p.getColumn().orElse(null))).orElse(null);
            return new DefaultFileSource(fileSource.getFile(), position);
        } else if (source instanceof DirectorySource) {
            return new DefaultDirectorySource(((DirectorySource) source).getFile());
        } else if (source instanceof ClassSource) {
            ClassSource classSource = (ClassSource) source;
            return new DefaultClassSource(classSource.getClassName());
        } else if (source instanceof MethodSource) {
            MethodSource methodSource = (MethodSource) source;
            return new DefaultMethodSource(methodSource.getClassName(), methodSource.getMethodName());
        } else if (source instanceof ClasspathResourceSource) {
            ClasspathResourceSource classpathResourceSource = (ClasspathResourceSource) source;
            FilePosition position = classpathResourceSource.getPosition().map(p -> new DefaultFilePosition(p.getLine(), p.getColumn().orElse(null))).orElse(null);
            return new DefaultClasspathResourceSource(classpathResourceSource.getClasspathResourceName(), position);
        } else {
            return DefaultOtherSource.getInstance();
        }
    }

    private TestDescriptorInternal createSyntheticTestDescriptorForContainer(TestIdentifier node) {
        assert currentTestPlan != null;
        boolean testsStarted = currentTestPlan.getDescendants(node).stream().anyMatch(this::wasStarted);
        String name = testsStarted ? "executionError" : "initializationError";
        return createTestDescriptor(node, name, name);
    }

    private TestDescriptorInternal createTestDescriptor(TestIdentifier test, String name, String displayName) {
        TestDescriptorInternal parentDescriptor = findTestParentDescriptor(test);
        String className = determineClassName(test, parentDescriptor);
        String classDisplayName = determineClassDisplayName(test, parentDescriptor);
        return new DefaultTestDescriptor(idGenerator.generateId(), className, name, classDisplayName, displayName, sourceOf(test));
    }

    private String determineClassName(TestIdentifier node, @Nullable TestDescriptorInternal parentDescriptor) {
        return determineClassRelatedName(node, parentDescriptor, TestDescriptorInternal::getName);
    }

    private String determineClassDisplayName(TestIdentifier node, @Nullable TestDescriptorInternal parentDescriptor) {
        return determineClassRelatedName(node, parentDescriptor, TestDescriptorInternal::getClassDisplayName);
    }

    private String determineClassRelatedName(TestIdentifier node, @Nullable TestDescriptorInternal parentDescriptor, Function<TestDescriptorInternal, @Nullable String> nameGetter) {
        org.junit.platform.engine.TestSource source = node.getSource().orElse(null);
        if (source instanceof ClassSource || source instanceof MethodSource) {
            if (parentDescriptor == null) {
                return JUnitPlatformSupport.UNKNOWN_CLASS;
            } else {
                String result = nameGetter.apply(parentDescriptor);
                return result != null ? result : JUnitPlatformSupport.UNKNOWN;
            }
        } else if (source == null && parentDescriptor != null && parentDescriptor.getSource() instanceof org.gradle.api.tasks.testing.source.ClassSource) {
            // Spek doesn't provide source for tests, and we need to set the class name for Develocity (DV), which requires it for proper test reporting.
            // If the parent is a Class, it should be safe to use its name here.
            String result = nameGetter.apply(parentDescriptor);
            return result != null ? result : JUnitPlatformSupport.UNKNOWN;
        } else if (parentDescriptor != null) {
            // Non-class-based test (e.g. Cucumber FileSource). Use the parent container's name
            // (typically the relative path to the source file produced by extractClassOrResourceName)
            // so that Build Scans and the test-retry filter receive a stable, non-empty identifier.
            String result = nameGetter.apply(parentDescriptor);
            return result != null && !result.isEmpty() ? result : JUnitPlatformSupport.NON_CLASS;
        } else {
            return JUnitPlatformSupport.NON_CLASS;
        }
    }

    private Object getId(TestIdentifier testIdentifier) {
        return Objects.requireNonNull(getDescriptor(testIdentifier.getUniqueId())).getId();
    }

    private Set<TestIdentifier> getAncestors(TestIdentifier testIdentifier) {
        Set<TestIdentifier> result = new LinkedHashSet<>();
        Optional<TestIdentifier> parent = getParent(testIdentifier);
        while (parent.isPresent()) {
            result.add(parent.get());
            parent = getParent(parent.get());
        }
        return result;
    }

    @Nullable
    private TestIdentifier findTestClassIdentifier(TestIdentifier testIdentifier) {
        // For tests in default method of interface,
        // we might not be able to get the implementation class directly.
        // In this case, we need to retrieve test plan to get the real implementation class.
        return findInAncestors(
            testIdentifier,
            identifier -> isTestClassIdentifier(identifier) ? identifier : null
        );
    }

    @Nullable
    private TestDescriptorInternal findTestParentDescriptor(TestIdentifier testIdentifier) {
        // First do a search for test classes, to match old behavior
        TestIdentifier classIdentifier = findTestClassIdentifier(testIdentifier);
        if (classIdentifier != null) {
            return getDescriptor(classIdentifier.getUniqueId());
        }
        // Otherwise just return the first existing ancestor descriptor
        return findInAncestors(
            testIdentifier,
            identifier -> getDescriptor(identifier.getUniqueId())
        );
    }

    @Nullable
    private <T> T findInAncestors(TestIdentifier testIdentifier, Function<TestIdentifier, @Nullable T> mapper) {
        TestIdentifier current = testIdentifier;
        // Once we hit an engine node, we stop searching, as any class above that is not relevant to the current test.
        while (current != null && !isEngineNode(current)) {
            T result = mapper.apply(current);
            if (result != null) {
                return result;
            }
            current = getParent(current).orElse(null);
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private Optional<TestIdentifier> getParent(TestIdentifier testIdentifier) {
        Objects.requireNonNull(currentTestPlan);
        try {
            return testIdentifier.getParentIdObject().map(currentTestPlan::getTestIdentifier);
        // Some versions of the JDK throw a BootstrapMethodError
        } catch (NoSuchMethodError | BootstrapMethodError ignore) {
            // To support pre-1.10 versions of the JUnit Platform
            return testIdentifier.getParentId().map(currentTestPlan::getTestIdentifier);
        }
    }

    private boolean isTestClassIdentifier(TestIdentifier testIdentifier) {
        return hasClassSource(testIdentifier) && hasDifferentSourceThanAncestor(testIdentifier);
    }

    private String extractClassOrResourceName(TestIdentifier node) {
        TestIdentifier testClassIdentifier = findTestClassIdentifier(node);
        if (testClassIdentifier != null) {
            Optional<ClassSource> classSource = getClassSource(testClassIdentifier);
            if (classSource.isPresent()) {
                return classSource.get().getClassName();
            }
        }

        if (hasFileSource(node)) {
            Optional<String> fileSourceName = computeNameForFileBasedTest(node);
            if (fileSourceName.isPresent()) {
                return fileSourceName.get();
            }
        }

        // Fall back to the unique id of the node.
        // This prevents duplicate class names that our report can't handle,
        // and provides appropriate information for non-class-based testing.
        UniqueId.Segment lastSegment = getLastUniqueIdSegment(node);
        // Remove ':' as we use them in Paths for reporting
        return (lastSegment.getType() + "_" + lastSegment.getValue()).replace(':', '_');
    }

    /**
     * Computes the relative path from the project root to the source file of the given test identifier.
     *
     * @param node the test identifier whose source file path is to be computed, <strong>MUST</strong> possess a {@link FileSource}
     * @return the relative path from the project root to the source file, or {@link Optional#empty()} if the path could not be computed
     */
    private Optional<String> computeNameForFileBasedTest(TestIdentifier node) {
        Object source = node.getSource().orElse(null);
        if (!(source instanceof FileSource)) {
            throw new IllegalArgumentException("Node source must be a FileSource, was: " + source);
        }

        try {
            Path path = ((FileSource) source).getFile().toPath().toRealPath();
            for (Path testDefinitionDir : testDefinitionDirs) {
                if (path.startsWith(testDefinitionDir)) {
                    String relativePath = TextUtil.normaliseFileSeparators(testDefinitionDir.relativize(path).toString());
                    return Optional.of(relativePath);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not compute relative path to source file for test identifier {}", node, e);
        }
        return Optional.empty();
    }

    private static boolean hasClassSource(TestIdentifier testIdentifier) {
        return getClassSource(testIdentifier).isPresent();
    }

    private static Optional<ClassSource> getClassSource(TestIdentifier testIdentifier) {
        return testIdentifier.getSource()
            .filter(source -> source instanceof ClassSource)
            .map(source -> (ClassSource) source);
    }

    private static Optional<MethodSource> getMethodSource(TestIdentifier testIdentifier) {
        return testIdentifier.getSource()
            .filter(source -> source instanceof MethodSource)
            .map(source -> (MethodSource) source);
    }

    private static boolean hasFileSource(TestIdentifier testIdentifier) {
        return getFileSource(testIdentifier).isPresent();
    }

    private static Optional<FileSource> getFileSource(TestIdentifier testIdentifier) {
        return testIdentifier.getSource()
            .filter(source -> source instanceof FileSource)
            .map(source -> (FileSource) source);
    }

    private boolean hasDifferentSourceThanAncestor(TestIdentifier testIdentifier) {
        Objects.requireNonNull(currentTestPlan);

        Optional<TestIdentifier> parent = currentTestPlan.getParent(testIdentifier);
        while (parent.isPresent()) {
            if (Objects.equals(parent.get().getSource(), testIdentifier.getSource())) {
                return false;
            }
            parent = currentTestPlan.getParent(parent.get());
        }
        return true;
    }
}
