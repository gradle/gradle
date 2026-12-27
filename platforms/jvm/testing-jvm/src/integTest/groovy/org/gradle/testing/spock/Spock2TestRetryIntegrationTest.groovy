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
 * Retry of Spock 2 tests, which run on the JUnit Platform.
 * Only the failed iterations of a feature are retried, since the Spock engine can select a single iteration.
 */
class Spock2TestRetryIntegrationTest extends AbstractSpockTestRetryIntegrationTest {

    def "retries only the failed iterations of unrolled tests"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        unrolledTests()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("passingTest") == 1
        ["unrolled", "named", "bracketed"].each { feature ->
            assert attempts("${feature}-foo") == 1
            assert attempts("${feature}-bar") == 2
            assert attempts("${feature}-baz") == 1
        }
    }

    def "retries a failed iteration and another failed test of the same class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        unrolledAndPlainTests()

        when:
        succeeds("test")

        then:
        attempts("unrolled-foo") == 1
        attempts("unrolled-bar") == 2
        attempts("unrolled-baz") == 1
        attempts("plain") == 2
    }

    def "retries the failed iteration of a test with a method call on the parameter in its name"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        unrolledTestsWithMethodCallInName()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("passingTest") == 1
        attempts("unrolled-foo") == 1
        attempts("unrolled-bar") == 2
        attempts("unrolled-baz") == 1
    }

    def "retries the failed iterations of a test with reserved regex characters in its name"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        unrolledTestsWithRegexCharactersInName()

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("passingTest") == 1
        ["foo", "param_2", "param2"].each {
            assert attempts("unrolled-${it}") == 2
        }
    }

    def "retries the failed iteration of a parameterized test of a super class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        inheritedParameterizedTest()

        when:
        succeeds("test")

        then:
        attempts("unrolled-foo") == 2
        attempts("passingTest") == 1
        attempts("inherited") == 1
    }

    def "retries the failed iteration of a test with an @Unroll template different from the method name"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        unrollTemplateTests()

        when:
        succeeds("test")

        then:
        attempts("unrolled-1") == 2
        attempts("unrolled-2") == 1
        attempts("successfulTest") == 1
    }

    def "retries only the failed iteration if another method matches the @Unroll template"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        unrollTemplateAndMatchingTests()

        when:
        succeeds("test")

        then:
        attempts("unrolled-1") == 2
        attempts("unrolled-2") == 1
        attempts("c") == 1
    }

    def "retries the failed iterations of tests with a name suffix added by an extension"() {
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
        attempts("passingTest") == 1
        attempts("unrolled-foo") == 2
        attempts("unrolled-bar") == 1
        attempts("unrolled-baz") == 2
    }

    def "retries the failed iterations of tests of a super class with a name suffix added by an extension"() {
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
        attempts("inherited") == 1
        attempts("unrolled-foo") == 2
        attempts("unrolled-bar") == 1
        attempts("unrolled-baz") == 2
    }

    def "retries a failing test of a super class with a name suffix added by an extension"() {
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
        attempts("inherited") == 1
    }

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

    def "retries a parameterized test inherited from a class on the test runtime classpath"() {
        given:
        parameterizedTestInheritedFromLibrary()

        when:
        succeeds("test")

        then:
        attempts("unrolled") == 2
    }

    // The failed iteration is selected by its index. When the data of the feature is in another order in the next round,
    // another iteration runs and passes, and the build does not notice that the failed iteration did not run again.
    @PendingFeature
    def "fails when the iteration that failed is a different iteration when the feature runs again"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/groovy/acme/UnstableDataTests.groovy") << '''
            package acme

            class UnstableDataTests extends spock.lang.Specification {
                def "unstable #param"() {
                    expect:
                    Attempts.record("unstable-" + param)
                    param != "bar"

                    where:
                    // the failed iteration is selected by its index, which is another value when the tests run again
                    param << (Attempts.count("unstable-foo") == 0 ? ["foo", "bar", "baz"] : ["bar", "baz", "foo"])
                }
            }
        '''

        when:
        fails("test")

        then:
        failure.assertHasCause("The following test methods could not be retried, which is unexpected:")
        attempts("unstable-bar") == 1
        attempts("unstable-baz") == 2
    }

    @Override
    String getBuildConfiguration() {
        """
            plugins {
                id("groovy")
            }

            ${mavenCentralRepository()}
            dependencies {
                constraints {
                    implementation("org.apache.groovy:groovy:${GroovySystem.version}") {
                        because("need a version of Groovy that supports the current JDK")
                    }
                }
            }

            testing {
                suites {
                    test {
                        useSpock()
                    }
                }
            }
        """
    }

    @Override
    String getLibraryBuildConfiguration() {
        """
            plugins {
                id("groovy")
            }
            ${mavenCentralRepository()}
            dependencies {
                constraints {
                    implementation("org.apache.groovy:groovy:${GroovySystem.version}") {
                        because("need a version of Groovy that supports the current JDK")
                    }
                }
                implementation(platform("org.spockframework:spock-bom:2.3-groovy-4.0"))
                implementation("org.spockframework:spock-core")
            }
        """
    }

    @Override
    String getContextualTestExtensionSource() {
        '''
            package acme

            import org.spockframework.runtime.extension.IAnnotationDrivenExtension
            import org.spockframework.runtime.model.SpecInfo

            class ContextualTestExtension implements IAnnotationDrivenExtension<ContextualTest> {

                @Override
                void visitSpecAnnotation(ContextualTest annotation, SpecInfo spec) {
                    spec.features.each { feature ->
                        feature.reportIterations = true
                        if (feature.parameterized) {
                            def currentNameProvider = feature.iterationNameProvider
                            feature.iterationNameProvider = {
                                def defaultName = currentNameProvider != null ? currentNameProvider.getName(it) : feature.name
                                defaultName + " [suffix]"
                            }
                        } else {
                            feature.displayName += " [suffix]"
                        }
                    }
                }
            }
        '''
    }
}
