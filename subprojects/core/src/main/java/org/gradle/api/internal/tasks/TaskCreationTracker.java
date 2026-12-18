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

import org.gradle.api.internal.project.taskfactory.TaskIdentity;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.internal.Factory;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CountDownLatch;

/**
 * Tracks the tasks of one container that are being created while the parallel task graph phase is active.
 * <p>
 * A task under creation is already in the container, but its configuration actions have not completed.
 * Only the creating thread may see it. Other threads wait until the creation ends.
 */
@NullMarked
public final class TaskCreationTracker {
    private static final Logger LOGGER = Logging.getLogger(TaskCreationTracker.class);

    // The tasks that the current thread is creating, innermost last
    private static final ThreadLocal<@Nullable Deque<Path>> CREATING_ON_CURRENT_THREAD = new ThreadLocal<>();

    private final ConcurrentMap<String, Creation> creations = new ConcurrentHashMap<>();

    /**
     * Whether the given task is being created on the current thread, while the phase is active.
     */
    private static boolean isBeingCreatedOnCurrentThread(Path taskIdentityPath) {
        Deque<Path> creating = CREATING_ON_CURRENT_THREAD.get();
        return creating != null && creating.contains(taskIdentityPath);
    }

    @Nullable
    private static Path innermostCreationOnCurrentThread() {
        Deque<Path> creating = CREATING_ON_CURRENT_THREAD.get();
        return creating == null ? null : creating.peekLast();
    }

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
        if (phase == null || !phase.isProjectOfBuild(task.getProjectIdentity().getBuildTreePath()) || isBeingCreatedOnCurrentThread(taskIdentityPath)) {
            return;
        }
        Path creating = innermostCreationOnCurrentThread();
        String message = "Cannot change the relationships of task " + taskIdentityPath + " with " + change
            + (creating == null ? "" : " while task " + creating + " is being created")
            + " on thread '" + Thread.currentThread().getName() + "' during the parallel task graph phase. "
            + "The result depends on the order in which tasks are realized.";
        if (phase.isStrict()) {
            throw new IllegalStateException(message);
        }
        if (phase.isFirstReport("relationships of " + taskIdentityPath)) {
            LOGGER.warn(message);
        }
    }

    /**
     * Runs the creation of the given task. Other threads that ask for the task while the phase is active wait until it ends.
     */
    <T> T create(String name, Path taskIdentityPath, Factory<T> creation) {
        if (!ProjectConfinement.isAnyPhaseActive()) {
            return creation.create();
        }
        Creation tracked = new Creation(Thread.currentThread(), taskIdentityPath);
        Creation previous = creations.putIfAbsent(name, tracked);
        Deque<Path> creating = CREATING_ON_CURRENT_THREAD.get();
        if (creating == null) {
            creating = new ArrayDeque<>();
            CREATING_ON_CURRENT_THREAD.set(creating);
        }
        creating.addLast(taskIdentityPath);
        try {
            return creation.create();
        } finally {
            creating.removeLast();
            if (creating.isEmpty()) {
                CREATING_ON_CURRENT_THREAD.remove();
            }
            if (previous == null) {
                creations.remove(name, tracked);
            }
            tracked.done.countDown();
        }
    }

    /**
     * Waits until no other thread creates the given task.
     */
    void awaitCreationByOtherThread(String name) {
        Creation creation = creations.get(name);
        if (creation == null || creation.thread == Thread.currentThread()) {
            return;
        }
        awaitCreation(creation);
    }

    /**
     * Waits until no other thread creates a task of this container.
     */
    void awaitAllCreationsByOtherThreads() {
        for (Creation creation : new ArrayList<>(creations.values())) {
            if (creation.thread != Thread.currentThread()) {
                awaitCreation(creation);
            }
        }
    }

    private static void awaitCreation(Creation creation) {
        ProjectConfinement.Phase phase = ProjectConfinement.activePhase();
        if (phase == null || phase.hasFault(ProjectConfinement.FAULT_NO_CREATION_WAIT)) {
            return;
        }
        Thread current = Thread.currentThread();
        ConcurrentMap<Thread, Object> waits = phase.getCreationWaits();
        synchronized (waits) {
            List<String> chain = new ArrayList<>();
            chain.add(describe(creation));
            Creation next = creation;
            while (true) {
                if (next.thread == current) {
                    throw new IllegalStateException("Cyclic task creation across projects: thread '" + current.getName() + "' waits for " + String.join(", which waits for ", chain) + ".");
                }
                Object waitedFor = waits.get(next.thread);
                if (!(waitedFor instanceof Creation)) {
                    break;
                }
                next = (Creation) waitedFor;
                chain.add(describe(next));
            }
            waits.put(current, creation);
        }
        LOGGER.info("Waiting for the creation of task {} by thread '{}'.", creation.taskIdentityPath, creation.thread.getName());
        try {
            phase.blocking(creation::await);
        } finally {
            waits.remove(current);
        }
    }

    private static String describe(Creation creation) {
        return "the creation of task " + creation.taskIdentityPath + " by thread '" + creation.thread.getName() + "'";
    }

    private static final class Creation {
        final Thread thread;
        final Path taskIdentityPath;
        final CountDownLatch done = new CountDownLatch(1);

        Creation(Thread thread, Path taskIdentityPath) {
            this.thread = thread;
            this.taskIdentityPath = taskIdentityPath;
        }

        void await() {
            boolean interrupted = false;
            while (true) {
                try {
                    done.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
