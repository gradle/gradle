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

import org.gradle.api.internal.project.taskfactory.TaskIdentity;
import org.gradle.api.internal.tasks.TaskExecutionOutcome;
import org.gradle.api.internal.tasks.TaskStateInternal;
import org.gradle.api.tasks.TaskState;
import org.gradle.execution.taskgraph.TaskListenerInternal;

/**
 * Counts the tasks that ran and the tasks that were avoided (up-to-date, from cache, no source or skipped), and the tasks that failed.
 * Only tasks with actions are counted, as in the "actionable tasks" line on the console.
 * A failed task is counted as executed and as failed.
 */
public class TaskOutcomeCounter implements TaskListenerInternal {
    private int executed;
    private int avoided;
    private int failed;

    @Override
    public void beforeExecute(TaskIdentity<?> taskIdentity) {
    }

    @Override
    public void afterExecute(TaskIdentity<?> taskIdentity, TaskState state) {
        TaskStateInternal stateInternal = (TaskStateInternal) state;
        TaskExecutionOutcome outcome = stateInternal.getOutcome();
        if (!stateInternal.isActionable() || outcome == null) {
            return;
        }
        if (outcome == TaskExecutionOutcome.EXECUTED) {
            executed++;
        } else {
            avoided++;
        }
        if (stateInternal.getFailure() != null) {
            failed++;
        }
    }

    public int getExecuted() {
        return executed;
    }

    public int getAvoided() {
        return avoided;
    }

    public int getFailed() {
        return failed;
    }
}
