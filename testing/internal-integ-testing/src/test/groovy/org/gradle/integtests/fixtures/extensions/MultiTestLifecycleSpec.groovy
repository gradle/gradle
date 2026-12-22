/*
 * Copyright 2021 the original author or authors.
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

package org.gradle.integtests.fixtures.extensions

import org.gradle.integtests.fixtures.RequiredFeature
import org.gradle.test.fixtures.lifecycle.Fixture
import org.gradle.test.fixtures.lifecycle.FixtureContext
import org.gradle.test.fixtures.lifecycle.JUnit4CompatibleFixture
import org.opentest4j.TestAbortedException
import spock.lang.Shared
import spock.lang.Specification

@FluidDependenciesResolveTest
class MultiTestLifecycleSpec extends Specification {

    @Shared
    private final Lifecycle lifecycle = new Lifecycle()

    @Fixture
    public final SampleRule rule = new SampleRule(lifecycle)

    def setupSpec() {
        lifecycle.pushEvent("setup spec")
    }

    def cleanupSpec() {
        lifecycle.assertEvents([
            "setup spec",
            "rule before", "setup", "simple test: isFluid: false", "cleanup", "rule after",
            "rule before", "setup", "simple test: isFluid: true", "cleanup", "rule after",
            "rule before", "setup", "unrolled test: 1: isFluid: false", "cleanup", "rule after",
            "rule before", "setup", "unrolled test: 1: isFluid: true", "cleanup", "rule after",
            "rule before", "setup", "unrolled test: 2: isFluid: false", "cleanup", "rule after",
            "rule before", "setup", "unrolled test: 2: isFluid: true", "cleanup", "rule after",
            "rule before", "setup", "unrolled test: 3: isFluid: false", "cleanup", "rule after",
            "rule before", "setup", "unrolled test: 3: isFluid: true", "cleanup", "rule after",
            "rule before", "setup", "unrolled test with required: 1: isFluid: true", "cleanup", "rule after",
            "rule before", "setup", "unrolled test with required: 2: isFluid: true", "cleanup", "rule after",
            "rule before", "setup", "unrolled test with required: 3: isFluid: true", "cleanup", "rule after",
            "rule before", "setup", "skipped test: isFluid: false", "cleanup", "rule after",
            "rule before", "setup", "skipped test: isFluid: true", "cleanup", "rule after"
        ])
    }

    def setup() {
        lifecycle.pushEvent("setup")
    }

    def cleanup() {
        lifecycle.pushEvent("cleanup")
    }

    def simple() {
        lifecycle.pushEvent("simple test: isFluid: ${FluidDependenciesResolveInterceptor.isFluid()}")
        expect:
        true
    }

    def "unrolled foo: #foo"() {
        lifecycle.pushEvent("unrolled test: $foo: isFluid: ${FluidDependenciesResolveInterceptor.isFluid()}")
        expect:
        true

        where:
        foo << [1, 2, 3]
    }

    @RequiredFeature(feature = FluidDependenciesResolveInterceptor.ASSUME_FLUID_DEPENDENCIES, value = "true")
    def "unrolled foo with required: #foo"() {
        lifecycle.pushEvent("unrolled test with required: $foo: isFluid: ${FluidDependenciesResolveInterceptor.isFluid()}")
        expect:
        true

        where:
        foo << [1, 2, 3]
    }

    def "skipped test"() {
        lifecycle.pushEvent("skipped test: isFluid: ${FluidDependenciesResolveInterceptor.isFluid()}")
        throw new TestAbortedException("can skip test")

        expect:
        false
    }

    static class SampleRule implements JUnit4CompatibleFixture {
        private final Lifecycle lifecycle

        // We add a constructor parameter here, so this class can't be instantiated by the default constructor.
        // This way we can test if the class has been initialized correctly by Spock.
        SampleRule(Lifecycle lifecycle) {
            this.lifecycle = lifecycle
        }

        @Override
        void before(FixtureContext context) throws Throwable {
            before()
        }

        protected void before() throws Throwable {
            lifecycle.pushEvent("rule before")
        }

        @Override
        void after(FixtureContext context, Throwable failure) {
            try {
                after()
            } catch (RuntimeException | Error e) {
                if (failure == null) {
                    throw e
                }
                failure.addSuppressed(e)
            }
        }

        protected void after() {
            lifecycle.pushEvent("rule after")
        }
    }
}

class Lifecycle {
    private final List<String> events = new ArrayList<>()

    void pushEvent(String event) {
        println(event)
        events.add(event)
    }

    void assertEvents(List<String> expectedEvents) {
        assert expectedEvents == events
    }
}

