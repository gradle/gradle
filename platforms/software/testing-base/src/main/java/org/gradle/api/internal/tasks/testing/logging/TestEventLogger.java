/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.internal.tasks.testing.logging;

import org.gradle.api.tasks.testing.TestFailure;
import org.gradle.api.tasks.testing.TestFileAttachmentDataEvent;
import org.gradle.api.tasks.testing.TestKeyValueDataEvent;
import org.gradle.api.tasks.testing.TestMetadataEvent;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.tasks.testing.TestDescriptor;
import org.gradle.api.tasks.testing.TestListener;
import org.gradle.api.tasks.testing.TestMetadataListener;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.api.tasks.testing.TestOutputListener;
import org.gradle.api.tasks.testing.TestResult;
import org.gradle.api.tasks.testing.logging.TestLogEvent;
import org.gradle.api.tasks.testing.logging.TestLogging;
import org.gradle.internal.logging.text.StyledTextOutputFactory;
import org.gradle.util.internal.TextUtil;
import org.jspecify.annotations.NullMarked;

import java.util.stream.Collectors;

/**
 * Console logger for test events.
 */
public class TestEventLogger extends AbstractTestLogger implements TestListener, TestOutputListener, TestMetadataListener {
    private static final String INDENT = "    ";

    private final TestExceptionFormatter exceptionFormatter;
    private final TestLogging testLogging;

    public TestEventLogger(StyledTextOutputFactory textOutputFactory, LogLevel logLevel, TestLogging testLogging, TestExceptionFormatter exceptionFormatter) {
        super(textOutputFactory, logLevel, testLogging.getDisplayGranularity().get());
        this.exceptionFormatter = exceptionFormatter;
        this.testLogging = testLogging;
    }

    @Override
    public void beforeSuite(TestDescriptor descriptor) {
        before(descriptor);
    }

    @Override
    public void afterSuite(TestDescriptor descriptor, TestResult result) {
        after(descriptor, result);
    }

    @Override
    public void beforeTest(TestDescriptor descriptor) {
        before(descriptor);
    }

    @Override
    public void afterTest(TestDescriptor descriptor, TestResult result) {
        after(descriptor, result);
    }

    @Override
    public void onOutput(TestDescriptor descriptor, TestOutputEvent outputEvent) {
        if (outputEvent.getDestination() == TestOutputEvent.Destination.StdOut
                && isLoggedEventType(TestLogEvent.STANDARD_OUT)) {
            logEvent(descriptor, TestLogEvent.STANDARD_OUT, TextUtil.indent(outputEvent.getMessage(), INDENT) + "\n");
        } else if (outputEvent.getDestination() == TestOutputEvent.Destination.StdErr
                && isLoggedEventType(TestLogEvent.STANDARD_ERROR)) {
            logEvent(descriptor, TestLogEvent.STANDARD_ERROR, TextUtil.indent(outputEvent.getMessage(), INDENT) + "\n");
        }
    }

    @Override
    @NullMarked
    public void onMetadata(TestDescriptor testDescriptor, TestMetadataEvent metadataEvent) {
        if (shouldLogEvent(testDescriptor, TestLogEvent.METADATA)) {
            if (metadataEvent instanceof TestKeyValueDataEvent) {
                TestKeyValueDataEvent keyValueDataEvent = (TestKeyValueDataEvent) metadataEvent;
                String values = keyValueDataEvent.getValues().entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining());
                logEvent(testDescriptor, TestLogEvent.METADATA, values);
            } else if (metadataEvent instanceof TestFileAttachmentDataEvent) {
                TestFileAttachmentDataEvent attachmentDataEvent = (TestFileAttachmentDataEvent) metadataEvent;
                logEvent(testDescriptor, TestLogEvent.METADATA, attachmentDataEvent.getPath().toString());
            } else {
                logEvent(testDescriptor, TestLogEvent.METADATA, "Unknown metadata event type: " + metadataEvent.getClass());
            }
        }
    }

    private void before(TestDescriptor descriptor) {
        if (shouldLogEvent(descriptor, TestLogEvent.STARTED)) {
            logEvent(descriptor, TestLogEvent.STARTED);
        }
    }

    private void after(TestDescriptor descriptor, TestResult result) {
        TestLogEvent event = getEvent(result);
        boolean bypassGranularity = hasFrameworkFailure(result) || hasOwnFailureOnComposite(descriptor, result);
        if (shouldLogEvent(descriptor, event, bypassGranularity)) {
            String details = shouldLogExceptions(result) ? exceptionFormatter.format(descriptor, result.getExceptions()) : null;
            logEvent(descriptor, event, details);
        }
    }

    private boolean hasFrameworkFailure(TestResult result) {
        for (TestFailure failure : result.getFailures()) {
            if (failure.getDetails().isFrameworkFailure()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A composite descriptor that has its own failures (not just failures inherited from children)
     * has no leaf to surface them at; granularity filtering would hide them entirely.
     * <p>
     * Children's failures don't propagate into a parent's {@link TestResult#getFailures()} — they set the
     * parent's {@code failedChild} flag instead — so a non-empty failure list on a composite is
     * always an own-failure.
     */
    private boolean hasOwnFailureOnComposite(TestDescriptor descriptor, TestResult result) {
        return descriptor.isComposite() && !result.getFailures().isEmpty();
    }

    private TestLogEvent getEvent(TestResult result) {
        switch (result.getResultType()) {
            case SUCCESS: return TestLogEvent.PASSED;
            case FAILURE: return TestLogEvent.FAILED;
            case SKIPPED: return TestLogEvent.SKIPPED;
            default: throw new AssertionError();
        }
    }

    private boolean shouldLogEvent(TestDescriptor descriptor, TestLogEvent event) {
        return shouldLogEvent(descriptor, event, false);
    }

    private boolean shouldLogEvent(TestDescriptor descriptor, TestLogEvent event, boolean bypassGranularity) {
        return (bypassGranularity || isLoggedGranularity(descriptor)) && isLoggedEventType(event);
    }

    private boolean shouldLogExceptions(TestResult result) {
        return testLogging.getShowExceptions().get() && !result.getExceptions().isEmpty();
    }

    private boolean isLoggedGranularity(TestDescriptor descriptor) {
        int level = getLevel(descriptor);
        return ((testLogging.getMinGranularity().get() == -1 && !descriptor.isComposite()) ||
            (testLogging.getMinGranularity().get() > -1 && level >= testLogging.getMinGranularity().get())) &&
            (testLogging.getMaxGranularity().get() == -1 || level <= testLogging.getMaxGranularity().get());
    }

    private int getLevel(TestDescriptor descriptor) {
        int level = 0;
        while (descriptor.getParent() != null) {
            level++;
            descriptor = descriptor.getParent();
        }
        return level;
    }

    private boolean isLoggedEventType(TestLogEvent event) {
        return testLogging.getEvents().get().contains(event);
    }
}
