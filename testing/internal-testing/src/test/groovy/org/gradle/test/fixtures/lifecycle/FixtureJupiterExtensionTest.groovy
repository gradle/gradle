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

class FixtureJupiterExtensionTest extends Specification {
    static final List<String> EVENTS = RecordingFixture.EVENTS

    def setup() {
        EVENTS.clear()
    }

    private static TestExecutionSummary run(String source) {
        def loader = new GroovyClassLoader(FixtureJupiterExtensionTest.classLoader)
        loader.parseClass("""
            import org.gradle.test.fixtures.lifecycle.*
            import org.junit.jupiter.api.*
            $source
        """)
        def listener = new SummaryGeneratingListener()
        LauncherFactory.create().execute(request().selectors(selectClass(loader.loadClass("Sample"))).build(), listener)
        listener.summary
    }

    def "runs fixtures around each test including its lifecycle methods, superclass fields first"() {
        when:
        def result = run('''
            abstract class Base {
                @Fixture RecordingFixture base = new RecordingFixture("base")
            }
            class Sample extends Base {
                @Fixture RecordingFixture outer = new RecordingFixture("outer")
                @Fixture RecordingFixture inner = new RecordingFixture("inner")

                @BeforeEach void setUp() { RecordingFixture.EVENTS << "setup" }
                @AfterEach void tearDown() { RecordingFixture.EVENTS << "teardown" }

                @Test void test() { RecordingFixture.EVENTS << "test" }
            }
        ''')

        then:
        result.totalFailureCount == 0
        result.testsSucceededCount == 1
        EVENTS == [
            "before base test(Sample)", "before outer test(Sample)", "before inner test(Sample)",
            "setup", "test", "teardown",
            "after inner null", "after outer null", "after base null",
        ]
    }

    def "knows the class that declares an inherited test"() {
        when:
        def result = run('''
            abstract class Base {
                @Test void test() {}
            }
            class Sample extends Base {
                @Fixture DeclaringClassFixture fixture = new DeclaringClassFixture()
            }
        ''')

        then:
        result.testsSucceededCount == 1
        EVENTS == ["Sample declared in Base"]
    }

    def "passes the test failure to after"() {
        when:
        def result = run('''
            class Sample {
                @Fixture RecordingFixture fixture = new RecordingFixture("f")

                @Test void test() { throw new IllegalStateException("boom") }
            }
        ''')

        then:
        result.testsFailedCount == 1
        result.failures[0].exception.message == "boom"
        EVENTS == ["before f test(Sample)", "after f boom"]
    }

    def "an exception in after fails a passing test"() {
        when:
        def result = run('''
            class Sample {
                @Fixture RecordingFixture outer = new RecordingFixture("outer")
                @Fixture RecordingFixture inner = new RecordingFixture("inner", false, true)

                @Test void test() {}
            }
        ''')

        then:
        result.testsFailedCount == 1
        result.failures[0].exception.message == "inner after failed"
        EVENTS == ["before outer test(Sample)", "before inner test(Sample)", "after inner null", "after outer inner after failed"]
    }

    def "a failing before skips the test and runs after only for started fixtures"() {
        when:
        def result = run('''
            class Sample {
                @Fixture RecordingFixture first = new RecordingFixture("first")
                @Fixture RecordingFixture second = new RecordingFixture("second", true)
                @Fixture RecordingFixture third = new RecordingFixture("third")

                @Test void test() { RecordingFixture.EVENTS << "test" }
            }
        ''')

        then:
        result.testsFailedCount == 1
        result.failures[0].exception.message == "second failed"
        EVENTS == ["before first test(Sample)", "before second test(Sample)", "after first second failed"]
    }

    def "static fixtures wrap the test class"() {
        when:
        def result = run('''
            class Sample {
                @Fixture static RecordingFixture shared = new RecordingFixture("shared")

                @Test void a() { RecordingFixture.EVENTS << "test" }
                @Test void b() { RecordingFixture.EVENTS << "test" }
            }
        ''')

        then:
        result.totalFailureCount == 0
        result.testsSucceededCount == 2
        EVENTS == ["before shared Sample", "test", "test", "after shared null"]
    }

    def "exposes test method annotations"() {
        when:
        def result = run('''
            class Sample {
                @Fixture RecordingFixture fixture = new RecordingFixture("f")

                @spock.lang.Issue("ISSUE-1")
                @Test void test() {}
            }
        ''')

        then:
        result.totalFailureCount == 0
        EVENTS == ["before f test(Sample) ISSUE-1", "after f null"]
    }
}
