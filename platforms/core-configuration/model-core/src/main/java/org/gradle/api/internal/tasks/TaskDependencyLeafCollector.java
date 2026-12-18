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

import org.gradle.api.Buildable;
import org.gradle.api.Task;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Visits dependency containers right away, and records what they contain that is not itself a container.
 * Used to visit the dependencies of a project while holding its lock, and to hand the result to a context afterwards.
 */
@NullMarked
public final class TaskDependencyLeafCollector implements TaskDependencyResolveContext {
    private final @Nullable Task task;
    private final Set<Object> seen = new HashSet<>();
    private final List<Object> leavesAndFailures = new ArrayList<>();

    private TaskDependencyLeafCollector(@Nullable Task task) {
        this.task = task;
    }

    /**
     * The behavior of {@link TaskDependencyResolveContext#addOwnedByProject} for a context that cannot leave the dependency to its owner.
     */
    public static void addWithLockOfOwner(TaskDependencyResolveContext context, Path projectIdentityPath, Object dependency) {
        ProjectConfinement.Phase phase = ProjectConfinement.current();
        if (phase == null || phase.holdsLockOf(projectIdentityPath)) {
            context.add(dependency);
            return;
        }
        TaskDependencyLeafCollector leaves = new TaskDependencyLeafCollector(context.getTask());
        if (phase.runWithLockOf(projectIdentityPath, () -> leaves.add(dependency))) {
            leaves.visitLeaves(context);
        } else {
            context.add(dependency);
        }
    }

    @Override
    public void add(Object dependency) {
        if (dependency == TaskDependencyContainer.EMPTY || !seen.add(dependency)) {
            return;
        }
        if (dependency instanceof TaskDependencyContainer) {
            ((TaskDependencyContainer) dependency).visitDependencies(this);
        } else if (dependency instanceof Buildable) {
            add(((Buildable) dependency).getBuildDependencies());
        } else {
            leavesAndFailures.add(dependency);
        }
    }

    @Override
    public void visitFailure(Throwable failure) {
        leavesAndFailures.add(new RecordedFailure(failure));
    }

    @Override
    public @Nullable Task getTask() {
        return task;
    }

    private void visitLeaves(TaskDependencyResolveContext context) {
        for (Object item : leavesAndFailures) {
            if (item instanceof RecordedFailure) {
                context.visitFailure(((RecordedFailure) item).failure);
            } else {
                context.add(item);
            }
        }
    }

    private static final class RecordedFailure {
        final Throwable failure;

        RecordedFailure(Throwable failure) {
            this.failure = failure;
        }
    }
}
