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

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.testing.retry.TestAttemptsFixture
import spock.lang.Issue

/**
 * Retry of Spock tests. Subclasses provide the build that runs the tests with a certain version of Spock and test engine.
 *
 * <p>The tests in this class behave in the same way with all versions of Spock and all test engines.
 * A failed iteration that is reported with a name of its own is retried in different ways, and those tests are in the subclasses.
 * This class provides the specifications that they run.</p>
 */
abstract class AbstractSpockTestRetryIntegrationTest extends AbstractIntegrationSpec implements TestAttemptsFixture {

    def setup() {
        buildFile(buildConfiguration)
        writeAttemptsClass()
    }

    /**
     * The build script of a Groovy project that runs its tests with Spock.
     */
    abstract String getBuildConfiguration()

    /**
     * The build script of a library that contains a specification that the tests inherit from.
     */
    abstract String getLibraryBuildConfiguration()

    /**
     * The source of an extension {@code acme.ContextualTestExtension} for the annotation {@code acme.ContextualTest}
     * that adds {@code " [suffix]"} to the names of all tests of a class.
     */
    abstract String getContextualTestExtensionSource()

    def "handles failure in #lifecycle"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/groovy/acme/FlakyLifecycleTests.groovy") << """
            package acme

            class FlakyLifecycleTests extends spock.lang.Specification {
                def ${lifecycle}() {
                    Attempts.failUntil("lifecycle", 2)
                }

                def successTest() {
                    expect:
                    Attempts.record("successTest")
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("lifecycle") == 2
        attempts("successTest") == successTestAttempts

        where:
        lifecycle     | successTestAttempts
        "setup"       | 1
        "setupSpec"   | 1
        "cleanup"     | 2
        "cleanupSpec" | 2
    }

    def "retries all tests of a @Stepwise class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        stepwiseTests("StepwiseTests")

        when:
        succeeds("test")

        then:
        attempts("StepwiseTests.parentTest") == 2
        attempts("StepwiseTests.childTest") == 2
        // skipped in the first round because childTest failed
        attempts("StepwiseTests.grandChildTest") == 1
    }

    @Issue("https://github.com/gradle/test-retry-gradle-plugin/issues/234")
    def "does not retry @Stepwise classes when max failures is reached"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                maxFailures = 1
            }
        """
        stepwiseTests("StepwiseTests1")
        stepwiseTests("StepwiseTests2")

        when:
        fails("test")

        then:
        ["StepwiseTests1", "StepwiseTests2"].each {
            assert attempts("${it}.parentTest") == 1
            assert attempts("${it}.childTest") == 1
            assert attempts("${it}.grandChildTest") == 0
        }
    }

    def "retries the whole class when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                classRetry {
                    includeClasses.add('*FlakyTests')
                }
            }
        """
        threeTests("FlakyTests")

        when:
        succeeds("test")

        then:
        attempts("FlakyTests.parentTest") == 2
        attempts("FlakyTests.childTest") == 2
        attempts("FlakyTests.grandChildTest") == 2
    }

    def "retries the whole class when it is annotated with #retryAnnotation"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'com.gradle:develocity-testing-annotations:2.0'
                testImplementation 'com.gradle:gradle-enterprise-testing-annotations:1.1.2'
            }
            test.retry {
                maxRetries = 1
                classRetry {
                    includeAnnotationClasses.add('*CustomClassRetry')
                }
            }
        """
        file("src/test/groovy/acme/CustomClassRetry.groovy") << '''
            package acme

            import java.lang.annotation.ElementType
            import java.lang.annotation.Retention
            import java.lang.annotation.RetentionPolicy
            import java.lang.annotation.Target

            @Target(ElementType.TYPE)
            @Retention(RetentionPolicy.RUNTIME)
            @interface CustomClassRetry {
            }
        '''
        threeTests("FlakyTests", "@$retryAnnotation")

        when:
        succeeds("test")

        then:
        attempts("FlakyTests.parentTest") == 2
        attempts("FlakyTests.childTest") == 2
        attempts("FlakyTests.grandChildTest") == 2

        where:
        retryAnnotation << [
            "acme.CustomClassRetry",
            "com.gradle.enterprise.testing.annotations.ClassRetry",
            "com.gradle.develocity.testing.annotations.ClassRetry"
        ]
    }

    def "tracks a @Retry test method only once"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/groovy/acme/RetryTests.groovy") << '''
            package acme

            class RetryTests extends spock.lang.Specification {
                @spock.lang.Retry(count = 2)
                def "retried"() {
                    expect:
                    Attempts.record("retried") < 0
                }
            }
        '''

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        // 3 executions by Spock in each of the 2 rounds
        attempts("retried") == 6
    }

    def "handles non-parameterized test names matching a parameterized name"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/groovy/acme/UnrollTests.groovy") << '''
            package acme

            class UnrollTests extends spock.lang.Specification {
                @spock.lang.Unroll
                def "test with #param"() {
                    expect:
                    Attempts.record("with-" + param)

                    where:
                    param << ['foo', 'bar']
                }

                def "test with c"() {
                    expect:
                    Attempts.failUntil("with-c", 2)
                }
            }
        '''

        when:
        succeeds("test")

        then:
        attempts("with-c") == 2
    }

    def "retries a failing test of a super class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/groovy/acme/AbstractTest.groovy") << '''
            package acme

            abstract class AbstractTest extends spock.lang.Specification {
                def "parent"() {
                    expect:
                    Attempts.failUntil("parent", 2)
                }
            }
        '''
        file("src/test/groovy/acme/sub/InheritedTest.groovy") << '''
            package acme.sub

            import acme.AbstractTest
            import acme.Attempts

            class InheritedTest extends AbstractTest {
                def "inherited"() {
                    expect:
                    Attempts.record("inherited")
                }
            }
        '''

        when:
        succeeds("test")

        then:
        attempts("parent") == 2
        attempts("inherited") == 1
    }

    def "retries failing tests of a super class of a super class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/groovy/acme/A.groovy") << '''
            package acme

            abstract class A extends spock.lang.Specification {
                def "a"() {
                    expect:
                    Attempts.failUntil("a", 2)
                }
            }
        '''
        file("src/test/groovy/acme/B.groovy") << """
            package acme

            abstract class B extends A {
                def "b"() {
                    expect:
                    Attempts.failUntil("b", ${NEVER_PASSES})
                }
            }
        """
        file("src/test/groovy/acme/C.groovy") << '''
            package acme

            class C extends B {
                def "c"() {
                    expect:
                    Attempts.record("c")
                }
            }
        '''

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("a") == 2
        attempts("b") == 2
        attempts("c") == 1
    }

    @Issue("https://github.com/gradle/test-retry-gradle-plugin/issues/52")
    def "test that is skipped after failure is considered to be still failing"() {
        given:
        buildFile << """
            test.retry.maxRetries = 3
        """
        file("src/test/groovy/acme/Tests.groovy") << """
            package acme

            ${classAnnotation}
            class Tests extends spock.lang.Specification {

                @spock.lang.IgnoreIf({ Attempts.count("a") > 0 })
                def "a"() {
                    expect:
                    Attempts.failUntil("a", ${NEVER_PASSES})
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("a") == 1

        where:
        classAnnotation << ["", "@spock.lang.Unroll"]
    }

    def "build is successful if a test is ignored but never failed"() {
        given:
        buildFile << """
            test.retry.maxRetries = 2
        """
        file("src/test/groovy/acme/StepwiseTests.groovy") << '''
            package acme

            @spock.lang.Stepwise
            class StepwiseTests extends spock.lang.Specification {
                def "parentTest"() {
                    expect:
                    Attempts.failUntil("parentTest", 2)
                }

                @spock.lang.Ignore
                def "childTest"() {
                    expect:
                    Attempts.record("childTest")
                }
            }
        '''

        when:
        succeeds("test")

        then:
        attempts("parentTest") == 2
        attempts("childTest") == 0
    }

    def "handles flaky setup that prevents the retries of initially failed methods"() {
        given:
        buildFile << """
            test.retry.maxRetries = 2
        """
        file("src/test/groovy/acme/FlakySetupAndMethodTest.groovy") << '''
            package acme

            class FlakySetupAndMethodTest extends spock.lang.Specification {

                def setupSpec() {
                    Attempts.failOn("setup", 2)
                }

                def flakyTest() {
                    expect:
                    Attempts.failUntil("flakyTest", 2)
                }

                def successfulTest() {
                    expect:
                    Attempts.record("successfulTest")
                }
            }
        '''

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
        file("src/test/groovy/acme/FlakySetupAndMethodTest.groovy") << '''
            package acme

            class FlakySetupAndMethodTest extends spock.lang.Specification {

                def setupSpec() {
                    Attempts.failOn("setup", 2)
                }

                def cleanupSpec() {
                    Attempts.failUntil("cleanup", 2)
                }

                def flakyTest() {
                    expect:
                    Attempts.failUntil("flakyTest", 2)
                }

                def successfulTest() {
                    expect:
                    Attempts.record("successfulTest")
                }
            }
        '''

        when:
        succeeds("test")

        then:
        attempts("setup") == 3
        attempts("flakyTest") == 2
        attempts("successfulTest") == 2
    }

    def "does not retry unrolled methods if another method matching their template failed"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/groovy/acme/UnrollTemplateTest.groovy") << '''
            package acme

            class UnrollTemplateTest extends spock.lang.Specification {

                @spock.lang.Unroll("test for #a")
                def customUnroll() {
                    expect:
                    Attempts.record("unrolled-" + a)

                    where:
                    a << [1, 2]
                }

                def "test for c"() {
                    expect:
                    Attempts.failUntil("c", 2)
                }
            }
        '''

        when:
        succeeds("test")

        then:
        // the failed test is selected on its own, so the unrolled iterations that match its name do not run again
        attempts("unrolled-1") == 1
        attempts("unrolled-2") == 1
        attempts("c") == 2
    }

    /**
     * A specification with a passing test and three unrolled features, each with a failing iteration "bar" between the passing iterations "foo" and "baz".
     */
    void unrolledTests() {
        file("src/test/groovy/acme/UnrollTests.groovy") << '''
            package acme

            class UnrollTests extends spock.lang.Specification {

                def passingTest() {
                    expect:
                    Attempts.record("passingTest")
                }

                @spock.lang.Unroll
                def "unrolled"() {
                    expect:
                    Attempts.record("unrolled-" + param)
                    result

                    where:
                    param << ['foo', 'bar', 'baz']
                    result << [true, false, true]
                }

                @spock.lang.Unroll
                def "unrolled with param #p"() {
                    expect:
                    Attempts.record("named-" + p)
                    result

                    where:
                    p << ['foo', 'bar', 'baz']
                    result << [true, false, true]
                }

                @spock.lang.Unroll
                def "unrolled with param [#param]"() {
                    expect:
                    Attempts.record("bracketed-" + param)
                    result

                    where:
                    param << ['foo', 'bar', 'baz']
                    result << [true, false, true]
                }
            }
        '''
    }

    /**
     * A specification with an unrolled feature whose iteration "bar" fails once, followed by a test "plain" that fails once.
     */
    void unrolledAndPlainTests() {
        file("src/test/groovy/acme/MixedTests.groovy") << '''
            package acme

            class MixedTests extends spock.lang.Specification {

                @spock.lang.Unroll
                def "unrolled with param #p"() {
                    expect:
                    Attempts.record("unrolled-" + p) > (p == "bar" ? 1 : 0)

                    where:
                    p << ['foo', 'bar', 'baz']
                }

                def "plain"() {
                    expect:
                    Attempts.record("plain") > 1
                }
            }
        '''
    }

    /**
     * A specification with a passing test and an unrolled feature that calls a method on its parameter in its name. The iteration "bar" fails.
     */
    void unrolledTestsWithMethodCallInName() {
        file("src/test/groovy/acme/UnrollTests.groovy") << '''
            package acme

            class UnrollTests extends spock.lang.Specification {

                def passingTest() {
                    expect:
                    Attempts.record("passingTest")
                }

                @spock.lang.Unroll
                def "unrolled with param [#param.toString().toUpperCase()]"() {
                    expect:
                    Attempts.record("unrolled-" + param)
                    result

                    where:
                    param << ['foo', 'bar', 'baz']
                    result << [true, false, true]
                }
            }
        '''
    }

    /**
     * A specification with a passing test and an unrolled feature with reserved regex characters in its name. All iterations fail.
     */
    void unrolledTestsWithRegexCharactersInName() {
        file("src/test/groovy/acme/UnrollTests.groovy") << '''
            package acme

            class UnrollTests extends spock.lang.Specification {
                def passingTest() {
                    expect:
                    Attempts.record("passingTest")
                }

                @spock.lang.Unroll
                def "unrolled with param \\$.*=.?<>(){}[][^\\\\w]!+- {([#param1])} {([#param2])}"() {
                    expect:
                    Attempts.record("unrolled-" + param2)
                    result

                    where:
                    param1 << ['foo', 'param_1', 'param1$1']
                    param2 << ['foo', 'param_2', 'param2']
                    result << [false, false, false]
                }
            }
        '''
    }

    /**
     * A specification whose tests are renamed by an extension, with a passing test and an unrolled feature whose iterations "foo" and "baz" fail.
     */
    void unrolledTestsRenamedByExtension() {
        file("src/test/groovy/acme/UnrollTests.groovy") << '''
            package acme

            @spock.lang.Unroll
            @ContextualTest
            class UnrollTests extends spock.lang.Specification {

                @spock.lang.Unroll
                def passingTest() {
                    expect:
                    Attempts.record("passingTest")
                }

                def "unrolled [#param] with additional test context"() {
                    expect:
                    Attempts.record("unrolled-" + param)
                    result

                    where:
                    param << ['foo', 'bar', 'baz']
                    result << [false, true, false]
                }
            }
        '''
    }

    /**
     * A specification with a test "inherited" that inherits an unrolled feature whose iterations "foo" and "baz" fail. An extension renames the tests.
     */
    void inheritedUnrolledTestsRenamedByExtension() {
        file("src/test/groovy/acme/UnrolledAbstractTests.groovy") << '''
            package acme

            @spock.lang.Unroll
            @ContextualTest
            abstract class UnrolledAbstractTests extends spock.lang.Specification {

                def "unrolled parent [#param] with additional test context"() {
                    expect:
                    Attempts.record("unrolled-" + param)
                    result

                    where:
                    param << ['foo', 'bar', 'baz']
                    result << [false, true, false]
                }
            }
        '''
        file("src/test/groovy/acme/InheritedTests.groovy") << '''
            package acme

            class InheritedTests extends UnrolledAbstractTests {

                def "inherited"() {
                    expect:
                    Attempts.record("inherited")
                }
            }
        '''
    }

    /**
     * A specification with a test "inherited" that inherits a test "parent" that fails once. An extension renames the tests.
     */
    void inheritedTestRenamedByExtension() {
        file("src/test/groovy/acme/AbstractTest.groovy") << '''
            package acme

            @ContextualTest
            abstract class AbstractTest extends spock.lang.Specification {
                def "parent"() {
                    expect:
                    Attempts.failUntil("parent", 2)
                }
            }
        '''
        file("src/test/groovy/acme/sub/InheritedTest.groovy") << '''
            package acme.sub

            import acme.AbstractTest
            import acme.Attempts

            class InheritedTest extends AbstractTest {
                def "inherited"() {
                    expect:
                    Attempts.record("inherited")
                }
            }
        '''
    }

    /**
     * A specification with the tests "passingTest" and "inherited" that inherits an unrolled feature whose only iteration "foo" fails once.
     */
    void inheritedParameterizedTest() {
        file("src/test/groovy/acme/AbstractTest.groovy") << '''
            package acme

            @spock.lang.Unroll
            abstract class AbstractTest extends spock.lang.Specification {

                def "unrolled [#param] parent"() {
                    expect:
                    Attempts.failUntil("unrolled-" + param, 2)

                    where:
                    param << ['foo']
                }
            }
        '''
        file("src/test/groovy/acme/InheritedTest.groovy") << '''
            package acme

            class InheritedTest extends AbstractTest {

                def passingTest() {
                    expect:
                    Attempts.record("passingTest")
                }

                def "inherited"() {
                    expect:
                    Attempts.record("inherited")
                }
            }
        '''
    }

    /**
     * A specification with a test "successfulTest" and a feature with an unroll template, whose first iteration fails once.
     */
    void unrollTemplateTests() {
        file("src/test/groovy/acme/UnrollTemplateTest.groovy") << '''
            package acme

            class UnrollTemplateTest extends spock.lang.Specification {

                @spock.lang.Unroll("test for #a")
                def customUnroll() {
                    expect:
                    Attempts.record("unrolled-" + a)
                    Attempts.failUntil("customUnroll", 2)

                    where:
                    a << [1, 2]
                }

                def successfulTest() {
                    expect:
                    Attempts.record("successfulTest")
                }
            }
        '''
    }

    /**
     * A specification with a feature with an unroll template, whose first iteration fails once, and a test "c" whose name matches the template.
     */
    void unrollTemplateAndMatchingTests() {
        file("src/test/groovy/acme/UnrollTemplateTest.groovy") << '''
            package acme

            class UnrollTemplateTest extends spock.lang.Specification {

                @spock.lang.Unroll("test for #a")
                def customUnroll() {
                    expect:
                    Attempts.record("unrolled-" + a)
                    Attempts.failUntil("customUnroll", 2)

                    where:
                    a << [1, 2]
                }

                def "test for c"() {
                    expect:
                    Attempts.record("c")
                }
            }
        '''
    }

    /**
     * A specification without tests of its own, which inherits an unrolled feature from a library. The only iteration of the feature fails once.
     * Also sets the maximum number of retries to 1.
     */
    void parameterizedTestInheritedFromLibrary() {
        settingsFile << """
            include 'dep'
        """
        file("dep/build.gradle") << libraryBuildConfiguration
        file("dep/src/main/groovy/acme/AbstractTest.groovy") << '''
            package acme

            class AbstractTest extends spock.lang.Specification {
                @spock.lang.Unroll
                def "unrolled [#param] parent"() {
                    expect:
                    if (!new File("attempts-unrolled.txt").exists()) {
                        new File("attempts-unrolled.txt").text = "x"
                        throw new RuntimeException("fail me!")
                    }
                    new File("attempts-unrolled.txt") << "x"

                    where:
                    param << ["foo"]
                }
            }
        '''
        buildFile << """
            test.retry.maxRetries = 1

            dependencies {
                testImplementation project(":dep")
            }
        """
        file("src/test/groovy/acme/B.groovy") << '''
            package acme

            class B extends AbstractTest {
            }
        '''
    }

    /**
     * A specification with a test "someTest" and a static initializer that fails until the given attempt.
     */
    void flakyStaticInitializer(int passingAttempt) {
        file("src/test/groovy/acme/SomeSpec.groovy") << """
            package acme

            class SomeSpec extends spock.lang.Specification {
                static {
                    Attempts.failUntil("initializer", ${passingAttempt})
                }

                def someTest() {
                    expect:
                    Attempts.record("someTest")
                }
            }
        """
    }

    private void stepwiseTests(String name) {
        threeTests(name, "@spock.lang.Stepwise")
    }

    private void threeTests(String name, String annotation = "") {
        file("src/test/groovy/acme/${name}.groovy") << """
            package acme

            ${annotation}
            class ${name} extends spock.lang.Specification {
                def "parentTest"() {
                    expect:
                    Attempts.record("${name}.parentTest")
                }

                def "childTest"() {
                    expect:
                    Attempts.failUntil("${name}.childTest", 2)
                }

                def "grandChildTest"() {
                    expect:
                    Attempts.record("${name}.grandChildTest")
                }
            }
        """
    }

    void contextualTestExtension() {
        file("src/test/groovy/acme/ContextualTest.groovy") << '''
            package acme

            import org.spockframework.runtime.extension.ExtensionAnnotation
            import java.lang.annotation.*

            @Retention(RetentionPolicy.RUNTIME)
            @Target([ElementType.TYPE])
            @Inherited
            @ExtensionAnnotation(ContextualTestExtension)
            @interface ContextualTest {
            }
        '''
        file("src/test/groovy/acme/ContextualTestExtension.groovy") << contextualTestExtensionSource
    }
}
