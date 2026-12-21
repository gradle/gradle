/*
 * Copyright 2013 the original author or authors.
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

package org.gradle.test.fixtures.server

import org.gradle.test.fixtures.ResettableExpectations
import org.gradle.test.fixtures.lifecycle.FixtureContext
import org.gradle.test.fixtures.lifecycle.JUnit4CompatibleFixture
import org.jspecify.annotations.Nullable
import org.slf4j.Logger

/**
 * This test fixture needs to be thread-safe for all operations that are done at execution time:
 *
 * - defining expectations is done serially in 'given', 'when' blocks, so doesn't need to be thread-safe
 * - but handlers, as well as failures, need to be thread-safe
 *
 */
abstract class ServerWithExpectations implements JUnit4CompatibleFixture, ResettableExpectations {

    protected Throwable failure

    @Override
    void resetExpectations() {
        try {
            if (failure != null) {
                throw failure
            }
            for (ServerExpectation e in expectations) {
                e.assertMet()
            }
        } finally {
            failure = null
            expectations.clear()
        }
    }

    @Override
    void before(FixtureContext context) throws Throwable {
        before()
    }

    @Override
    void after(FixtureContext context, @Nullable Throwable failure) throws Throwable {
        try {
            after()
        } catch (Throwable t) {
            if (failure == null) {
                throw t
            }
            failure.addSuppressed(t)
        }
    }

    protected void before() throws Throwable {
    }

    protected void after() {
        stop()
        resetExpectations()
    }

    protected synchronized void onFailure(Throwable failure) {
        logger.error(failure.message)
        if (this.failure == null) {
            this.failure = failure
        }
    }

    abstract protected List<? extends ServerExpectation> getExpectations()

    abstract protected void stop()

    abstract protected Logger getLogger()
}
