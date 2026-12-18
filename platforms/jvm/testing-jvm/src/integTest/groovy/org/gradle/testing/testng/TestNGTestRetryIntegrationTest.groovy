/*
 * Copyright 2010 the original author or authors.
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

package org.gradle.testing.testng

import org.gradle.testing.fixture.TestNGCoverage
import spock.lang.Issue

class TestNGTestRetryIntegrationTest extends AbstractTestNGTestRetryIntegrationTest {

    def setup() {
        buildFile << """
            dependencies {
                testImplementation("org.testng:testng:${TestNGCoverage.NEWEST}")
            }
            test.useTestNG()
        """
    }

    def "handles failure in @#lifecycle method"() {
        given:
        lifecycleTests(lifecycle, 2)

        when:
        succeeds("test")

        then:
        attempts("lifecycle") == 2

        where:
        lifecycle << LIFECYCLES
    }

    def "stops retrying when @#lifecycle method keeps failing"() {
        given:
        lifecycleTests(lifecycle, NEVER_PASSES)

        when:
        fails("test")

        then:
        attempts("lifecycle") == 2
        // tests are not executed when a method that runs before them fails
        attempts("successTest") == (lifecycle.startsWith("Before") ? 0 : 2)

        where:
        lifecycle << LIFECYCLES
    }

    def "retries all invocations of a parameterized test in a super class"() {
        given:
        parameterizedTestsInSuperClass()

        when:
        fails("test")

        then: "the failed invocation cannot be selected on its own"
        attempts("parameter-0") == 2
        attempts("parameter-1") == 2
    }

    def "retries a failing test inherited from a super class"() {
        given:
        inheritedTests()

        when:
        succeeds("test")

        then:
        attempts("parent") == 2
        attempts("inherited") == 1
    }

    def "retries the whole class when a failing test depends on other tests with dependsOnMethods"() {
        given:
        dependentTests()

        when:
        succeeds("test")

        then: "TestNG does not run a test without the tests that it depends on"
        attempts("parentTest") == 2
        attempts("childTest") == 2
        // skipped in the first round because childTest failed
        attempts("grandChildTest") == 1
    }

    def "retries the whole class when a failing test depends on other tests with dependsOnGroups"() {
        given:
        groupDependentTests()

        when:
        succeeds("test")

        then:
        attempts("parentTest") == 2
        attempts("childTest") == 2
        // skipped in the first round because childTest failed
        attempts("grandChildTest") == 1
        // part of the class that runs again
        attempts("otherTest") == 2
    }

    def "retries all invocations of a parameterized test"() {
        given:
        parameterizedTests()

        when:
        fails("test")

        then: "the failed invocation cannot be selected on its own"
        attempts("parameter-0") == 2
        attempts("parameter-1") == 2
    }

    @Issue("https://github.com/gradle/test-retry-gradle-plugin/issues/66")
    def "retries parameterized tests whose parameters have a toString() that returns #description"() {
        given:
        parameterizedTestsWithToString(representation)

        when:
        fails("test")

        then:
        attempts("parameter-0") == 2
        attempts("parameter-1") == 2

        where:
        description           | representation
        "an empty string"     | '""'
        "null"                | 'null'
        "the object identity" | 'super.toString()'
    }

    def "test that is skipped after failure is considered to be still failing"() {
        given:
        skippedOnRetryTests()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("skippedOnRetry") == 2
    }

    def "retries the whole class when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            test.retry.classRetry.includeClasses.add('*FlakyTests')
        """
        flakyTests()

        when:
        succeeds("test")

        then:
        attempts("a") == 2
        attempts("b") == 2
    }

    def "retries the whole class when it matches the class retry criteria by annotation"() {
        given:
        buildFile << """
            test.retry.classRetry.includeAnnotationClasses.add('*ClassRetry')
        """
        classRetryAnnotation()
        flakyTests("@ClassRetry")

        when:
        succeeds("test")

        then:
        attempts("a") == 2
        attempts("b") == 2
    }

    def "uses configured test listeners when retrying"() {
        given:
        buildFile << """
            test.useTestNG {
                listeners << "acme.RecordingTestListener"
            }
        """
        file("src/test/java/acme/SomeTests.java") << """
            package acme;

            public class SomeTests {
                @org.testng.annotations.Test
                public void someTest() {
                    Attempts.failUntil("someTest", 2);
                }
            }
        """
        file("src/test/java/acme/RecordingTestListener.java") << """
            package acme;

            public class RecordingTestListener extends org.testng.TestListenerAdapter {
                @Override
                public void onTestStart(org.testng.ITestResult result) {
                    Attempts.record("listener");
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("someTest") == 2
        attempts("listener") == 2
    }

    def "does not retry flaky static initializers"() {
        given:
        file("src/test/java/acme/SomeTests.java") << """
            package acme;

            public class SomeTests {
                static {
                    Attempts.failUntil("initializer", 2);
                }

                @org.testng.annotations.Test
                public void someTest() {
                }
            }
        """

        when:
        fails("test")

        then:
        attempts("initializer") == 1
    }
}
