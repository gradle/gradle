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

package org.gradle.testing.jacoco.plugins

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.testing.jacoco.plugins.fixtures.JacocoCoverage
import org.gradle.testing.jacoco.plugins.fixtures.JavaProjectUnderTest

class JacocoReportParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        JacocoCoverage.assumeDefaultJacocoWorksOnCurrentJdk()
        settingsFile "rootProject.name = 'root'"
    }

    private void javaProject() {
        new JavaProjectUnderTest(testDirectory).writeBuildScript().writeSourceFiles()
    }

    def "report task values are one value in two forms in the Groovy DSL"() {
        javaProject()
        buildFile << """
            tasks.named('jacocoTestReport', JacocoReport) {
                parameters.configure {
                    jacocoClasspath.setFrom('jacoco.jar')
                    executionData.from('extra.exec')
                    sourceDirectories.from('extraSrc')
                    classDirectories.from('extraClasses')
                    additionalClassDirs.from('moreClasses')
                    additionalSourceDirs.from('moreSrc')
                    sourceEncoding = 'ISO-8859-1'
                    reports {
                        xml.required = true
                    }
                }
                println("parameters type: " + (parameters instanceof JacocoReportParameters))
                println("eager: " + [jacocoClasspath.files*.name, executionData.files*.name.contains('extra.exec'), sourceDirectories.files*.name.contains('extraSrc'), classDirectories.files*.name.contains('extraClasses'), additionalClassDirs.files*.name, additionalSourceDirs.files*.name, sourceEncoding.get(), reports.xml.required.get()])

                jacocoClasspath = files('other.jar')
                println("lazy: " + parameters.jacocoClasspath.files*.name)
                println("same objects: " + [executionData, sourceDirectories, classDirectories, additionalClassDirs, additionalSourceDirs, sourceEncoding, reportProjectName, reports].withIndex().collect { v, i ->
                    v.is([parameters.executionData, parameters.sourceDirectories, parameters.classDirectories, parameters.additionalClassDirs, parameters.additionalSourceDirs, parameters.sourceEncoding, parameters.reportProjectName, parameters.reports][i])
                })
                println("report project name: " + parameters.reportProjectName.get())
            }
            tasks.named('jacocoTestReport').get()
        """

        when:
        succeeds("help")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [[jacoco.jar], true, true, true, [moreClasses], [moreSrc], ISO-8859-1, true]")
        outputContains("lazy: [other.jar]")
        outputContains("same objects: [true, true, true, true, true, true, true, true]")
        outputContains("report project name: root")
    }

    def "violation rules are one value in two forms in the Groovy DSL"() {
        javaProject()
        buildFile << """
            tasks.named('jacocoTestCoverageVerification', JacocoCoverageVerification) {
                parameters.configure {
                    violationRules {
                        failOnViolation = false
                        rule {
                            element = 'CLASS'
                            limit { minimum = 0.5 }
                        }
                    }
                }
                println("parameters type: " + (parameters instanceof JacocoCoverageVerificationParameters))
                println("eager: " + [violationRules.failOnViolation, violationRules.rules*.element, violationRules.rules*.limits*.minimum])

                violationRules {
                    failOnViolation = true
                    rule { includes = ['org.*'] }
                }
                def rules = parameters.violationRules.rules.get()
                println("lazy: " + [parameters.violationRules.failOnViolation.get(), rules.size(), rules[1].includes])
                try {
                    violationRules.rules.add(rules[0])
                } catch (UnsupportedOperationException e) {
                    println("eager rules are unmodifiable")
                }
            }
            tasks.named('jacocoTestCoverageVerification').get()
        """

        when:
        succeeds("help")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [false, [CLASS], [[0.5]]]")
        outputContains("lazy: [true, 2, [org.*]]")
        outputContains("eager rules are unmodifiable")
    }

    def "report and verification values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins {
                java
                jacoco
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            tasks.jacocoTestReport {
                parameters.configure {
                    sourceEncoding = "UTF-16"
                    additionalClassDirs.from("moreClasses")
                    reports {
                        csv.required = true
                    }
                }
                val typed: JacocoReportParameters = parameters
                println("report eager: " + listOf(sourceEncoding.get(), additionalClassDirs.files.map { it.name }, reports.csv.required.get()))
                jacocoClasspath = files("k.jar")
                println("report lazy: " + typed.jacocoClasspath.files.map { it.name })
            }
            tasks.jacocoTestCoverageVerification {
                parameters.configure {
                    violationRules {
                        failOnViolation = false
                        rule {
                            limit { minimum = "0.7".toBigDecimal() }
                        }
                    }
                }
                val typed: JacocoCoverageVerificationParameters = parameters
                println("verification eager: " + listOf(violationRules.isFailOnViolation, violationRules.rules.map { rule -> rule.limits.map { it.minimum } }))
                violationRules { isFailOnViolation = true }
                println("verification lazy: " + typed.violationRules.failOnViolation.get())
            }
            tasks.jacocoTestReport.get()
            tasks.jacocoTestCoverageVerification.get()
        """

        when:
        succeeds("help")

        then:
        outputContains("report eager: [UTF-16, [moreClasses], true]")
        outputContains("report lazy: [k.jar]")
        outputContains("verification eager: [false, [[0.7]]]")
        outputContains("verification lazy: true")
    }

    def "plugin defaults show in parameters as conventions and a user value wins"() {
        javaProject()
        buildFile << """
            def report = tasks.named('jacocoTestReport', JacocoReport).get()
            def verification = tasks.named('jacocoTestCoverageVerification', JacocoCoverageVerification).get()
            println("conventions: " + [report.jacocoClasspath.is(configurations.jacocoAnt), verification.jacocoClasspath.is(configurations.jacocoAnt), report.parameters.reports.html.required.get(), verification.parameters.violationRules.failOnViolation.get()])
            report.jacocoClasspath = files('user.jar')
            println("user value: " + report.parameters.jacocoClasspath.files*.name)

            def bare = tasks.register('bareReport', JacocoReport).get()
            println("other report task: " + [bare.jacocoClasspath.is(configurations.jacocoAnt)])
        """

        when:
        succeeds("help")

        then:
        outputContains("conventions: [true, true, true, true]")
        outputContains("user value: [user.jar]")
        outputContains("other report task: [true]")
    }

    def "a classpath bound to another task's output runs that task first"() {
        javaProject()
        buildFile << """
            abstract class Producer extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction void produce() { outputFile.get().asFile.text = 'x' }
            }
            def producer = tasks.register('producer', Producer) {
                outputFile = layout.buildDirectory.file('extra.jar')
            }
            tasks.named('jacocoTestReport', JacocoReport) {
                // map() fails when it is queried before the producer completed
                parameters.jacocoClasspath.from(producer.flatMap { it.outputFile }.map { it })
            }
            tasks.named('jacocoTestCoverageVerification', JacocoCoverageVerification) {
                parameters.violationRules.failOnViolation = producer.flatMap { it.outputFile }.map { it.asFile.text == 'x' }
            }
        """

        when:
        succeeds("jacocoTestReport", "jacocoTestCoverageVerification", "--dry-run")

        then:
        result.output.indexOf(":producer SKIPPED") < result.output.indexOf(":jacocoTestReport SKIPPED")
        result.output.indexOf(":producer SKIPPED") < result.output.indexOf(":jacocoTestCoverageVerification SKIPPED")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        javaProject()
        buildFile << """
            tasks.named('jacocoTestReport', JacocoReport) {
                parameters.configure {
                    sourceEncoding = providers.gradleProperty('encoding')
                    reports {
                        xml.required = true
                        html.required = false
                    }
                }
                doLast { println("report at execution: " + sourceEncoding.get()) }
            }
            tasks.named('jacocoTestCoverageVerification', JacocoCoverageVerification) {
                parameters.configure {
                    violationRules {
                        failOnViolation = true
                        rule {
                            limit { minimum = 0.5 }
                        }
                    }
                }
                doLast { println("rules at execution: " + violationRules.rules*.limits*.minimum) }
            }
        """

        when:
        succeeds("test", "jacocoTestReport", "jacocoTestCoverageVerification", "--configuration-cache", "-Pencoding=UTF-8")

        then:
        configurationCache.assertStateStored()
        executedAndNotSkipped(":jacocoTestReport", ":jacocoTestCoverageVerification")
        outputContains("report at execution: UTF-8")
        outputContains("rules at execution: [[0.5]]")
        file("build/reports/jacoco/test/jacocoTestReport.xml").exists()
        !file("build/reports/jacoco/test/html").exists()

        when:
        file("build/reports/jacoco/test/jacocoTestReport.xml").delete()
        succeeds("test", "jacocoTestReport", "jacocoTestCoverageVerification", "--configuration-cache", "-Pencoding=UTF-8", "--rerun-tasks")

        then:
        configurationCache.assertStateLoaded()
        executedAndNotSkipped(":jacocoTestReport", ":jacocoTestCoverageVerification")
        outputContains("report at execution: UTF-8")
        outputContains("rules at execution: [[0.5]]")
        file("build/reports/jacoco/test/jacocoTestReport.xml").exists()
    }

    def "input names of the report tasks are those of Gradle 9"() {
        javaProject()
        buildFile << """
            jacocoTestCoverageVerification {
                violationRules { rule { limit { minimum = 0.5 } } }
            }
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
            tasks.register('printNames') {
                def ts = ['jacocoTestReport', 'jacocoTestCoverageVerification'].collect { tasks.named(it).get() }
                doLast { ts.each { t -> println("NAMES \${t.name}: " + names(t).join(',')) } }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES jacocoTestReport: file:additionalClassDirs,file:additionalSourceDirs,file:classDirectories,file:executionData,file:jacocoClasspath,file:sourceDirectories,output:reports.enabledReports.html.outputLocation,value:reportProjectName,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required,value:sourceEncoding")
        outputContains("NAMES jacocoTestCoverageVerification: file:additionalClassDirs,file:additionalSourceDirs,file:classDirectories,file:executionData,file:jacocoClasspath,file:sourceDirectories,output:dummyOutputFile,value:sourceEncoding,value:violationRules,value:violationRules.failOnViolation,value:violationRules.rules")
    }
}
