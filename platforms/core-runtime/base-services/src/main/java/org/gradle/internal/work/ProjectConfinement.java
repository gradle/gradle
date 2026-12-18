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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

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

    /**
     * The parallel task graph phase.
     */
    public interface Phase {
        /**
         * The thread that started the phase. It holds the locks and synchronizers it took before the phase, and waits for the jobs.
         */
        Thread getCoordinatingThread();

        /**
         * Whether a guard of the planner fails the build. Otherwise, it is logged once. Rule violations of the build ignore it, see {@link #violation}.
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

        /**
         * The stamp of the start of the phase, see {@link ProjectConfinement#startStamp()}.
         */
        long getStartStamp();

        /**
         * Fails the build or records the violation of a rule by code of the build. The message must be the same in every run.
         */
        void violation(String rule, String message);

        /**
         * Whether the phase only reports rule violations around the sequential planner. Nothing of the parallel planner applies then.
         */
        default boolean isReportOnly() {
            return false;
        }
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

    // The object whose own configuration actions run on the current thread while a phase is active, innermost only
    private static final ThreadLocal<@Nullable Object> SELF_CONFIGURATION = new ThreadLocal<>();
    private static final Object NOT_TRACKED = new Object();

    // The tasks that the current thread creates while a phase is active, innermost last
    private static final ThreadLocal<@Nullable Deque<TaskCreation>> TASK_CREATIONS = new ThreadLocal<>();

    // Only a fast path: no check finds its phase through it
    private static final AtomicInteger ACTIVE_PHASES = new AtomicInteger();
    private static final AtomicInteger ACTIVE_PARALLEL_PHASES = new AtomicInteger();

    // Values can be finalized on threads that take no part in the phase, so they are stamped, and the phase compares the stamp with its start
    private static final AtomicLong STAMPS = new AtomicLong();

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
     * Runs the whole phase on the coordinating thread.
     */
    public static void runAsCoordinator(Phase phase, Runnable action) {
        AtomicInteger parallelPhases = phase.isReportOnly() ? new AtomicInteger() : ACTIVE_PARALLEL_PHASES;
        ACTIVE_PHASES.incrementAndGet();
        parallelPhases.incrementAndGet();
        try {
            run(new Marker(phase, false), action);
        } finally {
            parallelPhases.decrementAndGet();
            ACTIVE_PHASES.decrementAndGet();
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
     * The stamp of a value that is finalized now, on any thread. 0 when no phase is active.
     */
    public static long finalizationStamp() {
        return isAnyPhaseActive() ? STAMPS.incrementAndGet() : 0;
    }

    /**
     * Whether a value with the given finalization stamp was finalized after the phase of the current thread, or a phase that encloses it, started.
     */
    public static boolean isStampedDuringCurrentPhase(long finalizationStamp) {
        Phase phase = current();
        return phase != null && !phase.isReportOnly() && finalizationStamp > phase.getStartStamp();
    }

    /**
     * The start stamp for a phase that starts on the current thread. A phase nested in another one takes the stamp of the outer phase.
     */
    public static long startStamp() {
        Phase outer = current();
        return outer == null ? STAMPS.incrementAndGet() : outer.getStartStamp();
    }

    public static boolean isAnyPhaseActive() {
        return ACTIVE_PHASES.get() > 0;
    }

    public static boolean isAnyParallelPhaseActive() {
        return ACTIVE_PARALLEL_PHASES.get() > 0;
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

    /**
     * Marks the start of actions of an object that configure the object itself on the current thread,
     * such as the configuration actions of a lazily created domain object.
     *
     * @return the value to pass to {@link #exitSelfConfiguration}
     */
    public static @Nullable Object enterSelfConfiguration(Object object) {
        if (!isAnyPhaseActive()) {
            return NOT_TRACKED;
        }
        Object previous = SELF_CONFIGURATION.get();
        SELF_CONFIGURATION.set(object);
        return previous;
    }

    public static void exitSelfConfiguration(@Nullable Object previous) {
        if (previous == null) {
            SELF_CONFIGURATION.remove();
        } else if (previous != NOT_TRACKED) {
            SELF_CONFIGURATION.set(previous);
        }
    }

    public static boolean isConfiguringItself(Object object) {
        return SELF_CONFIGURATION.get() == object;
    }

    private static boolean isCreatingTask(Path taskIdentityPath) {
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

    private static @Nullable Path innermostTaskCreation() {
        Deque<TaskCreation> creations = TASK_CREATIONS.get();
        return creations == null ? null : creations.getLast().taskIdentityPath;
    }

    /**
     * Reports a change to a task by a thread of a phase, unless the task is being created on that thread.
     */
    public static void checkTaskChange(Path projectIdentityPath, Path taskIdentityPath, String change) {
        Phase phase = phaseForRules();
        if (phase == null || !phase.isProjectOfBuild(projectIdentityPath) || isCreatingTask(taskIdentityPath)) {
            return;
        }
        Path creating = innermostTaskCreation();
        phase.violation("task-change", "Cannot change task " + taskIdentityPath + " with " + change + (creating == null
            ? " during parallel task graph building. Code that runs while the task graph is built must not change tasks."
            : " while task " + creating + " is being created during parallel task graph building. A task configuration action must change only its own task."));
    }

    /**
     * Reports a change to a configuration by a thread of a phase. The caller exempts the changes that a configuration makes to itself before it is resolved.
     */
    public static void checkConfigurationChange(String mutationType, String configurationDisplayName) {
        Phase phase = phaseForRules();
        if (phase == null) {
            return;
        }
        Path creating = innermostTaskCreation();
        phase.violation("configuration-change", "Cannot change the " + mutationType + " of " + configurationDisplayName + " while the task graph is built"
            + (creating == null ? "" : " and task " + creating + " is being created") + ". Code that runs while the task graph is built must not change configurations.");
    }

    /**
     * Reports the registration of a listener of the build by a thread of a phase. The order of such listeners depends on timing.
     */
    public static void checkListenerRegistration(String method) {
        Phase phase = phaseForRules();
        if (phase != null) {
            phase.violation("listener-registration", "Cannot register a listener with " + method + " while the task graph is built. Register it when the project is configured.");
        }
    }

    /**
     * Reports when a thread of a phase resolves a configuration while it creates a task. Called where a configuration moves from unresolved to resolved.
     */
    public static void checkResolution(String configurationDisplayName) {
        Phase phase = phaseCheckedBy(FAULT_NO_CREATION_RESOLVE_CHECK);
        Deque<TaskCreation> creations = TASK_CREATIONS.get();
        if (phase != null && creations != null) {
            phase.violation("resolve-in-creation", "Cannot resolve " + configurationDisplayName + " while task '" + creations.getLast().taskIdentityPath
                + "' is being created during parallel task graph building. A task configuration action must not resolve dependencies.");
        }
    }

    /**
     * Reports when a thread of a phase releases the lock of the project of a task that it creates. Called before any project lock is released.
     */
    public static void checkLockRelease(Iterable<? extends ResourceLock> locks) {
        Phase phase = phaseCheckedBy(FAULT_NO_CREATION_LOCK_CHECK);
        Deque<TaskCreation> creations = TASK_CREATIONS.get();
        if (phase == null || creations == null) {
            return;
        }
        for (ResourceLock lock : locks) {
            for (TaskCreation creation : creations) {
                if (creation.projectLock.equals(lock)) {
                    phase.violation("lock-release-in-creation", "Cannot release the lock of " + creation.projectDisplayName + " while task '" + creation.taskIdentityPath
                        + "' is being created during parallel task graph building. A task configuration action must not wait for another project.");
                    return;
                }
            }
        }
    }

    private static @Nullable Phase phaseForRules() {
        return isAnyPhaseActive() ? current() : null;
    }

    private static @Nullable Phase phaseCheckedBy(String fault) {
        Phase phase = phaseForRules();
        return phase == null || phase.hasFault(fault) ? null : phase;
    }
}
