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

package org.gradle.api.plugins.quality.codenarc

import org.gradle.api.plugins.quality.CodeQualityParametersFixture
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.dsl.GradleDsl

class CodeNarcParametersIntegrationTest extends AbstractIntegrationSpec implements CodeNarcTestFixture {

    def setup() {
        settingsFile "rootProject.name = 'cn'"
        writeRuleFile()
        file("src/main/groovy/org/gradle/Class2.groovy") << "package org.gradle; class Class2 { }"
    }

    private void groovyBuild() {
        buildFile """
            plugins {
                id 'groovy'
                id 'codenarc'
            }
            ${mavenCentralRepository()}
            dependencies {
                implementation localGroovy()
            }
        """
    }

    def "CodeNarc values are one value in two forms in the Groovy DSL"() {
        groovyBuild()
        buildFile """
            tasks.named('codenarcMain', CodeNarc) {
                parameters.configure {
                    maxPriority1Violations = 1
                    maxPriority2Violations = 2
                    maxPriority3Violations = 3
                    ignoreFailures = true
                    compilationClasspath.from('extra.jar')
                    config = resources.text.fromString('<ruleset/>')
                    maxHeapSize = '128m'
                    reports {
                        xml.required = true
                    }
                }
                println("parameters type: " + (parameters instanceof CodeNarcParameters))
                println("eager: " + [maxPriority1Violations, maxPriority2Violations, maxPriority3Violations, ignoreFailures, config.asString(), maxHeapSize.get(), reports.xml.required.get()])
                println("compilationClasspath has extra: " + compilationClasspath.files*.name.contains('extra.jar'))

                maxPriority2Violations = 20
                configFile = file('config/codenarc/codenarc.xml')
                println("lazy: " + [parameters.maxPriority2Violations.get(), parameters.config.get().asFile().name])
                println("same objects: " + [reports.is(parameters.reports), javaLauncher.is(parameters.javaLauncher)])
            }
            tasks.named('codenarcMain').get()
        """

        when:
        succeeds("help")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [1, 2, 3, true, <ruleset/>, 128m, true]")
        outputContains("compilationClasspath has extra: true")
        outputContains("lazy: [20, codenarc.xml]")
        outputContains("same objects: [true, true]")
    }

    def "CodeNarc values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins {
                groovy
                codenarc
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            tasks.codenarcMain {
                parameters.configure {
                    maxPriority1Violations = 4
                    ignoreFailures = true
                    reports {
                        html.required = false
                    }
                }
                val typed: CodeNarcParameters = parameters
                println("eager: " + listOf(maxPriority1Violations, ignoreFailures, reports.html.required.get()))
                maxPriority3Violations = 30
                println("lazy: " + typed.maxPriority3Violations.get())
            }
            tasks.codenarcMain.get()
        """

        when:
        succeeds("help")

        then:
        outputContains("eager: [4, true, false]")
        outputContains("lazy: 30")
    }

    def "plugin defaults show in parameters as conventions and a user value wins"() {
        groovyBuild()
        buildFile """
            codenarc {
                maxPriority1Violations = 5
                ignoreFailures = true
            }
            def task = tasks.codenarcMain
            println("conventions: " + [task.parameters.maxPriority1Violations.get(), task.parameters.maxPriority2Violations.get(), task.parameters.ignoreFailures.get()])
            println("config: " + task.parameters.config.get().asFile().name)
            println("codenarcClasspath is configuration: " + task.codenarcClasspath.is(configurations.codenarc))
            println("compilationClasspath is source set's: " + task.compilationClasspath.is(sourceSets.main.compileClasspath))
            task.parameters.maxPriority1Violations = 1
            codenarc.maxPriority1Violations = 8
            println("user value: " + task.maxPriority1Violations)
            task.parameters.maxPriority1Violations.unset()
            println("after unset: " + task.maxPriority1Violations)

        """

        when:
        succeeds("help")

        then:
        outputContains("conventions: [5, 0, true]")
        outputContains("config: codenarc.xml")
        outputContains("codenarcClasspath is configuration: true")
        outputContains("compilationClasspath is source set's: true")
        outputContains("user value: 1")
        outputContains("after unset: 8")
    }

    def "compilation classpath bound to another task's output runs that task first"() {
        groovyBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputDirectory abstract DirectoryProperty getOutputDirectory()
                @TaskAction void produce() { new File(outputDirectory.get().asFile, 'marker.txt').text = 'x' }
            }
            def producer = tasks.register('producer', Producer) {
                outputDirectory = layout.buildDirectory.dir('produced')
            }
            tasks.named('codenarcMain', CodeNarc) {
                // map() fails when it is queried before the producer completed
                parameters.compilationClasspath.from(producer.flatMap { it.outputDirectory }.map { it })
                doLast { println("compilationClasspath has produced: " + compilationClasspath.files*.name.contains('produced')) }
            }
        """

        when:
        succeeds("codenarcMain")

        then:
        executedAndNotSkipped(":producer", ":codenarcMain")
        outputContains("compilationClasspath has produced: true")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        groovyBuild()
        buildFile """
            tasks.named('codenarcMain', CodeNarc) {
                parameters.configure {
                    maxPriority3Violations = providers.gradleProperty('max').map { it as Integer }
                    reports {
                        html.required = false
                        xml.required = true
                    }
                }
                doLast { println("at execution: " + [maxPriority3Violations, reports.xml.required.get()]) }
            }
        """

        when:
        succeeds("codenarcMain", "--configuration-cache", "-Pmax=12")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [12, true]")
        report("main", "xml").exists()
        !report("main").exists()

        when:
        report("main", "xml").delete()
        succeeds("codenarcMain", "--configuration-cache", "-Pmax=12")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [12, true]")
        report("main", "xml").exists()
    }

    def "input names of a CodeNarc task are those of Gradle 9"() {
        groovyBuild()
        buildFile """
            ${CodeQualityParametersFixture.NAMES}
            tasks.register('printNames') {
                def t = tasks.named('codenarcMain').get()
                doLast { println("NAMES codenarcMain: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES codenarcMain: file:codenarcClasspath,file:compilationClasspath,file:config.inputFiles,file:source,output:reports.enabledReports.html.outputLocation,value:config,value:config.inputProperties,value:ignoreFailures,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:maxHeapSize,value:maxPriority1Violations,value:maxPriority2Violations,value:maxPriority3Violations,value:minHeapSize,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required")
    }
}
