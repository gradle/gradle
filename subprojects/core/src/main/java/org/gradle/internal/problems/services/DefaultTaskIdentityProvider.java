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

package org.gradle.internal.problems.services;

import org.gradle.api.problems.internal.ProblemTaskIdentityTracker;
import org.gradle.api.problems.internal.TaskIdentity;
import org.gradle.api.problems.internal.TaskIdentityProvider;
import org.gradle.internal.execution.WorkExecutionTracker;
import org.gradle.internal.operations.OperationIdentifier;
import org.jspecify.annotations.Nullable;

/**
 * Finds the task a problem is reported for: first the task the current thread works for,
 * then the task that runs the given build operation.
 */
public class DefaultTaskIdentityProvider implements TaskIdentityProvider {
    private final WorkExecutionTracker workExecutionTracker;

    public DefaultTaskIdentityProvider(WorkExecutionTracker workExecutionTracker) {
        this.workExecutionTracker = workExecutionTracker;
    }

    @Override
    public @Nullable TaskIdentity taskIdentityFor(@Nullable OperationIdentifier id) {
        TaskIdentity taskIdentity = ProblemTaskIdentityTracker.getTaskIdentity();
        if (taskIdentity != null) {
            return taskIdentity;
        }
        return workExecutionTracker
            .getCurrentTask(id)
            .map(task -> new TaskIdentity(task.getTaskIdentity().getBuildTreePath().asString()))
            .orElse(null);
    }
}
