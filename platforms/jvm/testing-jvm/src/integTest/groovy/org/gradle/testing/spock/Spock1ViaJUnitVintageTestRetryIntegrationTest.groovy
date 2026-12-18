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

import static org.gradle.testing.fixture.JUnitCoverage.LATEST_JUNIT5_VERSION

/**
 * Retry of Spock 1 tests that run with the JUnit Vintage engine on the JUnit Platform.
 *
 * <p>There are no tests here for specifications whose tests are renamed by an extension, and for specifications that only have tests inherited from a library.
 * The JUnit Vintage engine does not run such Spock 1 specifications, whether their tests are retried or not.</p>
 */
class Spock1ViaJUnitVintageTestRetryIntegrationTest extends AbstractSpock1TestRetryIntegrationTest {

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
            dependencies {
                // JUnit 6 does not run on Java 11
                testRuntimeOnly(platform("org.junit:junit-bom:${LATEST_JUNIT5_VERSION}"))
                testRuntimeOnly("org.junit.vintage:junit-vintage-engine")
                testRuntimeOnly("org.junit.platform:junit-platform-launcher")
            }

            test {
                useJUnitPlatform()
            }
        """
    }
}
