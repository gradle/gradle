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

package org.gradle.api.internal.tasks;

import org.gradle.api.internal.project.ProjectInternal;
import org.gradle.api.internal.project.taskfactory.TaskIdentity;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.internal.Factory;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;

/**
 * Tracks the tasks that are being created while the parallel task graph phase is active.
 * <p>
 * A task under creation is already in the container, but its configuration actions have not completed.
 * The creating thread keeps the lock of the project until the creation ends, so no other thread of the phase sees the task.
 */
@NullMarked
public final class TaskCreationTracker {
    private static final Logger LOGGER = Logging.getLogger(TaskCreationTracker.class);

    /**
     * Checks a change to the relationships of a task while the phase is active. Such a change is allowed only while the task is being
     * created on the current thread. Otherwise, the result depends on whether the task was resolved before or after the change.
     */
    public static void checkRelationshipChange(TaskIdentity<?> task, String change) {
        if (!ProjectConfinement.isAnyPhaseActive()) {
            return;
        }
        ProjectConfinement.Phase phase = ProjectConfinement.activePhase();
        Path taskIdentityPath = task.getBuildTreePath();
        if (phase == null || !phase.isProjectOfBuild(task.getProjectIdentity().getBuildTreePath()) || ProjectConfinement.isCreatingTask(taskIdentityPath)) {
            return;
        }
        Path creating = ProjectConfinement.innermostTaskCreation();
        String message = "Cannot change the relationships of task " + taskIdentityPath + " with " + change
            + (creating == null ? "" : " while task " + creating + " is being created")
            + " during the parallel task graph phase. "
            + "The result depends on the order in which tasks are realized.";
        if (phase.isStrict()) {
            throw new IllegalStateException(message);
        }
        if (phase.isFirstReport("relationships of " + taskIdentityPath)) {
            LOGGER.warn(message);
        }
    }

    static <T> T create(TaskIdentity<?> task, ProjectInternal project, Factory<T> creation) {
        if (!ProjectConfinement.isAnyPhaseActive()) {
            return creation.create();
        }
        return ProjectConfinement.runTaskCreation(task.getBuildTreePath(), project.getOwner().getAccessLock(), project.getDisplayName(), creation);
    }
}
