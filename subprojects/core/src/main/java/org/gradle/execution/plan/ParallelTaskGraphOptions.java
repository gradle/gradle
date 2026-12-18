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

import org.gradle.internal.buildoption.InternalOption;
import org.gradle.internal.buildoption.InternalOptions;
import org.gradle.internal.buildtree.BuildModelParameters;
import org.jspecify.annotations.NullMarked;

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
}
