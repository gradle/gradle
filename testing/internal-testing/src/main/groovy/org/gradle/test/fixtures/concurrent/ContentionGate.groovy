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

package org.gradle.test.fixtures.concurrent

import java.lang.management.ManagementFactory
import java.lang.management.ThreadInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Makes concurrent callers overlap in a guarded section, to test memoization or mutual exclusion.
 * <p>
 * A test that starts two callers and checks that a section ran once also passes when the callers
 * do not overlap. With this fixture, such a test fails instead. The first caller is held inside
 * the section until another caller waits for a lock that the first caller holds, or enters the
 * section too.
 * <p>
 * Use it in a {@link ConcurrentSpec}, with a new instance for each test:
 *
 * <pre>
 * def gate = new ContentionGate()
 * loader.load() >> { gate.hold { "value" } }
 *
 * contend(gate) { cache.get() }
 *
 * gate.entries == 1
 * </pre>
 * <p>
 * In a mutual-exclusion test, call {@code hold} only from the section of the first caller,
 * because a second entry counts as contention even without a lock. Start the other caller only
 * after the first one has entered {@code hold}, for example by waiting for an instant marked just
 * before it. Otherwise the other caller can finish first, and a correct test fails. When the
 * callers run different sections, start them in an {@code async} block and call
 * {@code awaitContention()} last in it.
 * <p>
 * Only waits for a lock with an owner are detected: the monitor of {@code synchronized} code, or an
 * exclusive {@code java.util.concurrent} lock such as {@code ReentrantLock}.
 * <p>
 * Code that stores its result after it releases the lock fails such a test only rarely.
 */
class ContentionGate {

    private static final long POLL_MILLIS = 20

    private final long timeoutSeconds
    private final CountDownLatch released = new CountDownLatch(1)
    private final AtomicInteger entryCount = new AtomicInteger()
    private volatile Thread holder

    /**
     * Creates a gate that waits up to the given number of seconds for contention.
     * <p>
     * The default is half of {@link ConcurrentSpec#ASYNC_TIMEOUT_SECONDS}. With a timeout of
     * {@code ASYNC_TIMEOUT_SECONDS - 1} or more, or a shorter {@code async} timeout, a failing test
     * ends in a timeout of {@code async} instead of the message of the gate.
     */
    ContentionGate(long timeoutSeconds = ConcurrentSpec.ASYNC_TIMEOUT_SECONDS.intdiv(2)) {
        this.timeoutSeconds = timeoutSeconds
    }

    /**
     * Runs the section, holding the first caller at its start until another caller contends;
     * later callers are not held.
     * <p>
     * Call it from inside the guarded code, on the caller's thread, for example from a Spock stub
     * response, which runs outside Spock's own lock.
     */
    def <T> T hold(Closure<T> section) {
        if (entryCount.incrementAndGet() == 1) {
            holder = Thread.currentThread()
            // Held longer than `awaitContention` waits, so that a missing contender is reported
            // there, and shorter than `async` waits, so that a missing call is reported here
            if (!released.await(timeoutSeconds + 1, TimeUnit.SECONDS)) {
                throw new AssertionError("The first thread was never released, call awaitContention() last in async {}")
            }
        }
        return section.call()
    }

    /**
     * Number of times the section was entered.
     */
    int getEntries() {
        entryCount.get()
    }

    /**
     * Waits until another caller waits for a lock that the first caller holds, or enters as well,
     * then releases the first caller.
     */
    void awaitContention() {
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
            while (!contended()) {
                if (System.nanoTime() - deadline >= 0) {
                    throw new AssertionError(holder == null ? "No thread entered the section" : "No thread contended with the first one")
                }
                Thread.sleep(POLL_MILLIS)
            }
        } finally {
            released.countDown()
        }
    }

    private boolean contended() {
        def first = holder
        first != null && (entryCount.get() > 1 || anotherThreadWaitsForLockOf(first))
    }

    private static boolean anotherThreadWaitsForLockOf(Thread owner) {
        def threads = ManagementFactory.threadMXBean
        // Dead threads are reported as null
        (threads.getThreadInfo(threads.allThreadIds) as List<ThreadInfo>).any { ThreadInfo info ->
            info != null && info.threadId != owner.id && info.lockOwnerId == owner.id
        }
    }
}
