/*
 * Copyright 2026 the original author or authors.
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

/**
 * Tests that a Spock feature without data fails the build instead of logging the warning for discovered suites that execute no tests.
 */
class Spock2NoExecutedTestsIntegrationTest extends Spock2IntegrationSpec {
    def "fails without warning when a data-driven feature has no data"() {
        given:
        groovyFile "src/test/groovy/ZeroRowsSpec.groovy", """
            import spock.lang.Specification

            class ZeroRowsSpec extends Specification {
                def "data driven"() {
                    expect:
                    value != null

                    where:
                    value << []
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests.")
        outputDoesNotContain("executed no tests")
    }
}
