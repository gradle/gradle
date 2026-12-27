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

package org.gradle.test.fixtures.file

import org.gradle.test.fixtures.lifecycle.FixtureContext
import org.junit.AssumptionViolatedException
import org.opentest4j.TestAbortedException
import spock.lang.Specification

class TestNameTestDirectoryProviderTest extends Specification {
    def provider = new TestNameTestDirectoryProvider(TestNameTestDirectoryProviderTest)

    def "names the directory after the test and deletes it after a passing test"() {
        def context = FixtureContext.forTest(TestNameTestDirectoryProviderTest, "some test", null)

        when:
        provider.before(context)
        def dir = provider.createDir("sub")

        then:
        dir.parentFile.parentFile.name == "some_test"
        dir.parentFile.parentFile.parentFile.name == "TestNameTes.Test"

        when:
        provider.after(context, null)

        then:
        !dir.parentFile.exists()
    }

    def "keeps the directory of a failed test"() {
        def context = FixtureContext.forTest(TestNameTestDirectoryProviderTest, "failing", null)

        when:
        provider.before(context)
        def dir = provider.testDirectory
        provider.after(context, new RuntimeException())

        then:
        dir.exists()

        cleanup:
        dir.forceDeleteDir()
    }

    def "deletes the directory of a skipped test"() {
        def context = FixtureContext.forTest(TestNameTestDirectoryProviderTest, "skipped", null)

        when:
        provider.before(context)
        def dir = provider.testDirectory
        provider.after(context, abort)

        then:
        !dir.exists()

        where:
        abort << [new TestAbortedException(), new AssumptionViolatedException("skipped")]
    }

    def "keeps the directory when cleanup is suppressed"() {
        def context = FixtureContext.forTest(TestNameTestDirectoryProviderTest, "suppressed", null)

        when:
        provider.before(context)
        def dir = provider.testDirectory
        provider.suppressCleanup()
        provider.after(context, null)

        then:
        dir.exists()

        cleanup:
        dir.forceDeleteDir()
    }

    def "names a directory around the whole test class after the provider class"() {
        def context = FixtureContext.forClass(TestNameTestDirectoryProviderTest)

        when:
        provider.before(context)
        def dir = provider.testDirectory
        provider.after(context, null)

        then:
        dir.parentFile.name == "TestNameTes.ider"
        !dir.exists()
    }
}
