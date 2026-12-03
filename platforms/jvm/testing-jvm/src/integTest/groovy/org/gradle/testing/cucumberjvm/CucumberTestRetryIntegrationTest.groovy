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

package org.gradle.testing.cucumberjvm

import groovy.test.NotYetImplemented
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.testing.retry.TestAttemptsFixture

class CucumberTestRetryIntegrationTest extends AbstractIntegrationSpec implements TestAttemptsFixture {

    def setup() {
        buildFile << """
            plugins {
                id("java")
            }

            ${mavenCentralRepository()}

            dependencies {
                testImplementation(platform("io.cucumber:cucumber-bom:7.31.0"))
                testImplementation("io.cucumber:cucumber-java")
            }

            test.retry.maxRetries = 1
        """
        writeAttemptsClass()
        file("src/test/resources/features/flaky_and_passing_scenarios.feature") << """
Feature: Retry feature

    Scenario: Passing scenario
        Given a passing setup
        Then a passing verification

    Scenario: Flaky scenario
        Given a passing setup
        Then a flaky verification
"""
        file("src/test/java/acme/RetryFeatureStepDefinitions.java") << """
            package acme;

            import io.cucumber.java.en.Given;
            import io.cucumber.java.en.Then;

            public class RetryFeatureStepDefinitions {
                @Given("a passing setup")
                public void passingSetup() {
                }

                @Then("a passing verification")
                public void passingVerification() {
                    Attempts.record("passing");
                }

                @Then("a flaky verification")
                public void flakyVerification() {
                    Attempts.failUntil("flaky", 2);
                }
            }
        """
    }

    def "retries scenarios independently from each other when run by JUnit 4"() {
        given:
        buildFile << """
            dependencies {
                testImplementation("junit:junit:4.13.2")
                testImplementation("io.cucumber:cucumber-junit")
            }
            test.useJUnit()
        """
        file("src/test/java/acme/RetryFeatureTest.java") << """
            package acme;

            @org.junit.runner.RunWith(io.cucumber.junit.Cucumber.class)
            @io.cucumber.junit.CucumberOptions(
                features = "src/test/resources/features",
                glue = "acme"
            )
            public class RetryFeatureTest {
            }
        """

        when:
        succeeds("test")

        then:
        attempts("passing") == 1
        attempts("flaky") == 2
    }

    @NotYetImplemented
    def "retries scenarios independently from each other when run by a JUnit Platform suite"() {
        given:
        buildFile << """
            dependencies {
                testImplementation("org.junit.platform:junit-platform-suite-api:1.14.1")
                testRuntimeOnly("io.cucumber:cucumber-junit-platform-engine")
                testRuntimeOnly("org.junit.platform:junit-platform-suite-engine:1.14.1")
                testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.14.1")
            }
            test {
                useJUnitPlatform {
                    // The scenarios must only be discovered through the suite
                    includeEngines("junit-platform-suite")
                }
                systemProperty("cucumber.glue", "acme")
            }
        """
        file("src/test/java/acme/RetryFeatureTest.java") << """
            package acme;

            import org.junit.platform.suite.api.SelectClasspathResource;
            import org.junit.platform.suite.api.Suite;

            @Suite
            @SelectClasspathResource("features/flaky_and_passing_scenarios.feature")
            public class RetryFeatureTest {
            }
        """

        when:
        succeeds("test")

        then:
        attempts("passing") == 1
        attempts("flaky") == 2
    }

    @NotYetImplemented
    def "retries scenarios independently from each other when run by TestNG"() {
        given:
        buildFile << """
            dependencies {
                testImplementation("org.testng:testng:7.5")
                testImplementation("io.cucumber:cucumber-testng")
            }
            test.useTestNG()
        """
        file("src/test/java/acme/RetryFeatureTest.java") << """
            package acme;

            import io.cucumber.testng.AbstractTestNGCucumberTests;
            import io.cucumber.testng.CucumberOptions;
            import org.testng.annotations.Test;

            @CucumberOptions(
                features = "src/test/resources/features",
                glue = "acme"
            )
            @Test
            public class RetryFeatureTest extends AbstractTestNGCucumberTests {
            }
        """

        when:
        succeeds("test")

        then:
        attempts("passing") == 1
        attempts("flaky") == 2
    }
}
