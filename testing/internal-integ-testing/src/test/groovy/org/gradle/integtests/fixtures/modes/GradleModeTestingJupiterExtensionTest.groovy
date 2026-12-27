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

package org.gradle.integtests.fixtures.modes

import org.gradle.test.fixtures.lifecycle.Rule
import org.gradle.util.SetSystemProperties
import org.junit.platform.launcher.core.LauncherFactory
import org.junit.platform.launcher.listeners.SummaryGeneratingListener
import org.junit.platform.launcher.listeners.TestExecutionSummary
import spock.lang.Specification

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request

class GradleModeTestingJupiterExtensionTest extends Specification {
    @Rule SetSystemProperties systemProperties = new SetSystemProperties()

    private static TestExecutionSummary run(String executer, String source, String classAnnotation = "") {
        System.setProperty("org.gradle.integtest.executer", executer)
        def loader = new GroovyClassLoader(GradleModeTestingJupiterExtensionTest.classLoader)
        loader.parseClass("""
            import org.gradle.integtests.fixtures.modes.*
            import org.junit.jupiter.api.*
            import org.junit.jupiter.api.extension.ExtendWith

            @ExtendWith(GradleModeTestingJupiterExtension)
            $classAnnotation
            class Sample {
                $source
            }
        """)
        def listener = new SummaryGeneratingListener()
        LauncherFactory.create().execute(request().selectors(selectClass(loader.loadClass("Sample"))).build(), listener)
        listener.summary
    }

    def "passes a to-be-fixed test that fails as expected"() {
        when:
        def result = run("configCache", '''
            @ToBeFixedForConfigurationCache
            @Test void test() { throw new IllegalStateException("boom") }
        ''')

        then:
        result.testsSucceededCount == 1
        result.totalFailureCount == 0
    }

    def "fails a to-be-fixed test that succeeds"() {
        when:
        def result = run("configCache", '''
            @ToBeFixedForConfigurationCache
            @Test void test() {}
        ''')

        then:
        result.testsFailedCount == 1
        result.failures[0].exception instanceof ToBeFixedUnexpectedSuccessException
    }

    def "keeps a to-be-fixed test that aborts skipped"() {
        when:
        def result = run("configCache", '''
            @ToBeFixedForConfigurationCache
            @Test void test() { Assumptions.assumeTrue(false) }
        ''')

        then:
        result.testsAbortedCount == 1
        result.totalFailureCount == 0
    }

    def "skips a test that is #annotation"() {
        when:
        def result = run("configCache", """
            $annotation
            @Test void test() { throw new IllegalStateException("boom") }
        """)

        then:
        result.testsAbortedCount == 1
        result.totalFailureCount == 0

        where:
        annotation << ['@ToBeFixedForConfigurationCache(skipBecause = "hangs")', '@UnsupportedWithConfigurationCache']
    }

    def "honours an annotation on the test class"() {
        when:
        def result = run("configCache", '''
            @Test void test() { throw new IllegalStateException("boom") }
        ''', "@ToBeFixedForConfigurationCache")

        then:
        result.testsSucceededCount == 1
    }

    def "ignores the annotations when the mode is not active"() {
        when:
        def result = run("embedded", '''
            @ToBeFixedForConfigurationCache
            @Test void failing() { throw new IllegalStateException("boom") }

            @UnsupportedWithConfigurationCache
            @Test void passing() {}
        ''')

        then:
        result.testsFailedCount == 1
        result.testsSucceededCount == 1
    }
}
