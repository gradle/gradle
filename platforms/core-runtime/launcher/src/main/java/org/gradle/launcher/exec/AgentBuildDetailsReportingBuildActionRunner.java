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

package org.gradle.launcher.exec;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import org.gradle.api.problems.internal.ProblemCounts;
import org.gradle.initialization.BuildEventConsumer;
import org.gradle.internal.build.event.types.AgentBuildDetails;
import org.gradle.internal.buildevents.BuildWideReports;
import org.gradle.internal.buildevents.FailureTextRenderer;
import org.gradle.internal.buildevents.TaskReports;
import org.gradle.internal.buildevents.TestResultCounts;
import org.gradle.internal.buildevents.WrittenReport;
import org.gradle.internal.buildtree.BuildActionRunner;
import org.gradle.internal.buildtree.BuildTreeLifecycleController;
import org.gradle.internal.event.ListenerManager;
import org.gradle.internal.invocation.BuildAction;
import org.gradle.internal.problems.failure.Failure;
import org.gradle.tooling.internal.provider.action.ExecuteBuildAction;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Sends the details that the summary of a build in agent mode needs to the client, as a build event.
 */
public class AgentBuildDetailsReportingBuildActionRunner implements BuildActionRunner {
    private final BuildEventConsumer eventConsumer;
    private final ListenerManager listenerManager;
    private final List<TestResultCounts> testResultCounts;
    private final List<ProblemCounts> problemCounts;
    private final List<TaskReports> taskReports;
    private final BuildWideReports buildWideReports;
    private final BuildActionRunner delegate;

    public AgentBuildDetailsReportingBuildActionRunner(
        BuildEventConsumer eventConsumer,
        ListenerManager listenerManager,
        List<TestResultCounts> testResultCounts,
        List<ProblemCounts> problemCounts,
        List<TaskReports> taskReports,
        BuildWideReports buildWideReports,
        BuildActionRunner delegate
    ) {
        this.eventConsumer = eventConsumer;
        this.listenerManager = listenerManager;
        this.testResultCounts = testResultCounts;
        this.problemCounts = problemCounts;
        this.taskReports = taskReports;
        this.buildWideReports = buildWideReports;
        this.delegate = delegate;
    }

    @Override
    public Result run(BuildAction action, BuildTreeLifecycleController buildController) {
        if (!action.getStartParameter().isAgentMode() || !(action instanceof ExecuteBuildAction)) {
            return delegate.run(action, buildController);
        }

        TaskOutcomeCounter taskCounter = new TaskOutcomeCounter();
        listenerManager.addListener(taskCounter);
        for (TestResultCounts counts : testResultCounts) {
            counts.start();
        }
        for (ProblemCounts counts : problemCounts) {
            counts.start();
        }
        for (TaskReports reports : taskReports) {
            reports.start();
        }
        Result result = delegate.run(action, buildController);
        AgentBuildDetails.TaskCounts tasks = new AgentBuildDetails.TaskCounts(taskCounter.getExecuted(), taskCounter.getAvoided(), taskCounter.getFailed());
        AgentBuildDetails.TestCounts tests = testCounts();
        AgentBuildDetails.ProblemCounts problems = problemCounts();
        eventConsumer.dispatch(new AgentBuildDetails(tasks, tests, problems, failures(result.getRichBuildFailure()), reports()));
        return result;
    }

    private AgentBuildDetails.TestCounts testCounts() {
        long passed = 0;
        long failed = 0;
        long skipped = 0;
        for (TestResultCounts counts : testResultCounts) {
            passed += counts.getPassed();
            failed += counts.getFailed();
            skipped += counts.getSkipped();
        }
        return new AgentBuildDetails.TestCounts(passed, failed, skipped);
    }

    private AgentBuildDetails.ProblemCounts problemCounts() {
        long failures = 0;
        long warnings = 0;
        for (ProblemCounts counts : problemCounts) {
            failures += counts.getFailures();
            warnings += counts.getWarnings();
        }
        return new AgentBuildDetails.ProblemCounts(failures, warnings);
    }

    /**
     * The reports of tasks by task path, then the reports of the whole build by name.
     * Only the formats that were written are kept, and only the reports with a format left.
     */
    private List<AgentBuildDetails.ReportEntry> reports() {
        List<WrittenReport> ofTasks = new ArrayList<>();
        for (TaskReports reports : taskReports) {
            ofTasks.addAll(reports.getReports());
        }
        ofTasks.sort(Comparator.comparing(report -> Objects.requireNonNull(report.getTaskPath())));
        List<WrittenReport> ofBuild = new ArrayList<>(buildWideReports.getReports());
        ofBuild.sort(Comparator.comparing(WrittenReport::getName));

        List<AgentBuildDetails.ReportEntry> entries = new ArrayList<>();
        for (WrittenReport report : Iterables.concat(ofTasks, ofBuild)) {
            Map<String, File> formats = new LinkedHashMap<>();
            for (Map.Entry<String, File> format : report.getFormats().entrySet()) {
                if (isWritten(format.getValue())) {
                    formats.put(format.getKey(), format.getValue());
                }
            }
            if (!formats.isEmpty()) {
                entries.add(new AgentBuildDetails.ReportEntry(report.getName(), report.getTaskPath(), report.isFailed(), report.isDisplayAtEndOfBuild(), formats));
            }
        }
        return entries;
    }

    /**
     * A file is written when it exists. A directory is written when it has a file in it, at any depth,
     * as Gradle creates the output directories of a task before the task runs.
     */
    private static boolean isWritten(File file) {
        if (!file.isDirectory()) {
            return file.exists();
        }
        File[] children = file.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            if (isWritten(child)) {
                return true;
            }
        }
        return false;
    }

    private static List<AgentBuildDetails.FailureEntry> failures(@Nullable Failure failure) {
        if (failure == null) {
            return Collections.emptyList();
        }

        ImmutableList.Builder<AgentBuildDetails.FailureEntry> entries = ImmutableList.builder();
        for (FailureTextRenderer.RenderedFailure rendered : new FailureTextRenderer().render(failure)) {
            entries.add(new AgentBuildDetails.FailureEntry(rendered.getWhere(), rendered.getWhat()));
        }
        return entries.build();
    }
}
