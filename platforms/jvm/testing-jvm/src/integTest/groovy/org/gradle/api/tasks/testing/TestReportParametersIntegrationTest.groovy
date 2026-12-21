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

package org.gradle.api.tasks.testing

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

import static org.gradle.testing.fixture.JUnitCoverage.LATEST_JUNIT4_VERSION

class TestReportParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        file("src/test/java/SomeTest.java") << """
            import org.junit.Test;
            public class SomeTest {
                @Test public void ok() { }
            }
        """
    }

    private static String junitSetup(String plugins = "id 'java'") {
        """
            plugins { ${plugins} }
            ${mavenCentralRepository()}
            dependencies { testImplementation 'junit:junit:${LATEST_JUNIT4_VERSION}' }
        """
    }

    def "TestReport values are one value in two forms in the Groovy DSL and testResults from a task output gives the dependency"() {
        buildFile """
            ${junitSetup()}
            tasks.register('testReport', TestReport) {
                parameters.configure {
                    destinationDirectory = layout.buildDirectory.dir('first')
                    testResults.from(tasks.named('test', Test))
                }
                println("parameters type: " + (parameters instanceof TestReportParameters))
                println("destinationDirectory same: " + destinationDirectory.is(parameters.destinationDirectory))
                println("testResults same: " + testResults.is(parameters.testResults))
                println("customHtmlReportEntries same: " + customHtmlReportEntries.is(parameters.customHtmlReportEntries))
                destinationDirectory = layout.buildDirectory.dir('all-tests')
                println("destinationDirectory lazy: " + parameters.destinationDirectory.get().asFile.name)
            }
        """

        when:
        succeeds("testReport")

        then:
        executedAndNotSkipped(":test", ":testReport")
        outputContains("parameters type: true")
        outputContains("destinationDirectory same: true")
        outputContains("testResults same: true")
        outputContains("customHtmlReportEntries same: true")
        outputContains("destinationDirectory lazy: all-tests")
        file("build/all-tests/index.html").exists()
        !file("build/first").exists()
    }

    def "TestReport values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }
            ${mavenCentralRepository(org.gradle.test.fixtures.dsl.GradleDsl.KOTLIN)}
            dependencies { testImplementation("junit:junit:${LATEST_JUNIT4_VERSION}") }
            tasks.register<TestReport>("testReport") {
                parameters.configure {
                    destinationDirectory = layout.buildDirectory.dir("all-tests")
                    testResults.from(tasks.test)
                    customHtmlReportEntries { }
                }
                val typed: TestReportParameters = parameters
                println("destinationDirectory same: " + (destinationDirectory === typed.destinationDirectory))
                println("testResults eager: " + testResults.from.size)
            }
        """

        when:
        succeeds("testReport")

        then:
        executedAndNotSkipped(":test", ":testReport")
        outputContains("destinationDirectory same: true")
        outputContains("testResults eager: 1")
        file("build/all-tests/index.html").exists()
    }

    def "TestReport values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            ${junitSetup()}
            tasks.register('testReport', TestReport) {
                parameters.destinationDirectory = layout.buildDirectory.dir(providers.gradleProperty('reportDir'))
                parameters.testResults.from(tasks.named('test', Test))
            }
        """

        when:
        succeeds("testReport", "--configuration-cache", "-PreportDir=cc-report")

        then:
        configurationCache.assertStateStored()
        file("build/cc-report/index.html").exists()

        when:
        file("build/cc-report").deleteDir()
        succeeds("testReport", "--configuration-cache", "-PreportDir=cc-report")

        then:
        configurationCache.assertStateLoaded()
        file("build/cc-report/index.html").exists()
    }

    def "outputPerTestCase of the JUnit XML report has no lazy form: parameters returns the reports of the task"() {
        buildFile """
            ${junitSetup()}
            tasks.named('test', Test) {
                println("reports same: " + reports.is(parameters.reports))
                parameters.reports.junitXml.outputPerTestCase = true
                println("outputPerTestCase eager: " + reports.junitXml.outputPerTestCase)
                println("outputPerTestCase lazy type: " + parameters.reports.junitXml.outputPerTestCase.getClass().name)
                parameters.reports { junitXml.mergeReruns = true }
                println("mergeReruns eager: " + reports.junitXml.mergeReruns.get())
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("reports same: true")
        outputContains("outputPerTestCase eager: true")
        outputContains("outputPerTestCase lazy type: java.lang.Boolean")
        outputContains("mergeReruns eager: true")
    }

    def "input and output names of a TestReport task are those of Gradle 9"() {
        buildFile """
            import org.gradle.internal.properties.PropertyVisitor
            import org.gradle.internal.properties.bean.PropertyWalker
            import org.gradle.internal.reflect.validation.TypeValidationContext

            def names = { Task task ->
                def result = new TreeSet<String>()
                def visitor = [
                    visitInputFileProperty: { String n, Object... rest -> result << "file:" + n },
                    visitInputProperty: { String n, Object... rest -> result << "value:" + n },
                    visitOutputFileProperty: { String n, Object... rest -> result << "output:" + n },
                    visitDestroyableProperty: { Object v -> result << "destroys" },
                    visitLocalStateProperty: { Object v -> result << "localState" },
                    visitServiceReference: { String n, Object... rest -> result << "service:" + n },
                    visitIgnoredLazyBackedProperty: { String n, Object v -> }
                ] as PropertyVisitor
                services.get(PropertyWalker).visitProperties(task, TypeValidationContext.NOOP, visitor)
                result
            }
            tasks.register('testReport', TestReport) { destinationDirectory = layout.buildDirectory.dir('tr'); testResults.from('x') }
            tasks.register('printNames') {
                def t = tasks.named('testReport').get()
                doLast { println("NAMES testReport: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES testReport: file:testResults,output:destinationDirectory')
    }
}
