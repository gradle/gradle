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
import spock.util.EmbeddedSpecCompiler

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request

class FixtureSpockExtensionTest extends Specification {
    static final List<String> EVENTS = RecordingFixture.EVENTS

    def setup() {
        EVENTS.clear()
    }

    private static TestExecutionSummary run(String source, ClassLoader parent = null) {
        def compiler = parent == null ? new EmbeddedSpecCompiler() : new EmbeddedSpecCompiler(parent)
        def classes = compiler.compile("""
            import org.gradle.test.fixtures.lifecycle.*
            $source
        """)
        def listener = new SummaryGeneratingListener()
        LauncherFactory.create().execute(request().selectors(classes.collect { selectClass(it) }).build(), listener)
        listener.summary
    }

    def "runs fixtures around each iteration in declaration order"() {
        when:
        def result = run('''
            class Inner extends spock.lang.Specification {
                @Rule RecordingFixture outer = new RecordingFixture("outer")
                @Rule RecordingFixture inner = new RecordingFixture("inner")

                def setup() { FixtureSpockExtensionTest.EVENTS << "setup" }

                def "test #x"() {
                    expect:
                    FixtureSpockExtensionTest.EVENTS << "test"
                    where:
                    x << [1, 2]
                }
            }
        ''')

        then:
        result.totalFailureCount == 0
        EVENTS == [
            "before outer test 1(Inner)", "before inner test 1(Inner)", "setup", "test", "after inner null", "after outer null",
            "before outer test 2(Inner)", "before inner test 2(Inner)", "setup", "test", "after inner null", "after outer null",
        ]
    }

    def "knows the class that declares an inherited feature"() {
        when:
        def result = run('''
            abstract class Base extends spock.lang.Specification {
                def "test"() { expect: true }
            }
            class Inner extends Base {
                @Rule DeclaringClassFixture fixture = new DeclaringClassFixture()
            }
        ''')

        then:
        result.testsSucceededCount == 1
        EVENTS == ["Inner declared in Base"]
    }

    def "reports test failures without passing them to fixtures, like spock-junit4"() {
        when:
        def result = run('''
            class Inner extends spock.lang.Specification {
                @Rule RecordingFixture fixture = new RecordingFixture("f")

                def "test"() {
                    expect:
                    throw new IllegalStateException("boom")
                }
            }
        ''')

        then:
        result.testsFailedCount == 1
        result.failures[0].exception.message == "boom"
        EVENTS == ["before f test(Inner)", "after f null"]
    }

    def "a failing before skips the test and runs after only for started fixtures"() {
        when:
        def result = run('''
            class Inner extends spock.lang.Specification {
                @Rule RecordingFixture first = new RecordingFixture("first")
                @Rule RecordingFixture second = new RecordingFixture("second", true)
                @Rule RecordingFixture third = new RecordingFixture("third")

                def "test"() {
                    expect:
                    FixtureSpockExtensionTest.EVENTS << "test"
                }
            }
        ''')

        then:
        result.testsFailedCount == 1
        EVENTS == ["before first test(Inner)", "before second test(Inner)", "after first second failed"]
    }

    def "an exception in after keeps the earlier failure"() {
        when:
        def result = run('''
            class Inner extends spock.lang.Specification {
                @Rule RecordingFixture outer = new RecordingFixture("outer", false, true)
                @Rule RecordingFixture inner = new RecordingFixture("inner", false, true)

                def "test"() {
                    expect: true
                }
            }
        ''')

        then:
        result.testsFailedCount == 1
        result.failures[0].exception.message == "inner after failed"
        result.failures[0].exception.suppressed*.message == ["outer after failed"]
        EVENTS == ["before outer test(Inner)", "before inner test(Inner)", "after inner null", "after outer inner after failed"]
    }

    def "shared fixtures wrap the whole specification"() {
        when:
        def result = run('''
            class Inner extends spock.lang.Specification {
                @Rule @spock.lang.Shared RecordingFixture shared = new RecordingFixture("shared")

                def "a"() { expect: FixtureSpockExtensionTest.EVENTS << "a" }
                def "b"() { expect: FixtureSpockExtensionTest.EVENTS << "b" }
            }
        ''')

        then:
        result.testsSucceededCount == 2
        EVENTS == ["before shared Inner", "a", "b", "after shared null"]
    }

    def "instantiates null fixture fields and exposes feature annotations"() {
        when:
        def result = run('''
            class Inner extends spock.lang.Specification {
                @Rule RecordingFixture fixture

                @spock.lang.Issue("ISSUE-1")
                def "test"() {
                    expect:
                    fixture != null
                }
            }
        ''')

        then:
        result.testsSucceededCount == 1
        EVENTS == ["before default test(Inner) ISSUE-1", "after default null"]
    }

    def "rejects fixture fields that are no lifecycle fixtures"() {
        when:
        def result = run('''
            class Inner extends spock.lang.Specification {
                @Rule String notAFixture = "x"

                def "test"() { expect: true }
            }
        ''')

        then:
        result.failures[0].exception.message.contains("@Rule field 'notAFixture' does not implement LifecycleFixture")
    }

    def "runs @AfterSetup methods after all setup methods of each iteration"() {
        when:
        def result = run("""
            trait Traited {
                @AfterSetup void fromTrait() { FixtureSpockExtensionTest.EVENTS << "after setup trait" }
            }
            abstract class Base extends spock.lang.Specification {
                def setup() { FixtureSpockExtensionTest.EVENTS << "setup base" }
                @AfterSetup void fromBase() { FixtureSpockExtensionTest.EVENTS << "after setup base" }
            }
            class Inner extends Base implements Traited {
                @Rule RecordingFixture fixture = new RecordingFixture("f")
                def setup() { FixtureSpockExtensionTest.EVENTS << "setup inner" }
                def cleanup() { FixtureSpockExtensionTest.EVENTS << "cleanup" }

                def "test #x"() {
                    expect:
                    FixtureSpockExtensionTest.EVENTS << "test"
                    where:
                    x << [1, 2]
                }
            }
        """)

        then:
        result.totalFailureCount == 0
        EVENTS == (1..2).collectMany { [
            "before f test ${it}(Inner)".toString(), "setup base", "setup inner", "after setup base", "after setup trait", "test", "cleanup", "after f null"
        ] }
    }

    def "runs @AfterSetup methods when no class declares setup"() {
        when:
        def result = run("""
            trait Traited {
                @AfterSetup void fromTrait() { FixtureSpockExtensionTest.EVENTS << "after setup" }
            }
            abstract class Base extends spock.lang.Specification implements Traited {
            }
            class Inner extends Base {
                def "test"() {
                    expect:
                    FixtureSpockExtensionTest.EVENTS << "test"
                }
            }
        """)

        then:
        result.totalFailureCount == 0
        EVENTS == ["after setup", "test"]
    }

    def "reports a failing @AfterSetup method as a test failure"() {
        when:
        def result = run("""
            class Inner extends spock.lang.Specification {
                @AfterSetup void broken() { throw new IllegalStateException("boom") }

                def "test"() {
                    expect:
                    FixtureSpockExtensionTest.EVENTS << "test"
                }
            }
        """)

        then:
        result.testsFailedCount == 1
        result.failures[0].exception.message == "boom"
        EVENTS.empty
    }

    def "rejects JUnit 4 lifecycle annotations"() {
        given:
        def junit4 = new GroovyClassLoader(getClass().classLoader)
        ["Before", "Rule"].each {
            junit4.parseClass("package org.junit; @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) @interface $it {}")
        }

        when:
        def result = run("""
            trait Traited {
                @org.junit.Before void fromTrait() { FixtureSpockExtensionTest.EVENTS << "before" }
            }
            class Inner extends spock.lang.Specification implements Traited {
                def "test"() {
                    expect:
                    FixtureSpockExtensionTest.EVENTS << "test"
                }
            }
        """, junit4)

        then:
        result.failures[0].exception.message.contains("Inner.fromTrait() is annotated with @org.junit.Before, which does not run here")
        EVENTS.empty

        when:
        result = run("""
            abstract class Base extends spock.lang.Specification {
                @org.junit.Rule Object rule = null
            }
            class Inner extends Base {
                def "test"() { expect: true }
            }
        """, junit4)

        then:
        result.failures[0].exception.message.contains("Base.rule is annotated with @org.junit.Rule")
    }
}
