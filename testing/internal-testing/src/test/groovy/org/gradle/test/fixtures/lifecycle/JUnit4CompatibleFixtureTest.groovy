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

package org.gradle.test.fixtures.lifecycle

import org.junit.platform.launcher.core.LauncherFactory
import org.junit.platform.launcher.listeners.SummaryGeneratingListener
import org.junit.platform.launcher.listeners.TestExecutionSummary
import spock.lang.Specification

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request

class JUnit4CompatibleFixtureTest extends Specification {
    static final List<String> EVENTS = RecordingFixture.EVENTS

    def setup() {
        EVENTS.clear()
    }

    private static TestExecutionSummary run(String source) {
        def loader = new GroovyClassLoader(JUnit4CompatibleFixtureTest.classLoader)
        loader.parseClass("""
            import org.gradle.test.fixtures.lifecycle.*
            import org.junit.Rule
            import org.junit.Test
            $source
        """)
        def listener = new SummaryGeneratingListener()
        LauncherFactory.create().execute(request().selectors(selectClass(loader.loadClass("Sample"))).build(), listener)
        listener.summary
    }

    def "runs as a JUnit 4 rule in a JUnit 4 test"() {
        when:
        def result = run('''
            class CompatibleFixture extends RecordingFixture implements JUnit4CompatibleFixture {
                CompatibleFixture(String name) { super(name) }
            }
            class Sample {
                @Rule public CompatibleFixture fixture = new CompatibleFixture("f")

                @spock.lang.Issue("ISSUE-1")
                @Test void test() { throw new IllegalStateException("boom") }
            }
        ''')

        then:
        result.testsFailedCount == 1
        result.failures[0].exception.message == "boom"
        EVENTS == ["before f test(Sample) ISSUE-1", "after f boom"]
    }

    def "reports a TestAbortedException as a skip in a JUnit 4 test"() {
        when:
        def result = run('''
            class AbortingFixture extends RecordingFixture implements JUnit4CompatibleFixture {
                AbortingFixture(String name) { super(name) }

                @Override
                void before(FixtureContext context) {
                    super.before(context)
                    throw new org.opentest4j.TestAbortedException("not here")
                }
            }
            class Sample {
                @Rule public AbortingFixture fixture = new AbortingFixture("f")

                @Test void test() {}
            }
        ''')

        then:
        result.testsFailedCount == 0
        result.testsAbortedCount == 1
        EVENTS == ["before f test(Sample)"]
    }

    def "knows the class that declares an inherited JUnit 4 test"() {
        when:
        def result = run('''
            class Base {
                @Test void test() {}
            }
            class Sample extends Base {
                @Rule public DeclaringClassFixture fixture = new DeclaringClassFixture()
            }
        ''')

        then:
        result.testsSucceededCount == 1
        EVENTS == ["Sample declared in Base"]
    }

    def "runs as a JUnit 4 rule in a Spock specification"() {
        when:
        def result = run('''
            class CompatibleFixture extends RecordingFixture implements JUnit4CompatibleFixture {
                CompatibleFixture(String name) { super(name) }
            }
            class Sample extends spock.lang.Specification {
                @Rule CompatibleFixture fixture = new CompatibleFixture("f")

                def "test"() { expect: true }
            }
        ''')

        then:
        result.totalFailureCount == 0
        EVENTS == ["before f test(Sample)", "after f null"]
    }
}
