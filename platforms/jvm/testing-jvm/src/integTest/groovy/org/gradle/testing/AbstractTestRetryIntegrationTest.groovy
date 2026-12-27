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
package org.gradle.testing

import org.gradle.integtests.fixtures.DirectoryBuildCacheFixture
import org.gradle.testing.fixture.AbstractTestingMultiVersionIntegrationTest
import org.gradle.testing.retry.TestAttemptsFixture

abstract class AbstractTestRetryIntegrationTest extends AbstractTestingMultiVersionIntegrationTest implements DirectoryBuildCacheFixture, TestAttemptsFixture {

    def setup() {
        buildFile << """
            apply plugin: 'java'
            ${mavenCentralRepository()}
            dependencies {
                ${testFrameworkDependencies}
            }
            test.${configureTestFramework}
        """
        writeAttemptsClass()
    }

    def "has no effect when all tests pass"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        testClass("SuccessfulTests", ["successTest": 1])

        when:
        succeeds("test")

        then:
        attempts("SuccessfulTests.successTest") == 1
    }

    def "does not retry by default"() {
        given:
        testClass("FlakyTests", ["flaky": 2])

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("FlakyTests.flaky") == 1
    }

    def "retries only failed tests"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        testClass("SuccessfulTests", ["successTest": 1])
        testClass("FailedTests", ["failedTest": NEVER_PASSES])

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("SuccessfulTests.successTest") == 1
        attempts("FailedTests.failedTest") == 2
    }

    def "retries only the failed tests of a class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        testClass("MixedTests", ["successTest": 1, "flaky": 2])

        when:
        succeeds("test")

        then:
        attempts("MixedTests.successTest") == 1
        attempts("MixedTests.flaky") == 2
    }

    def "stops retrying when all tests pass and does not fail the task"() {
        given:
        buildFile << """
            test.retry.maxRetries = 3
        """
        testClass("FlakyTests", ["flaky": 2])

        when:
        succeeds("test")

        then:
        outputContains("There were failing tests in :test that passed when they were retried.")
        attempts("FlakyTests.flaky") == 2
    }

    def "stops retrying after max retries"() {
        given:
        buildFile << """
            test.retry.maxRetries = 2
        """
        testClass("FailedTests", ["failedTest": NEVER_PASSES])

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("FailedTests.failedTest") == 3
    }

    def "retries the failed tests of test classes that run in parallel test processes"() {
        given:
        buildFile << """
            test {
                maxParallelForks = 4
                forkEvery = 1
                retry {
                    maxRetries = 2
                }
            }
        """
        def classCount = 8
        (1..classCount).each {
            testClass("ParallelTests$it", ["flaky": 2, "flakyTwice": 3, "stable": 1])
        }

        when:
        executer.withArgument("--max-workers=4")
        succeeds("test")

        then:
        (1..classCount).each {
            assert attempts("ParallelTests${it}.flaky") == 2
            assert attempts("ParallelTests${it}.flakyTwice") == 3
            assert attempts("ParallelTests${it}.stable") == 1
        }
    }

    def "optionally fails when tests pass after retry"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                failOnPassedAfterRetry = true
            }
        """
        testClass("FlakyTests", ["flaky": 2])

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("FlakyTests.flaky") == 2
    }

    def "does not retry when max failures is reached"() {
        given:
        buildFile << """
            test {
                retry {
                    maxRetries = 3
                    maxFailures = 1
                }
            }
        """
        testClass("FailedTests", ["failedTest": NEVER_PASSES])

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("FailedTests.failedTest") == 1
    }

    def "can filter what is retried"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 2
                filter {
                    includeClasses.add("*Included*")
                    includeAnnotationClasses.add("*Included*")
                    excludeClasses.add("*Excluded*")
                    excludeAnnotationClasses.add("*Excluded*")
                }
            }
        """
        annotation("InheritedIncludedAnnotation", true)
        annotation("InheritedExcludedAnnotation", true)
        annotation("NonInheritedIncludedAnnotation", false)
        annotation("NonInheritedExcludedAnnotation", false)

        and:
        def retried = []
        def notRetried = []
        retried << testClass("BaseIncludedTest", ["flakyTest": 3], null, "InheritedIncludedAnnotation")
        notRetried << testClass("BaseIncludedAndExcludedTest", ["flakyTest": 3], "BaseIncludedTest", "InheritedExcludedAnnotation")
        notRetried << testClass("IncludedAndExcludedInheritedTest", ["flakyTest": 3], "BaseIncludedAndExcludedTest")
        retried << testClass("IncludedNonInheritedTest", ["flakyTest": 3], null, "NonInheritedIncludedAnnotation")
        notRetried << testClass("StandaloneExcludedTest", ["flakyTest": 3], null, "NonInheritedIncludedAnnotation")
        notRetried << testClass("IncludeWithBadAnnotation", ["flakyTest": 3], null, "InheritedExcludedAnnotation")

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        retried.each { assert attempts("${it}.flakyTest") == 3 }
        notRetried.each { assert attempts("${it}.flakyTest") == 1 }
    }

    def "annotation used for filtering can be inherited from a class on the test runtime classpath"() {
        given:
        settingsFile << """
            include "lib"
        """
        file("lib/build.gradle") << """
            plugins { id "java" }
        """
        buildFile << """
            dependencies {
                testImplementation(project(":lib"))
            }
            test.retry {
                maxRetries = 2
                filter {
                    excludeAnnotationClasses.add("*Excluded*")
                }
            }
        """
        file("lib/src/main/java/acme/InheritedExcludedAnnotation.java") << annotationSource("InheritedExcludedAnnotation", true)
        file("lib/src/main/java/acme/BaseTest.java") << """
            package acme;

            @InheritedExcludedAnnotation
            public class BaseTest {
            }
        """
        testClass("ExcludedTest", ["flakyTest": 3], "BaseTest")

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("ExcludedTest.flakyTest") == 1
    }

    def "retries the whole class when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                classRetry {
                    includeClasses.add("*WholeClass*")
                }
            }
        """
        testClass("WholeClassTests", ["successTest": 1, "flaky": 2])
        testClass("OtherTests", ["successTest": 1, "flaky": 2])

        when:
        succeeds("test")

        then:
        attempts("WholeClassTests.successTest") == 2
        attempts("WholeClassTests.flaky") == 2
        attempts("OtherTests.successTest") == 1
        attempts("OtherTests.flaky") == 2
    }

    def "retries the whole class when it matches the class retry criteria by annotation"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                classRetry {
                    includeAnnotationClasses.add("*RetryAsWhole")
                }
            }
        """
        annotation("RetryAsWhole", true)
        file("src/test/java/acme/BaseTests.java") << """
            package acme;

            @RetryAsWhole
            public abstract class BaseTests {
            }
        """
        testClass("AnnotatedTests", ["successTest": 1, "flaky": 2], null, "RetryAsWhole")
        testClass("InheritingTests", ["successTest": 1, "flaky": 2], "BaseTests")
        testClass("OtherTests", ["successTest": 1, "flaky": 2])

        when:
        succeeds("test")

        then:
        attempts("AnnotatedTests.successTest") == 2
        attempts("AnnotatedTests.flaky") == 2
        attempts("InheritingTests.successTest") == 2
        attempts("InheritingTests.flaky") == 2
        attempts("OtherTests.successTest") == 1
        attempts("OtherTests.flaky") == 2
    }

    def "retries the whole class when it is annotated with #retryAnnotation"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'com.gradle:develocity-testing-annotations:2.0'
                testImplementation 'com.gradle:gradle-enterprise-testing-annotations:1.1.2'
            }
            test.retry.maxRetries = 1
        """
        testClass("AnnotatedTests", ["successTest": 1, "flaky": 2], null, retryAnnotation)
        testClass("OtherTests", ["successTest": 1, "flaky": 2])

        when:
        succeeds("test")

        then:
        attempts("AnnotatedTests.successTest") == 2
        attempts("AnnotatedTests.flaky") == 2
        attempts("OtherTests.successTest") == 1
        attempts("OtherTests.flaky") == 2

        where:
        retryAnnotation << [
            "com.gradle.enterprise.testing.annotations.ClassRetry",
            "com.gradle.develocity.testing.annotations.ClassRetry"
        ]
    }

    def "does not retry the whole class of an annotated class when the annotations for class retry are replaced"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'com.gradle:develocity-testing-annotations:2.0'
            }
            test.retry {
                maxRetries = 1
                classRetry {
                    includeAnnotationClasses = ['acme.RetryAsClass']
                }
            }
        """
        annotation("RetryAsClass", false)
        testClass("DevelocityAnnotatedTests", ["successTest": 1, "flaky": 2], null, "com.gradle.develocity.testing.annotations.ClassRetry")
        testClass("CustomAnnotatedTests", ["successTest": 1, "flaky": 2], null, "RetryAsClass")

        when:
        succeeds("test")

        then:
        attempts("DevelocityAnnotatedTests.successTest") == 1
        attempts("DevelocityAnnotatedTests.flaky") == 2
        attempts("CustomAnnotatedTests.successTest") == 2
        attempts("CustomAnnotatedTests.flaky") == 2
    }

    def "retries the whole class of an annotated class when an annotation for class retry is added"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'com.gradle:develocity-testing-annotations:2.0'
            }
            test.retry {
                maxRetries = 1
                classRetry {
                    includeAnnotationClasses.add('acme.RetryAsClass')
                }
            }
        """
        annotation("RetryAsClass", false)
        testClass("DevelocityAnnotatedTests", ["successTest": 1, "flaky": 2], null, "com.gradle.develocity.testing.annotations.ClassRetry")
        testClass("CustomAnnotatedTests", ["successTest": 1, "flaky": 2], null, "RetryAsClass")

        when:
        succeeds("test")

        then:
        attempts("DevelocityAnnotatedTests.successTest") == 2
        attempts("DevelocityAnnotatedTests.flaky") == 2
        attempts("CustomAnnotatedTests.successTest") == 2
        attempts("CustomAnnotatedTests.flaky") == 2
    }

    def "test task is cacheable when retry is configured"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        testClass("SuccessfulTests", ["successTest": 1])

        when:
        withBuildCache().succeeds("test")
        withBuildCache().succeeds("clean", "test")

        then:
        skipped(":test")
    }

    def "max retries and max failures are not inputs of the test task"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        testClass("SuccessfulTests", ["successTest": 1])

        when:
        withBuildCache().succeeds("test")
        buildFile << """
            test.retry {
                maxRetries = 2
                maxFailures = 2
            }
        """
        withBuildCache().succeeds("clean", "test")

        then:
        skipped(":test")
    }

    def "failOnPassedAfterRetry is an input of the test task"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        testClass("SuccessfulTests", ["successTest": 1])

        when:
        withBuildCache().succeeds("test")
        buildFile << """
            test.retry.failOnPassedAfterRetry = true
        """
        withBuildCache().succeeds("clean", "test")

        then:
        executedAndNotSkipped(":test")
    }

    def "retries a failing test inherited from a super class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/AbstractFlakyTests.java") << """
            package acme;

            ${testFrameworkImports}

            public abstract class AbstractFlakyTests {
                @Test
                public void inherited() {
                    Attempts.failUntil("inherited", 2);
                }
            }
        """
        testClass("FlakyTests", ["successTest": 1], "AbstractFlakyTests")

        when:
        succeeds("test")

        then:
        attempts("inherited") == 2
        attempts("FlakyTests.successTest") == 1
    }

    def "handles failure in #lifecycle method that #description"() {
        given:
        buildFile << """
            test.retry.maxRetries = 2
        """
        file("src/test/java/acme/LifecycleTests.java") << """
            package acme;

            ${testFrameworkImports}

            public class LifecycleTests {
                ${annotation}
                public ${classLevel ? "static " : ""}void lifecycle() {
                    Attempts.failUntil("lifecycle", ${exhaust ? NEVER_PASSES : 3});
                }

                @Test
                public void successTest() {
                }
            }
        """

        when:
        if (exhaust) {
            fails("test")
        } else {
            succeeds("test")
        }

        then:
        attempts("lifecycle") == 3

        where:
        [lifecycle, exhaust] << [["beforeClass", "beforeTest", "afterClass", "afterTest"], [true, false]].combinations()
        annotation = this."${lifecycle}Annotation"
        classLevel = lifecycle.endsWith("Class")
        description = exhaust ? "keeps failing" : "eventually passes"
    }

    def "handles flaky setup that prevents the retries of initially failed methods"() {
        given:
        buildFile << """
            test.retry.maxRetries = 2
        """
        flakySetupAndMethodTests(false)

        when:
        succeeds("test")

        then:
        attempts("setup") == 3
        attempts("flakyTest") == 2
        attempts("successfulTest") == 2
    }

    def "handles setup failure after cleanup failure"() {
        given:
        buildFile << """
            test.retry.maxRetries = 2
        """
        flakySetupAndMethodTests(true)

        when:
        succeeds("test")

        then:
        attempts("setup") == 3
        // cleanup also runs in the round where setup fails
        attempts("cleanup") == 3
        attempts("flakyTest") == 2
        attempts("successfulTest") == 2
    }

    void flakySetupAndMethodTests(boolean flakyCleanup) {
        file("src/test/java/acme/FlakySetupAndMethodTests.java") << """
            package acme;

            ${testFrameworkImports}

            public class FlakySetupAndMethodTests {
                ${beforeClassAnnotation}
                public static void setup() {
                    // passes, then fails, then passes
                    Attempts.failOn("setup", 2);
                }

                ${flakyCleanup ? """
                ${afterClassAnnotation}
                public static void cleanup() {
                    Attempts.failUntil("cleanup", 2);
                }
                """ : ""}

                @Test
                public void flakyTest() {
                    Attempts.failUntil("flakyTest", 2);
                }

                @Test
                public void successfulTest() {
                    Attempts.record("successfulTest");
                }
            }
        """
    }

    def "handles flaky static initializer"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/StaticInitializerTests.java") << """
            package acme;

            ${testFrameworkImports}

            public class StaticInitializerTests {
                static {
                    Attempts.failUntil("initializer", 2);
                }

                @Test
                public void successTest() {
                    Attempts.record("StaticInitializerTests.successTest");
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("initializer") == 2
        attempts("StaticInitializerTests.successTest") == 1
    }

    def "test that is skipped after failure is considered to be still failing"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        skippedOnRetryTest()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("skippedOnRetry") == 2
    }

    def "test that is skipped after failure passes when failOnSkippedAfterRetry is disabled"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                failOnSkippedAfterRetry = false
            }
        """
        skippedOnRetryTest()

        when:
        succeeds("test")

        then:
        attempts("skippedOnRetry") == 2
    }

    def "does not execute or retry tests in a dry run"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        testClass("FailedTests", ["failedTest": NEVER_PASSES])

        when:
        succeeds("test", "--test-dry-run")

        then:
        attempts("FailedTests.failedTest") == 0
    }

    /**
     * A statement that makes the current test be skipped.
     */
    abstract String getSkipTestStatement()

    void skippedOnRetryTest() {
        file("src/test/java/acme/SkippedOnRetryTests.java") << """
            package acme;

            ${testFrameworkImports}

            public class SkippedOnRetryTests {
                @Test
                public void skippedOnRetry() {
                    if (Attempts.record("skippedOnRetry") > 1) {
                        ${skipTestStatement}
                    }
                    throw new RuntimeException("fail me!");
                }
            }
        """
    }

    /**
     * Writes a test class whose test methods pass from the given attempt on.
     *
     * @return the name of the class
     */
    String testClass(String name, Map<String, Integer> passingAttemptByMethod, String superClass = null, String... annotations) {
        file("src/test/java/acme/${name}.java") << """
            package acme;

            ${testFrameworkImports}

            ${annotations.collect { "@$it" }.join("\n")}
            public class $name ${superClass ? "extends $superClass" : ""} {
                ${passingAttemptByMethod.collect { method, passingAttempt ->
                    """
                        @Test
                        public void ${method}() {
                            Attempts.failUntil("${name}.${method}", ${passingAttempt});
                        }
                    """
                }.join("\n")}
            }
        """
        return name
    }

    void annotation(String name, boolean inherited) {
        file("src/test/java/acme/${name}.java") << annotationSource(name, inherited)
    }

    static String annotationSource(String name, boolean inherited) {
        """
            package acme;

            import java.lang.annotation.ElementType;
            import java.lang.annotation.Inherited;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;

            @Retention(RetentionPolicy.RUNTIME)
            @Target({ ElementType.TYPE })
            ${inherited ? "@Inherited" : ""}
            public @interface $name { }
        """
    }
}
