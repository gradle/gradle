/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.api.internal.tasks.testing;

import com.google.common.base.Preconditions;
import com.google.common.net.MediaType;
import org.gradle.api.internal.tasks.testing.results.DefaultTestResult;
import org.gradle.api.internal.tasks.testing.results.TestListenerInternal;
import org.gradle.api.internal.tasks.testing.retry.TestRetrySelector;
import org.gradle.api.tasks.testing.TestFailure;
import org.gradle.api.tasks.testing.TestFailureDetails;
import org.gradle.api.tasks.testing.TestMetadataEvent;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.api.tasks.testing.TestResult;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@NullMarked
class DefaultTestEventReporter implements TestEventReporterInternal {

    protected final TestListenerInternal listener;
    protected final TestDescriptorInternal testDescriptor;
    protected final TestResultState testResultState;

    private long startTime;
    private boolean retried;

    DefaultTestEventReporter(TestListenerInternal listener, TestDescriptorInternal testDescriptor, TestResultState testResultState) {
        this.listener = listener;
        this.testDescriptor = testDescriptor;
        this.testResultState = testResultState;
    }

    protected long getStartTime() {
        return startTime;
    }

    /**
     * Only non-composite test events should be counted in the test result state.
     * @return true if this is a composite test event reporter
     */
    protected boolean isComposite() {
        return false;
    }

    @Override
    public void started(Instant startTime) {
        if (!isComposite()) {
            testResultState.incrementTotalCount();
        }
        this.startTime = startTime.toEpochMilli();
        listener.started(testDescriptor, new TestStartEvent(startTime.toEpochMilli(), testDescriptor.getParent() == null ? null : testDescriptor.getParent().getId()));
    }

    @Override
    public void output(Instant logTime, TestOutputEvent.Destination destination, String output) {
        listener.output(testDescriptor, new DefaultTestOutputEvent(logTime.toEpochMilli(), destination, output));
    }

    @Override
    public void metadata(Instant logTime, String key, String value) {
        Preconditions.checkNotNull(logTime, "logTime can not be null!");
        Preconditions.checkNotNull(key, "Metadata key can not be null!");
        Preconditions.checkNotNull(value, "Metadata value can not be null!");
        listener.metadata(testDescriptor, new DefaultTestKeyValueDataEvent(logTime, Collections.singletonMap(key, value)));
    }

    @Override
    public void metadata(Instant logTime, Map<String, String> values) {
        Preconditions.checkNotNull(logTime, "logTime can not be null!");
        Preconditions.checkNotNull(values, "Metadata can not be null!");
        Preconditions.checkArgument(!values.isEmpty(), "Metadata can not be empty!");
        // Groovy callers can pass a map whose keys or values are not strings despite the declared type
        for (Map.Entry<?, ?> entry : values.entrySet()) {
            Object key = entry.getKey();
            Object value = entry.getValue();
            if (!(key instanceof String)) {
                throw new IllegalArgumentException("Metadata keys must be strings, got " + key);
            }
            Preconditions.checkNotNull(value, "Metadata value can not be null!");
            if (!(value instanceof String)) {
                throw new IllegalArgumentException("Metadata value for key '" + key + "' must be a string, got " + value.getClass().getName());
            }
        }

        listener.metadata(testDescriptor, new DefaultTestKeyValueDataEvent(logTime, new LinkedHashMap<>(values)));
    }

    @Override
    public void metadata(TestMetadataEvent metadataEvent) {
        listener.metadata(testDescriptor, metadataEvent);
    }

    @Override
    public void markRetried() {
        retried = true;
    }

    private TestCompleteEvent completeEvent(Instant endTime, TestResult.ResultType resultType) {
        TestCompleteEvent completeEvent = new TestCompleteEvent(endTime.toEpochMilli(), resultType);
        return retried ? completeEvent.asRetried() : completeEvent;
    }

    @Override
    public void attachFile(Instant logTime, Path file) {
        recordAttachment(logTime, file, null);
    }

    @Override
    public void attachFile(Instant logTime, Path file, String mediaType) {
        Preconditions.checkNotNull(mediaType, "Attached file media type can not be null!");
        // The HTML report parses the media type, so reject a malformed one before it is stored in the results
        recordAttachment(logTime, file, MediaType.parse(mediaType).toString());
    }

    private void recordAttachment(Instant logTime, Path file, @Nullable String mediaType) {
        Preconditions.checkNotNull(logTime, "logTime can not be null!");
        Preconditions.checkNotNull(file, "Attached file can not be null!");
        Preconditions.checkArgument(file.isAbsolute(), "Attached file path must be absolute, got '%s'", file);
        listener.metadata(testDescriptor, new DefaultTestFileAttachmentDataEvent(logTime, file, mediaType));
    }

    @Override
    public void succeeded(Instant endTime) {
        if (!isComposite()) {
            testResultState.incrementSuccessfulCount();
        }
        listener.completed(testDescriptor, new DefaultTestResult(TestResult.ResultType.SUCCESS, startTime, endTime.toEpochMilli(), testResultState.getTotalCount(), testResultState.getSuccessfulCount(), testResultState.getFailureCount(), Collections.emptyList(), null, retried), completeEvent(endTime, TestResult.ResultType.SUCCESS));
    }

    @Override
    public void skipped(Instant endTime) {
        skipped(endTime, null);
    }

    @Override
    public void skipped(Instant endTime, @Nullable TestFailure assumptionFailure) {
        listener.completed(testDescriptor, new DefaultTestResult(TestResult.ResultType.SKIPPED, startTime, endTime.toEpochMilli(), testResultState.getTotalCount(), testResultState.getSuccessfulCount(), testResultState.getFailureCount(), Collections.emptyList(), assumptionFailure, retried), completeEvent(endTime, TestResult.ResultType.SKIPPED));
    }

    @Override
    public void failed(Instant endTime, String message, String additionalContent) {
        TestFailureDetails failureDetails = new AssertionFailureDetails(message, Throwable.class.getName(), additionalContent, null, null);
        TestFailure testFailure = new DefaultTestFailure(new Throwable(message), failureDetails, Collections.emptyList(), TestRetrySelector.notRetryable());
        failed(endTime, Collections.singletonList(testFailure));
    }

    @Override
    public void failed(Instant endTime, List<TestFailure> failures) {
        if (!isComposite()) {
            testResultState.incrementFailureCount();
        }
        testResultState.markFailed();
        listener.completed(testDescriptor, new DefaultTestResult(TestResult.ResultType.FAILURE, startTime, endTime.toEpochMilli(), testResultState.getTotalCount(), testResultState.getSuccessfulCount(), testResultState.getFailureCount(), failures, null, retried), completeEvent(endTime, TestResult.ResultType.FAILURE));
    }

    @Override
    public void close() {
        // do nothing
    }

    @Override
    public String toString() {
        return "reporter for " + testDescriptor.getDisplayName();
    }
}
