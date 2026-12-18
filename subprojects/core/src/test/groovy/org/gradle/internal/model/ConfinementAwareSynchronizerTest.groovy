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

package org.gradle.internal.model

import org.gradle.internal.Describables
import org.gradle.internal.Factory
import org.gradle.internal.work.ProjectConfinement
import org.gradle.internal.work.Synchronizer
import org.gradle.util.Path
import spock.lang.Specification

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.concurrent.Executors

class ConfinementAwareSynchronizerTest extends Specification {
    def delegate = new Synchronizer() {
        @Override
        void withLock(Runnable action) {
            action.run()
        }

        @Override
        <T> T withLock(Factory<T> action) {
            return action.create()
        }
    }
    def synchronizer = new ConfinementAwareSynchronizer(Describables.of("state of something"), delegate)
    def coordinator = Thread.currentThread()
    def job = new ProjectConfinement.Phase() {
        Thread getCoordinatingThread() { coordinator }

        boolean isStrict() { true }

        boolean hasFault(String fault) { false }

        boolean isProjectOfBuild(Path path) { true }

        boolean runWithLockOf(Path path, Runnable action) { false }

        boolean holdsLockOf(Path path) { true }

        boolean isFirstReport(String key) { true }

        void blocking(Runnable action) { action.run() }

        ConcurrentMap<Thread, Object> getCreationWaits() { new ConcurrentHashMap<Thread, Object>() }

        void recordFinalizedDuringPhase(Object value) {}

        boolean isFinalizedDuringPhase(Object value) { false }
    }

    def "fails when a job on the coordinating thread enters a synchronizer that the coordinating thread holds"() {
        when:
        synchronizer.withLock {
            ProjectConfinement.runAsJob(job) {
                synchronizer.withLock {}
            }
        }

        then:
        def e = thrown(IllegalStateException)
        e.message.startsWith("Cannot access the state of something on thread '${coordinator.name}'")
        ProjectConfinement.current() == null
    }

    def "fails when a job on another thread enters a synchronizer that the coordinating thread holds"() {
        def executor = Executors.newSingleThreadExecutor()

        when:
        synchronizer.withLock {
            executor.submit {
                ProjectConfinement.runAsJob(job) {
                    synchronizer.withLock {}
                }
            }.get()
        }

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause instanceof IllegalStateException

        cleanup:
        executor.shutdownNow()
    }

    def "a job can enter a synchronizer that the coordinating thread does not hold"() {
        def entered = false

        when:
        ProjectConfinement.runAsJob(job) {
            synchronizer.withLock { entered = true }
        }

        then:
        entered
    }

    def "the coordinating thread can enter a synchronizer again during the phase"() {
        def entered = false

        when:
        ProjectConfinement.runAsCoordinator(job) {
            synchronizer.withLock {
                synchronizer.withLock { entered = true }
            }
        }

        then:
        entered
        ProjectConfinement.current() == null
        !ProjectConfinement.isAnyPhaseActive()
    }

    def "a thread outside of a job can enter a synchronizer again"() {
        def entered = false

        when:
        synchronizer.withLock {
            synchronizer.withLock { entered = true }
        }

        then:
        entered
    }
}
