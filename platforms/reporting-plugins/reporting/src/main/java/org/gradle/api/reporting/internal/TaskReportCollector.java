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
package org.gradle.api.reporting.internal;

import com.google.common.collect.ImmutableList;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.internal.TaskInternal;
import org.gradle.api.internal.tasks.TaskExecutionOutcome;
import org.gradle.api.internal.tasks.TaskStateInternal;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.reporting.Report;
import org.gradle.api.reporting.Reporting;
import org.gradle.execution.taskgraph.TaskFinishedListener;
import org.gradle.internal.buildevents.TaskReports;
import org.gradle.internal.buildevents.WrittenReport;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Collects the enabled reports of each {@link Reporting} task that ran or whose outputs are up-to-date or from the cache.
 * The reports of a task that was skipped or had no source are not from this build, so they are left out.
 */
@ServiceScope(Scope.BuildTree.class)
public class TaskReportCollector implements TaskReports {
    private static final Logger LOGGER = Logging.getLogger(TaskReportCollector.class);

    private final ListenerManager listenerManager;
    private final Queue<WrittenReport> reports = new ConcurrentLinkedQueue<>();

    public TaskReportCollector(ListenerManager listenerManager) {
        this.listenerManager = listenerManager;
    }

    @Override
    public void start() {
        listenerManager.addListener((TaskFinishedListener) this::taskFinished);
    }

    @Override
    public List<WrittenReport> getReports() {
        return ImmutableList.copyOf(reports);
    }

    private void taskFinished(TaskInternal task) {
        if (!(task instanceof Reporting)) {
            return;
        }
        TaskStateInternal state = task.getState();
        TaskExecutionOutcome outcome = state.getOutcome();
        if (outcome != TaskExecutionOutcome.EXECUTED && outcome != TaskExecutionOutcome.UP_TO_DATE && outcome != TaskExecutionOutcome.FROM_CACHE) {
            return;
        }
        Map<String, File> formats;
        try {
            formats = enabledReports((Reporting<?>) task);
        } catch (RuntimeException e) {
            // The reports are only listed in the summary of a build in agent mode, and must not fail the task
            LOGGER.debug("Could not collect the reports of {}", task, e);
            return;
        }
        if (formats.isEmpty()) {
            return;
        }
        boolean failed = state.getFailure() != null;
        reports.add(new WrittenReport(
            task.getTaskIdentity().getTaskType().getSimpleName(),
            task.getTaskIdentity().getBuildTreePath().asString(),
            failed,
            failed,
            formats
        ));
    }

    private static Map<String, File> enabledReports(Reporting<?> task) {
        Map<String, File> formats = new TreeMap<>();
        for (Object element : task.getReports()) {
            Report report = (Report) element;
            if (!report.getRequired().getOrElse(false)) {
                continue;
            }
            FileSystemLocation location = report.getOutputLocation().getOrNull();
            if (location != null) {
                formats.put(report.getName(), location.getAsFile());
            }
        }
        return formats;
    }
}
