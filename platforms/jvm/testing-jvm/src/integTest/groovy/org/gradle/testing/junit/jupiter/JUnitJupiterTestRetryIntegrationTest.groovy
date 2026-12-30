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
package org.gradle.testing.junit.jupiter

import org.gradle.api.internal.tasks.testing.report.VerifiesGenericTestReportResults
import org.gradle.integtests.fixtures.TargetCoverage
import org.gradle.testing.AbstractTestRetryIntegrationTest
import org.gradle.util.internal.VersionNumber
import org.junit.Assume

import static org.gradle.api.tasks.testing.TestResult.ResultType.FAILURE
import static org.gradle.api.tasks.testing.TestResult.ResultType.SUCCESS
import static org.gradle.testing.fixture.JUnitCoverage.JUNIT_JUPITER
import static org.gradle.testing.fixture.JUnitCoverage.LATEST_PLATFORM_VERSION

@TargetCoverage({ JUNIT_JUPITER })
class JUnitJupiterTestRetryIntegrationTest extends AbstractTestRetryIntegrationTest implements JUnitJupiterMultiVersionTest, VerifiesGenericTestReportResults {

    @Override
    String getSkipTestStatement() {
        return "org.junit.jupiter.api.Assumptions.assumeTrue(false);"
    }

    def "marks tests executed by a retry in the console output and the HTML report"() {
        given:
        buildFile << """
            test {
                retry {
                    maxRetries = 1
                    classRetry {
                        includeClasses.add("*WholeClass*")
                    }
                }
                testLogging.events "passed", "failed"
            }
        """
        testClass("FlakyTests", ["successTest": 1, "flaky": 2])
        testClass("WholeClassTests", ["successTest": 1, "flaky": 2])

        when:
        succeeds("test")

        then: "only the executions in the retry are marked"
        testEventLines("FlakyTests").sort() == [
            "FlakyTests > successTest() PASSED",
            "FlakyTests > flaky() FAILED",
            "FlakyTests > flaky() PASSED (retried)",
        ].sort()

        and: "tests that run again because their class is retried are marked, too"
        testEventLines("WholeClassTests").sort() == [
            "WholeClassTests > successTest() PASSED",
            "WholeClassTests > flaky() FAILED",
            "WholeClassTests > successTest() PASSED (retried)",
            "WholeClassTests > flaky() PASSED (retried)",
        ].sort()

        and:
        def results = resultsFor()
        results.testPath("acme.FlakyTests").onlyRoot()
            .assertChildrenRetried("flaky()")
        results.testPath("acme.WholeClassTests").onlyRoot()
            .assertChildrenRetried("successTest()", "flaky()")
        results.testPath("acme.FlakyTests", "flaky()").singleRootWithRun(1)
            .assertHasResult(FAILURE)
            .assertRetried(false)
        results.testPath("acme.FlakyTests", "flaky()").singleRootWithRun(2)
            .assertHasResult(SUCCESS)
            .assertRetried(true)
    }

    private List<String> testEventLines(String className) {
        return output.readLines().findAll { it.startsWith("${className} > ") }
    }

    def "retries parameterized tests"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'org.junit.jupiter:junit-jupiter-params:${version}'
            }
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/ParameterTests.java") << """
            package acme;

            import org.junit.jupiter.params.ParameterizedTest;
            import org.junit.jupiter.params.provider.ValueSource;

            class ParameterTests {
                @ParameterizedTest
                @ValueSource(strings = { "passes", "flaky" })
                void test(String parameter) {
                    Attempts.failUntil(parameter, parameter.equals("flaky") ? 2 : 1);
                }
            }
        """

        when:
        succeeds("test")

        then: "only the failed invocation of the test method is retried"
        attempts("flaky") == 2
        attempts("passes") == 1
    }

    def "retries dynamic tests"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/DynamicTests.java") << """
            package acme;

            import java.util.Arrays;
            import java.util.Collection;
            import org.junit.jupiter.api.DynamicTest;
            import org.junit.jupiter.api.TestFactory;

            class DynamicTests {
                @TestFactory
                Collection<DynamicTest> tests() {
                    return Arrays.asList(
                        DynamicTest.dynamicTest("passes", () -> Attempts.failUntil("dynamic-passes", 1)),
                        DynamicTest.dynamicTest("flaky", () -> Attempts.failUntil("dynamic-flaky", 2))
                    );
                }
            }
        """

        when:
        succeeds("test")

        then: "only the failed test of the factory is retried"
        attempts("dynamic-flaky") == 2
        attempts("dynamic-passes") == 1
    }

    def "retries a failing test in a nested class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        nestedTests()

        when:
        succeeds("test")

        then:
        attempts("outer") == 1
        attempts("nested-passes") == 1
        attempts("nested-flaky") == 2
    }

    def "retries the whole nested class when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                classRetry {
                    includeClasses.add('*NestedTests\$Inner')
                }
            }
        """
        nestedTests()

        when:
        succeeds("test")

        then:
        attempts("outer") == 1
        attempts("nested-passes") == 2
        attempts("nested-flaky") == 2
    }

    def "retries the outer class including nested classes when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                classRetry {
                    includeClasses.add("*NestedTests")
                }
            }
        """
        nestedTests()

        when:
        succeeds("test")

        then:
        attempts("outer") == 2
        attempts("nested-passes") == 2
        attempts("nested-flaky") == 2
    }

    def "retries the failed invocation of a parameterized test in a super class"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'org.junit.jupiter:junit-jupiter-params:${version}'
            }
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/AbstractTest.java") << """
            package acme;

            import org.junit.jupiter.params.ParameterizedTest;
            import org.junit.jupiter.params.provider.ValueSource;

            abstract class AbstractTest {
                @ParameterizedTest(name = "test(int)[{index}]")
                @ValueSource(ints = {0, 1})
                void test(int number) {
                    Attempts.record("parameter-" + number);
                    if (number != 0) {
                        throw new RuntimeException("fail me!");
                    }
                }
            }
        """
        file("src/test/java/acme/ParameterTest.java") << """
            package acme;

            class ParameterTest extends AbstractTest {
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("parameter-0") == 1
        attempts("parameter-1") == 2
    }

    def "handles setup failure caused by errors in discovery"() {
        // Before 5.13.0, an error while resolving one class aborts discovery of all tests
        Assume.assumeTrue("Discovery errors are reported per class since 5.13.0", VersionNumber.parse(version) >= VersionNumber.parse("5.13.0"))

        given:
        buildFile """
            sourceSets {
                compileOnlyStubs
            }
            dependencies {
                // Visible when compiling the tests, but not on the test runtime classpath
                testCompileOnly sourceSets.compileOnlyStubs.output
            }
            test {
                retry.maxRetries = 2
                testLogging.events "failed"
            }
        """
        javaFile "src/compileOnlyStubs/java/acme/MissingAtRuntime.java", """
            package acme;

            public class MissingAtRuntime {
            }
        """
        javaFile "src/test/java/acme/DiscoveryClassLoadingErrorTest.java", """
            package acme;

            public class DiscoveryClassLoadingErrorTest {
                // Relies on a class that is not present at runtime, which does not fail at link time but during discovery
                public MissingAtRuntime dummyMethod() {
                    return null;
                }

                @org.junit.jupiter.api.Test
                public void unimportantTestMethod() {
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        output.count("initializationError FAILED") == 3
    }

    def "handles setup failure caused by #scenario"() {
        given:
        buildFile """
            sourceSets {
                compileOnlyStubs
            }
            dependencies {
                // Visible when compiling the tests, but not on the test runtime classpath
                testCompileOnly sourceSets.compileOnlyStubs.output
            }
            test {
                retry.maxRetries = 2
                testLogging.events "failed"
            }
        """
        javaFile "src/compileOnlyStubs/java/acme/MissingAtRuntime.java", """
            package acme;

            public class MissingAtRuntime {
            }
        """
        javaFile "src/test/java/acme/ClassSetupErrorTest.java", """
            package acme;

            public class ClassSetupErrorTest {
                ${member}

                @org.junit.jupiter.api.Test
                public void unimportantTestMethod() {
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        output.count("initializationError FAILED") == 3

        where:
        scenario                                   | member
        "a field of a type missing at runtime"     | "static MissingAtRuntime field;"
        "a non-static @BeforeAll method"           | "@org.junit.jupiter.api.BeforeAll void setup() {}"
    }

    def "retries the whole class of a suite when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'org.junit.platform:junit-platform-suite-api:${LATEST_PLATFORM_VERSION}'
                testRuntimeOnly 'org.junit.platform:junit-platform-suite-engine:${LATEST_PLATFORM_VERSION}'
            }
            test {
                useJUnitPlatform {
                    excludeEngines('junit-jupiter')
                }
                filter {
                    includeTestsMatching('*TestSuite')
                }
                retry {
                    maxRetries = 1
                    classRetry {
                        includeClasses.add('*Test1')
                    }
                }
            }
        """
        (1..2).each {
            file("src/test/java/acme/Test${it}.java") << """
                package acme;

                import org.junit.jupiter.api.Test;

                public class Test${it} {
                    @Test
                    void testOk() {
                        Attempts.record("Test${it}.testOk");
                    }

                    @Test
                    void testFlaky() {
                        Attempts.failUntil("Test${it}.testFlaky", 2);
                    }
                }
            """
        }
        file("src/test/java/acme/TestSuite.java") << """
            package acme;

            import org.junit.platform.suite.api.SelectClasses;
            import org.junit.platform.suite.api.Suite;

            @Suite
            @SelectClasses({Test1.class, Test2.class})
            public class TestSuite {
            }
        """

        when:
        succeeds("test")

        then:
        attempts("Test1.testOk") == 2
        attempts("Test1.testFlaky") == 2
        // Test2 is retried on method level
        attempts("Test2.testOk") == 1
        attempts("Test2.testFlaky") == 2
    }

    def "supports test suites modeled as sealed class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/TestsSuite.java") << """
            package acme;

            import org.junit.jupiter.api.Test;

            sealed abstract class TestsSuite {

                static final class SuccessfulTests extends TestsSuite {
                    @Test
                    public void successTest() {
                        Attempts.record("successTest");
                    }
                }

                static final class FailedTests extends TestsSuite {
                    @Test
                    public void failedTest() {
                        Attempts.failUntil("failedTest", ${NEVER_PASSES});
                    }
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("failedTest") == 2
        attempts("successTest") == 1
    }

    private void nestedTests() {
        file("src/test/java/acme/NestedTests.java") << """
            package acme;

            import org.junit.jupiter.api.Nested;
            import org.junit.jupiter.api.Test;

            class NestedTests {
                @Test
                void outer() {
                    Attempts.failUntil("outer", 1);
                }

                @Nested
                class Inner {
                    @Test
                    void passes() {
                        Attempts.failUntil("nested-passes", 1);
                    }

                    @Test
                    void flaky() {
                        Attempts.failUntil("nested-flaky", 2);
                    }
                }
            }
        """
    }
}
