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

import org.gradle.test.fixtures.ConcurrentTestUtil

import java.util.concurrent.locks.Lock
import java.util.concurrent.locks.ReentrantLock

class ContentionGateTest extends ConcurrentSpec {

    def gate = new ContentionGate()

    def "releases the first caller when another one waits for its monitor"() {
        def memo = new SynchronizedMemo(gate)
        def results = [].asSynchronized()

        when:
        this.async {
            start { results << memo.get() }
            start { results << memo.get() }
            gate.awaitContention()
        }

        then:
        gate.entries == 1
        results == ["value", "value"]
    }

    def "releases the first caller when another one waits for its java.util.concurrent lock"() {
        def memo = new ReentrantLockMemo(gate)
        def results = [].asSynchronized()

        when:
        this.async {
            start { results << memo.get() }
            start { results << memo.get() }
            gate.awaitContention()
        }

        then:
        gate.entries == 1
        results == ["value", "value"]
    }

    def "releases the first caller when another one enters as well"() {
        def memo = new UnguardedMemo(gate)

        when:
        this.async {
            start { memo.get() }
            start { memo.get() }
            gate.awaitContention()
        }

        then:
        gate.entries == 2
    }

    def "releases the first caller among more than two"() {
        def memo = new SynchronizedMemo(gate)
        def results = [].asSynchronized()

        when:
        this.async {
            start { results << memo.get() }
            start { results << memo.get() }
            start { results << memo.get() }
            gate.awaitContention()
        }

        then:
        gate.entries == 1
        results == ["value", "value", "value"]
    }

    def "fails and releases the first caller when no other one contends"() {
        def impatientGate = new ContentionGate(1)
        def memo = new SynchronizedMemo(impatientGate)

        when:
        this.async {
            start { memo.get() }
            // Wait for entry first, so that thread startup is not counted in the 1 s timeout
            ConcurrentTestUtil.poll { assert impatientGate.entries == 1 }
            impatientGate.awaitContention()
        }

        then:
        def e = thrown(AssertionError)
        e.message == "No thread contended with the first one"
        memo.computed == "value"
    }

    def "fails when no caller enters"() {
        def impatientGate = new ContentionGate(1)

        when:
        this.async {
            impatientGate.awaitContention()
        }

        then:
        def e = thrown(AssertionError)
        e.message == "No thread entered the section"
    }

    def "fails the first caller when it is never released"() {
        def impatientGate = new ContentionGate(1)

        when:
        this.async {
            start { impatientGate.hold {} }
        }

        then:
        def e = thrown(AssertionError)
        e.message == "The first thread was never released, call awaitContention() last in async {}"
    }

    /**
     * Computes a value once through the gate, guarded by its own monitor.
     */
    private static class SynchronizedMemo {

        private final ContentionGate gate
        private String value

        SynchronizedMemo(ContentionGate gate) {
            this.gate = gate
        }

        synchronized String get() {
            if (value == null) {
                value = gate.hold { "value" }
            }
            return value
        }

        /**
         * The value computed so far, without computing it.
         */
        synchronized String getComputed() {
            return value
        }
    }

    /**
     * Computes a value once through the gate, guarded by a {@code ReentrantLock}.
     */
    private static class ReentrantLockMemo {

        private final ContentionGate gate
        private final Lock lock = new ReentrantLock()
        private String value

        ReentrantLockMemo(ContentionGate gate) {
            this.gate = gate
        }

        String get() {
            lock.lock()
            try {
                if (value == null) {
                    value = gate.hold { "value" }
                }
                return value
            } finally {
                lock.unlock()
            }
        }
    }

    /**
     * Computes a value through the gate without any guard, so callers can compute it twice.
     */
    private static class UnguardedMemo {

        private final ContentionGate gate
        private volatile String value

        UnguardedMemo(ContentionGate gate) {
            this.gate = gate
        }

        String get() {
            if (value == null) {
                value = gate.hold { "value" }
            }
            return value
        }
    }
}
