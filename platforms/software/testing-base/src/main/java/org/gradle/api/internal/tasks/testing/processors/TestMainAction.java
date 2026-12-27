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

package org.gradle.api.internal.tasks.testing.processors;

import org.gradle.api.internal.tasks.testing.TestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.TestCompleteEvent;
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.TestStartEvent;
import org.gradle.api.internal.tasks.testing.detection.TestDetector;
import org.gradle.api.internal.tasks.testing.results.AttachParentTestResultProcessor;
import org.gradle.api.tasks.testing.TestFailure;
import org.gradle.internal.time.Clock;
import org.gradle.internal.work.WorkerLeaseService;
import org.jspecify.annotations.NullMarked;

public class TestMainAction implements Runnable {
    private final TestDetector detector;
    private final TestDefinitionProcessor<?> processor;
    private final TestResultProcessor resultProcessor;
    private final WorkerLeaseService workerLeaseService;
    private final Clock clock;
    private final Object rootTestSuiteId;
    private final String displayName;

    public TestMainAction(TestDetector detector, TestDefinitionProcessor<?> processor, TestResultProcessor resultProcessor, WorkerLeaseService workerLeaseService, Clock clock, Object rootTestSuiteId, String displayName) {
        this.detector = detector;
        this.processor = processor;
        this.resultProcessor = resultProcessor;
        this.workerLeaseService = workerLeaseService;
        this.clock = clock;
        this.rootTestSuiteId = rootTestSuiteId;
        this.displayName = displayName;
    }

    @Override
    public void run() {
        runAsRootSuite(resultProcessor, clock, rootTestSuiteId, displayName, rootResultProcessor -> {
            processTests(detector, processor, rootResultProcessor, workerLeaseService);
            return false;
        });
    }

    /**
     * The tests of a root test suite.
     */
    @NullMarked
    public interface RootSuiteTests {
        /**
         * Runs the tests and reports their results to the given processor, which makes the tests part of the root test suite.
         *
         * @return whether the failures of the tests are resolved, so that they do not fail the root test suite, see {@link TestCompleteEvent#withChildFailuresResolved(long)}
         */
        boolean run(TestResultProcessor rootResultProcessor);
    }

    /**
     * Runs the given tests as the tests of one root test suite. The tests may be detected and processed several times, see {@link #processTests}.
     *
     * @return whether the failures of the tests are resolved
     */
    public static boolean runAsRootSuite(TestResultProcessor resultProcessor, Clock clock, Object rootTestSuiteId, String displayName, RootSuiteTests tests) {
        TestResultProcessor rootResultProcessor = new AttachParentTestResultProcessor(resultProcessor);
        TestDescriptorInternal suite = new RootTestSuiteDescriptor(rootTestSuiteId, displayName);
        rootResultProcessor.started(suite, new TestStartEvent(clock.getCurrentTime()));

        boolean failuresResolved = false;
        try {
            failuresResolved = tests.run(rootResultProcessor);
        } catch (Throwable ex) {
            rootResultProcessor.failure(suite.getId(), TestFailure.fromTestFrameworkFailure(ex));
        } finally {
            long endTime = clock.getCurrentTime();
            rootResultProcessor.completed(suite.getId(), failuresResolved ? TestCompleteEvent.withChildFailuresResolved(endTime) : new TestCompleteEvent(endTime));
        }
        return failuresResolved;
    }

    /**
     * Detects tests and processes them with the given processor, and waits for the tests to complete.
     */
    public static void processTests(TestDetector detector, TestDefinitionProcessor<?> processor, TestResultProcessor resultProcessor, WorkerLeaseService workerLeaseService) {
        processor.startProcessing(resultProcessor);
        try {
            detector.detect();
        } finally {
            // Release worker lease while waiting for tests to complete
            workerLeaseService.blocking(processor::stop);
        }
    }
}
