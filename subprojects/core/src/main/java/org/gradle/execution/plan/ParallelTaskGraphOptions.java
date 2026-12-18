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

package org.gradle.execution.plan;

import com.google.common.collect.ImmutableSet;
import org.gradle.internal.buildoption.InternalOption;
import org.gradle.internal.buildoption.InternalOptions;
import org.gradle.internal.buildtree.BuildModelParameters;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Internal options of the parallel task graph phase, see {@link ParallelRelationshipResolver}.
 */
@NullMarked
public final class ParallelTaskGraphOptions {

    /**
     * Computes the relationships of nodes in parallel per project. Only used with Isolated Projects and parallel project execution.
     */
    public static final InternalOption<Boolean> PARALLEL_TASK_GRAPH = InternalOptions.ofBoolean("org.gradle.internal.isolated-projects.parallel-task-graph", false);

    /**
     * Whether an access to the state of a project without its lock fails during the phase. Otherwise, the access takes the lock and logs a warning.
     */
    public static final InternalOption<Boolean> STRICT = InternalOptions.ofBoolean("org.gradle.internal.isolated-projects.parallel-task-graph.strict", true);

    /**
     * A directory to write each finalized plan to, see {@link ExecutionPlanDump}.
     */
    public static final InternalOption<@Nullable String> GRAPH_DUMP = InternalOptions.ofStringOrNull("org.gradle.internal.tasks.graph-dump");

    /**
     * Protections of the phase to switch off, separated by commas, to show that the checks catch the resulting bugs. Test scaffolding only.
     * See the {@code FAULT_} constants of {@link org.gradle.internal.work.ProjectConfinement}.
     */
    public static final InternalOption<@Nullable String> FAULT = InternalOptions.ofStringOrNull("org.gradle.internal.isolated-projects.parallel-task-graph.fault");

    /**
     * Logs how long the discovery of the task graph took, for each call that adds entry nodes. Works in every mode.
     */
    public static final InternalOption<Boolean> GRAPH_TIMING = InternalOptions.ofBoolean("org.gradle.internal.tasks.graph-timing", false);

    /**
     * Logs the rule violations of the build while the sequential planner computes the task graph. Ignored when the parallel planner is on.
     */
    public static final InternalOption<Boolean> GRAPH_RULES_REPORT = InternalOptions.ofBoolean("org.gradle.internal.tasks.graph-rules-report", false);

    private ParallelTaskGraphOptions() {
    }

    public static boolean isParallelTaskGraph(InternalOptions options, BuildModelParameters buildModelParameters) {
        return options.getValue(PARALLEL_TASK_GRAPH)
            && buildModelParameters.isIsolatedProjects()
            && buildModelParameters.isParallelProjectExecution();
    }

    /**
     * Whether the option is set. The phase can still be inactive, see {@link #isParallelTaskGraph}.
     */
    public static boolean isRequested(InternalOptions options) {
        return options.getValue(PARALLEL_TASK_GRAPH);
    }

    public static ImmutableSet<String> getFaults(InternalOptions options) {
        String faults = options.getValueOrNull(FAULT);
        if (faults == null) {
            return ImmutableSet.of();
        }
        ImmutableSet.Builder<String> result = ImmutableSet.builder();
        for (String fault : faults.split(",")) {
            if (!fault.trim().isEmpty()) {
                result.add(fault.trim());
            }
        }
        return result.build();
    }
}
