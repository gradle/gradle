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

package org.gradle.internal.work;

import org.gradle.internal.Factory;
import org.gradle.internal.resources.ResourceLock;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Marks the threads that take part in the parallel task graph phase.
 * <p>
 * A thread is either in a job, which works on behalf of one project and holds the lock of that project only,
 * or it is the coordinating thread, which resolves its own demands between rounds while holding the locks of all projects of the build.
 */
@NullMarked
public final class ProjectConfinement {

    /**
     * Fault injection values, see {@link Phase#hasFault}. Each one removes one protection, to show that the checks catch the bug.
     */
    public static final String FAULT_NO_ARTIFACT_DEFERRAL = "no-artifact-deferral";
    public static final String FAULT_NO_PATH_DEFERRAL = "no-path-deferral";
    public static final String FAULT_NO_PROJECT_LOCK = "no-project-lock";
    public static final String FAULT_NO_ALL_LOCKS = "no-all-locks";
    public static final String FAULT_NO_FAILED_CREATION_LOOKUP = "no-failed-creation-lookup";
    public static final String FAULT_NO_CREATION_RESOLVE_CHECK = "no-creation-resolve-check";
    public static final String FAULT_NO_CREATION_LOCK_CHECK = "no-creation-lock-check";

    private static final String SEQUENTIAL_HINT = " To build the task graph sequentially, disable 'org.gradle.internal.isolated-projects.parallel-task-graph'.";

    /**
     * The parallel task graph phase.
     */
    public interface Phase {
        /**
         * The thread that started the phase. It holds the locks and synchronizers it took before the phase, and waits for the jobs.
         */
        Thread getCoordinatingThread();

        /**
         * Whether a violation fails the build. Otherwise, it is logged once.
         */
        boolean isStrict();

        /**
         * Whether the given protection is switched off, for fault injection.
         */
        boolean hasFault(String fault);

        /**
         * Whether the given project belongs to the build whose task graph the phase resolves. The checks of the phase apply to these projects only.
         */
        boolean isProjectOfBuild(Path projectIdentityPath);

        /**
         * Runs the action while holding the lock of the given project of the build.
         * Releases the project locks that the current thread holds while it does so.
         *
         * @return {@code false} when the project is not a project of the build, without running the action.
         */
        boolean runWithLockOf(Path projectIdentityPath, Runnable action);

        /**
         * Whether the current thread holds the lock of the given project. Returns {@code true} for a project that is not a project of the build.
         */
        boolean holdsLockOf(Path projectIdentityPath);

        /**
         * @return whether this is the first time that the given key is reported in the phase.
         */
        boolean isFirstReport(String key);

        void recordFinalizedDuringPhase(Object value);

        boolean isFinalizedDuringPhase(Object value);
    }

    private static final class Marker {
        final Phase phase;
        final boolean job;

        Marker(Phase phase, boolean job) {
            this.phase = phase;
            this.job = job;
        }
    }

    private static final class TaskCreation {
        final Path taskIdentityPath;
        final ResourceLock projectLock;
        final String projectDisplayName;

        TaskCreation(Path taskIdentityPath, ResourceLock projectLock, String projectDisplayName) {
            this.taskIdentityPath = taskIdentityPath;
            this.projectLock = projectLock;
            this.projectDisplayName = projectDisplayName;
        }
    }

    private static final ThreadLocal<@Nullable Marker> CURRENT = new ThreadLocal<>();

    // The tasks that the current thread creates while a phase is active, innermost last
    private static final ThreadLocal<@Nullable Deque<TaskCreation>> TASK_CREATIONS = new ThreadLocal<>();

    // Values can be finalized on threads that take no part in the phase, so the phase must be visible to every thread
    private static final List<Phase> ACTIVE_PHASES = new CopyOnWriteArrayList<>();

    private ProjectConfinement() {
    }

    /**
     * The phase that the current thread takes part in, as a job or as the coordinating thread.
     */
    public static @Nullable Phase current() {
        Marker marker = CURRENT.get();
        return marker == null ? null : marker.phase;
    }

    /**
     * Whether the current thread runs a job of a phase.
     */
    public static boolean isInJob() {
        Marker marker = CURRENT.get();
        return marker != null && marker.job;
    }

    public static void runAsJob(Phase phase, Runnable action) {
        run(new Marker(phase, true), action);
    }

    /**
     * Runs the whole phase on the coordinating thread. The phase is active for every thread while the action runs.
     */
    public static void runAsCoordinator(Phase phase, Runnable action) {
        ACTIVE_PHASES.add(phase);
        try {
            run(new Marker(phase, false), action);
        } finally {
            ACTIVE_PHASES.remove(phase);
        }
    }

    private static void run(Marker marker, Runnable action) {
        Marker previous = CURRENT.get();
        CURRENT.set(marker);
        try {
            action.run();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /**
     * Records that the given value was finalized, on any thread. Must be called before the value is visible as finalized.
     */
    public static void recordFinalized(Object value) {
        if (ACTIVE_PHASES.isEmpty()) {
            return;
        }
        for (Phase phase : ACTIVE_PHASES) {
            phase.recordFinalizedDuringPhase(value);
        }
    }

    /**
     * Whether the given value was finalized during an active phase.
     */
    public static boolean isFinalizedDuringActivePhase(Object value) {
        for (Phase phase : ACTIVE_PHASES) {
            if (phase.isFinalizedDuringPhase(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The phase of the current thread, or else an active phase, or {@code null}.
     */
    public static @Nullable Phase activePhase() {
        Phase current = current();
        if (current != null) {
            return current;
        }
        for (Phase phase : ACTIVE_PHASES) {
            return phase;
        }
        return null;
    }

    public static boolean isAnyPhaseActive() {
        return !ACTIVE_PHASES.isEmpty();
    }

    /**
     * Runs the creation of a task while a phase is active: its instantiation and all of its configuration actions.
     * A thread of the phase must keep the given lock of the project of the task until the creation ends.
     */
    public static <T> T runTaskCreation(Path taskIdentityPath, ResourceLock projectLock, String projectDisplayName, Factory<T> creation) {
        Deque<TaskCreation> creations = TASK_CREATIONS.get();
        if (creations == null) {
            creations = new ArrayDeque<>();
            TASK_CREATIONS.set(creations);
        }
        creations.addLast(new TaskCreation(taskIdentityPath, projectLock, projectDisplayName));
        try {
            return creation.create();
        } finally {
            creations.removeLast();
            if (creations.isEmpty()) {
                TASK_CREATIONS.remove();
            }
        }
    }

    public static boolean isCreatingTask(Path taskIdentityPath) {
        Deque<TaskCreation> creations = TASK_CREATIONS.get();
        if (creations != null) {
            for (TaskCreation creation : creations) {
                if (creation.taskIdentityPath.equals(taskIdentityPath)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static @Nullable Path innermostTaskCreation() {
        Deque<TaskCreation> creations = TASK_CREATIONS.get();
        return creations == null ? null : creations.getLast().taskIdentityPath;
    }

    /**
     * Fails when a thread of a phase resolves a configuration while it creates a task. Called where a configuration moves from unresolved to resolved.
     */
    public static void checkResolution(String configurationDisplayName) {
        Deque<TaskCreation> creations = creationsCheckedBy(FAULT_NO_CREATION_RESOLVE_CHECK);
        if (creations != null) {
            throw new IllegalStateException("Cannot resolve " + configurationDisplayName + " while task '" + creations.getLast().taskIdentityPath
                + "' is being created during parallel task graph building. A task configuration action must not resolve dependencies." + SEQUENTIAL_HINT);
        }
    }

    /**
     * Fails when a thread of a phase releases the lock of the project of a task that it creates. Called before any project lock is released.
     */
    public static void checkLockRelease(Iterable<? extends ResourceLock> locks) {
        Deque<TaskCreation> creations = creationsCheckedBy(FAULT_NO_CREATION_LOCK_CHECK);
        if (creations == null) {
            return;
        }
        for (ResourceLock lock : locks) {
            for (TaskCreation creation : creations) {
                if (creation.projectLock.equals(lock)) {
                    throw new IllegalStateException("Cannot release the lock of " + creation.projectDisplayName + " while task '" + creation.taskIdentityPath
                        + "' is being created during parallel task graph building. A task configuration action must not wait for another project." + SEQUENTIAL_HINT);
                }
            }
        }
    }

    /**
     * The task creations of the current thread when it takes part in a phase, unless the given fault switches the check off.
     */
    private static @Nullable Deque<TaskCreation> creationsCheckedBy(String fault) {
        if (ACTIVE_PHASES.isEmpty()) {
            return null;
        }
        Phase phase = current();
        return phase == null || phase.hasFault(fault) ? null : TASK_CREATIONS.get();
    }
}
