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

package org.gradle.internal.model;

import org.gradle.internal.DisplayName;
import org.gradle.internal.Factory;
import org.gradle.internal.work.ProjectConfinement;
import org.gradle.internal.work.Synchronizer;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Fails instead of waiting when a job of the parallel task graph phase asks for a synchronizer that the coordinating thread holds.
 * The coordinating thread waits for the job, so the job would wait forever.
 * <p>
 * Also fails when the job runs on the coordinating thread itself, where the synchronizer would be re-entered,
 * so that the outcome does not depend on the thread that runs the job.
 */
@NullMarked
class ConfinementAwareSynchronizer implements Synchronizer {
    private final DisplayName displayName;
    private final Synchronizer delegate;
    // The thread that holds the synchronizer outside of a job. A job never holds it after it completes, so it is not tracked
    private volatile @Nullable Thread owner;

    ConfinementAwareSynchronizer(DisplayName displayName, Synchronizer delegate) {
        this.displayName = displayName;
        this.delegate = delegate;
    }

    @Override
    public void withLock(Runnable action) {
        withLock(() -> {
            action.run();
            return null;
        });
    }

    @Override
    public <T extends @Nullable Object> T withLock(Factory<T> action) {
        ProjectConfinement.Phase phase = ProjectConfinement.isInJob() ? ProjectConfinement.current() : null;
        if (phase == null) {
            return delegate.withLock(() -> {
                Thread previous = owner;
                owner = Thread.currentThread();
                try {
                    return action.create();
                } finally {
                    owner = previous;
                }
            });
        }
        Thread coordinatingThread = phase.getCoordinatingThread();
        if (owner == coordinatingThread) {
            throw new IllegalStateException(String.format(
                "Cannot access the %s on thread '%s' while resolving the task graph relationships of a single project, as it is held by thread '%s', which waits for the current thread.",
                displayName.getDisplayName(), Thread.currentThread().getName(), coordinatingThread.getName()
            ));
        }
        return delegate.withLock(action);
    }
}
