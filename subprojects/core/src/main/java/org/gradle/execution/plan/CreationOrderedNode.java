/*
 * Copyright 2022 the original author or authors.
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

package org.gradle.execution.plan;

import org.gradle.internal.work.ProjectConfinement;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Base class for nodes that are ordered based on their order of creation.
 * <p>
 * A node created while the parallel task graph phase is active gets its order later, from the link step,
 * because jobs create nodes concurrently.
 */
abstract public class CreationOrderedNode extends Node {

    private static final AtomicInteger ORDER_COUNTER = new AtomicInteger();
    private static final AtomicInteger LATE_ORDERS = new AtomicInteger();

    // 0 when not assigned yet
    private volatile int order;

    protected CreationOrderedNode() {
        if (!ProjectConfinement.isAnyParallelPhaseActive()) {
            order = ORDER_COUNTER.incrementAndGet();
        }
    }

    public final int getOrder() {
        if (order == 0) {
            LATE_ORDERS.incrementAndGet();
            assignCreationOrder();
        }
        return order;
    }

    /**
     * Assigns the next order to this node, if it has none.
     */
    public synchronized void assignCreationOrder() {
        if (order == 0) {
            order = ORDER_COUNTER.incrementAndGet();
        }
    }

    /**
     * The number of orders that were assigned when they were read, instead of by the link step.
     */
    static int getLateOrderCount() {
        return LATE_ORDERS.get();
    }
}
