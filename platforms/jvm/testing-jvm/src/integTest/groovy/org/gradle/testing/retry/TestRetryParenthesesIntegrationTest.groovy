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

package org.gradle.testing.retry

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.versions.KotlinGradlePluginVersions
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.JdkVersionTestPreconditions

import static org.gradle.testing.fixture.JUnitCoverage.LATEST_JUNIT4_VERSION
import static org.gradle.testing.fixture.JUnitCoverage.LATEST_JUPITER_VERSION
import static org.gradle.testing.fixture.JUnitCoverage.LATEST_PLATFORM_VERSION
import static org.gradle.testing.fixture.JUnitCoverage.LATEST_VINTAGE_VERSION

/**
 * Retrying tests whose reported names contain parentheses, which are otherwise used to tell a method name from its parameters.
 */
@Requires(
    value = JdkVersionTestPreconditions.KotlinSupportedJdk,
    reason = "Kotlin is used to declare test methods with parentheses in their name"
)
class TestRetryParenthesesIntegrationTest extends AbstractIntegrationSpec implements TestAttemptsFixture {

    def setup() {
        buildFile << """
            plugins {
                id("org.jetbrains.kotlin.jvm") version "${new KotlinGradlePluginVersions().latest}"
            }

            ${mavenCentralRepository()}

            dependencies {
                testRuntimeOnly("org.junit.platform:junit-platform-launcher:${LATEST_PLATFORM_VERSION}")
            }

            test {
                useJUnitPlatform()
                retry.maxRetries = 2
            }
        """
        writeAttemptsClass()
    }

    def "retries JUnit Jupiter test with parentheses in its name"() {
        given:
        jupiter()
        file("src/test/kotlin/acme/Test1.kt") << """
            package acme

            import org.junit.jupiter.api.Test

            class Test1 {
                @Test
                fun `test that contains (parentheses)`() {
                    Attempts.failUntil("test", 2)
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("test") == 2
    }

    def "retries parameterized JUnit Jupiter test with parentheses in its name"() {
        given:
        jupiter()
        file("src/test/kotlin/acme/Test2.kt") << """
            package acme

            import org.junit.jupiter.params.ParameterizedTest
            import org.junit.jupiter.params.provider.Arguments
            import org.junit.jupiter.params.provider.MethodSource

            class Test2 {
                @ParameterizedTest
                @MethodSource("data")
                fun `test that contains (parentheses)`(a: Int, b: Int) {
                    assert(a == b)
                    Attempts.failUntil("test", 2)
                }

                companion object {
                    @JvmStatic
                    fun data() = listOf(
                        Arguments.of(1, 1)
                    )
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("test") == 2
    }

    def "retries JUnitParams test #description"() {
        given:
        buildFile << """
            dependencies {
                testImplementation("junit:junit:${LATEST_JUNIT4_VERSION}")
                testImplementation("pl.pragmatists:JUnitParams:1.1.1")
                testRuntimeOnly("org.junit.vintage:junit-vintage-engine:${LATEST_VINTAGE_VERSION}")
            }
        """
        file("src/test/kotlin/acme/Test1.kt") << """
            package acme

            import junitparams.*
            import junitparams.naming.*
            import org.junit.Test
            import org.junit.runner.RunWith

            @RunWith(JUnitParamsRunner::class)
            class Test1 {
                @Test
                @Parameters("1, true")
                ${testCaseName}
                fun test(foo: Int, bar: Boolean) {
                    assert(foo != 0)
                    assert(bar)
                    Attempts.failUntil("test", 2)
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("test") == 2

        where:
        description                | testCaseName
        "with its default name"    | ''
        "with a custom name"       | '@TestCaseName("{method}[{index}: {method}({0})={1}]")'
    }

    private void jupiter() {
        buildFile << """
            dependencies {
                testImplementation("org.junit.jupiter:junit-jupiter:${LATEST_JUPITER_VERSION}")
            }
        """
    }
}
