/*
 * Copyright 2012 the original author or authors.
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

import spock.lang.Specification
import spock.lang.Timeout

import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * A specification that uses multiple test threads. Provides an {@link Executor} and {@link org.gradle.internal.concurrent.ExecutorFactory} implementation.
 *
 * <p>This class maintains a set of <em>instants</em> reached by the test. An instant records the point in time that a test thread reached a certain point of its execution.
 * Once the test threads have completed, you can make assertions about the ordering of the various instants relative to each other. You can also block until a given
 * instant has been reached.
 *
 * <p>The main test thread cannot define instants, except within an {@link #async} block.
 *
 * <p>To make threads overlap, for example in a test of memoization or locking, use a {@link ContentionGate} rather than sleeps.
 * For two identical callers, use {@link #contend}.
 *
 * <p>NOTE: Each call to a Spock mock object is matched under a lock that the mock shares across threads, and its response runs outside of that lock.
 * Writes made before calls to the same mock are therefore visible across threads, so a missing {@code volatile} can go unnoticed, but the responses still run in parallel.
 */
@Timeout(60)
class ConcurrentSpec extends Specification {
    final TestLogger logger = new TestLogger()

    /**
     * An object that allows instants to be defined and queried.
     *
     * @see NamedInstant
     */
    final Instants instant = new Instants(logger)

    /**
     * An object that allows operations to be defined and queried.
     *
     * @see NamedOperation
     */
    final Operations operation = new Operations(instant, instant)

    /**
     * An object that allows control over the current thread.
     */
    final TestThread thread = new TestThread(instant)

    final BlockTarget waitFor = new BlockTarget(instant)

    public final TestExecutor executor = new TestExecutor(logger)
    public final TestExecutorFactory executorFactory = new TestExecutorFactory(executor)

    def setup() {
        instant.mainThread(Thread.currentThread())
    }

    def cleanup() {
        try {
            executor.stop(new Date(System.currentTimeMillis() + 5000))
        } finally {
            instant.mainThread(null)
        }
    }

    /**
     * Default number of seconds that {@link #async} waits for its test threads to complete.
     */
    static final long ASYNC_TIMEOUT_SECONDS = 20

    /**
     * Executes the given action and then blocks until all test threads have completed. The action may define instants for later querying outside the block.
     *
     * <p>Invoke as {@code this.async { ... }} so Groovy 6+ parses it as a method call rather than an {@code async} closure expression.
     */
    void async(long timeoutInSeconds = ASYNC_TIMEOUT_SECONDS, Runnable action) {
        Date timeout = new Date(System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(timeoutInSeconds))
        executor.start()
        try {
            executor.execute(action)
        } finally {
            executor.stop(timeout)
        }
    }

    /**
     * Starts a test thread that will run the given action. The action may define instants for later querying.
     */
    void start(Runnable action) {
        executor.execute(action)
    }

    /**
     * Runs the action in two test threads that contend at the gate, and waits for both.
     */
    void contend(ContentionGate gate, Runnable action) {
        this.async {
            2.times { start(action) }
            gate.awaitContention()
        }
    }

    /**
     * Returns a range that contains the given milliseconds +/- some error margin
     */
    Range approx(long millis) {
        return new Range(millis)
    }
}
