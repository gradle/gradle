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

package org.gradle.testing.nonclassbased

import org.gradle.testing.retry.TestAttemptsFixture

/**
 * Retrying tests that are not defined by classes, using a sample resource-based JUnit Platform Test Engine
 * whose tests fail depending on how often they ran.
 */
class FlakyNonClassBasedTestRetryIntegrationTest extends AbstractNonClassBasedTestingIntegrationTest implements TestAttemptsFixture {
    @Override
    List<TestEngines> getEnginesToSetup() {
        return [TestEngines.FLAKY_RESOURCE_BASED]
    }

    def setup() {
        buildFile << """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}

            testing.suites.test {
                ${enableEngineForSuite()}

                targets.all {
                    testTask.configure {
                        testDefinitionDirs.from("$DEFAULT_DEFINITIONS_LOCATION")
                        retry {
                            maxRetries = 2
                        }
                    }
                }
            }
        """
    }

    def "retries the tests of the file that defines the failed test"() {
        given:
        testDefinitions("FlakySpec.rbt", "failsOnce", "passes")
        testDefinitions("sub/OtherSpec.rbt", "passesToo")

        when:
        succeeds("test")

        then:
        outputContains("There were failing tests in :test that passed when they were retried.")
        attempts("failsOnce") == 2
        // a part of a file cannot be selected
        attempts("passes") == 2
        attempts("passesToo") == 1
    }

    def "retries the tests of several files"() {
        given:
        testDefinitions("FlakySpec.rbt", "failsOnceA")
        testDefinitions("sub/OtherSpec.rbt", "failsOnceB")
        testDefinitions("sub/StableSpec.rbt", "passes")

        when:
        succeeds("test")

        then:
        attempts("failsOnceA") == 2
        attempts("failsOnceB") == 2
        attempts("passes") == 1
    }

    def "stops retrying a test that is defined by a file when it keeps failing"() {
        given:
        testDefinitions("BrokenSpec.rbt", "alwaysFails")
        testDefinitions("StableSpec.rbt", "passes")

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("alwaysFails") == 3
        attempts("passes") == 1
    }

    def "does not run a test that is defined by a file again when retries are not enabled"() {
        given:
        buildFile << """
            test.retry.maxRetries = 0
        """
        testDefinitions("FlakySpec.rbt", "failsOnce")

        when:
        fails("test")

        then:
        attempts("failsOnce") == 1
    }

    def "retries failed tests that are defined by files and by classes in the same test task"() {
        given:
        writeAttemptsClass()
        file("src/test/java/acme/FlakyTest.java") << """
            package acme;

            import org.junit.jupiter.api.Test;

            public class FlakyTest {
                @Test
                public void flaky() {
                    Attempts.failUntil("classFlaky", 2);
                }

                @Test
                public void stable() {
                    Attempts.record("classStable");
                }
            }
        """
        testDefinitions("FlakySpec.rbt", "failsOnce")
        testDefinitions("StableSpec.rbt", "passes")

        when:
        succeeds("test")

        then:
        attempts("classFlaky") == 2
        attempts("classStable") == 1
        attempts("failsOnce") == 2
        attempts("passes") == 1
    }

    private void testDefinitions(String path, String... names) {
        file("$DEFAULT_DEFINITIONS_LOCATION/$path") << """<?xml version="1.0" encoding="UTF-8" ?>
            <tests>
                ${names.collect { "<test name=\"$it\" />" }.join("\n")}
            </tests>
        """
    }
}
