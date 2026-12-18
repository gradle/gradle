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
import org.gradle.internal.Factory;
import org.gradle.internal.work.ProjectConfinement;
import org.jspecify.annotations.NullMarked;

/**
 * Tracks the tasks that are being created while the parallel task graph phase is active.
 * <p>
 * A task under creation is already in the container, but its configuration actions have not completed.
 * The creating thread keeps the lock of the project until the creation ends, so no other thread of the phase sees the task.
 */
@NullMarked
public final class TaskCreationTracker {
    /**
     * Checks a change to a task while a phase is active, see {@link ProjectConfinement#checkTaskChange}.
     */
    public static void checkChange(TaskIdentity<?> task, String change) {
        ProjectConfinement.checkTaskChange(task.getProjectIdentity().getBuildTreePath(), task.getBuildTreePath(), change);
    }

    static <T> T create(TaskIdentity<?> task, ProjectInternal project, Factory<T> creation) {
        if (!ProjectConfinement.isAnyPhaseActive()) {
            return creation.create();
        }
        return ProjectConfinement.runTaskCreation(task.getBuildTreePath(), project.getOwner().getAccessLock(), project.getDisplayName(), creation);
    }
}
