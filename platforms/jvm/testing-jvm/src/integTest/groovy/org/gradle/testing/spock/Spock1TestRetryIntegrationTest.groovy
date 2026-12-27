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

package org.gradle.testing.spock

import spock.lang.PendingFeature

/**
 * Retry of Spock 1 tests that run with JUnit 4.
 */
class Spock1TestRetryIntegrationTest extends AbstractSpock1TestRetryIntegrationTest {

    def "retries all tests of the class when iterations with a name suffix added by an extension fail"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        contextualTestExtension()
        unrolledTestsRenamedByExtension()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("passingTest") == 2
        attempts("unrolled-foo") == 2
        attempts("unrolled-bar") == 2
        attempts("unrolled-baz") == 2
    }

    def "retries all tests of the class when iterations of a super class with a name suffix added by an extension fail"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        contextualTestExtension()
        inheritedUnrolledTestsRenamedByExtension()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("inherited") == 2
        attempts("unrolled-foo") == 2
        attempts("unrolled-bar") == 2
        attempts("unrolled-baz") == 2
    }

    def "retries all tests of the class when a test of a super class with a name suffix added by an extension fails"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        contextualTestExtension()
        inheritedTestRenamedByExtension()

        when:
        succeeds("test")

        then:
        attempts("parent") == 2
        attempts("inherited") == 2
    }

    def "retries a parameterized test inherited from a class on the test runtime classpath"() {
        given:
        parameterizedTestInheritedFromLibrary()

        when:
        succeeds("test")

        then:
        attempts("unrolled") == 2
    }

    // Spock 1 reports the failed static initializer by throwing an InternalSpockError out of the JUnit 4 runner.
    // Gradle's JUnit 4 support does not report an Error as a failure of the test class. It lets the test worker fail,
    // and the failure of a test worker is never retried.
    @PendingFeature
    def "handles flaky static initializer that #description"() {
        given:
        buildFile << """
            test.retry.maxRetries = 2
        """
        flakyStaticInitializer(exhaust ? NEVER_PASSES : 3)

        when:
        if (exhaust) {
            fails("test")
        } else {
            succeeds("test")
        }

        then:
        attempts("initializer") == 3
        attempts("someTest") == (exhaust ? 0 : 1)

        where:
        exhaust << [true, false]
        description = exhaust ? "keeps failing" : "eventually passes"
    }

    @Override
    String getTestEngineConfiguration() {
        """
            test {
                useJUnit()
            }
        """
    }
}
