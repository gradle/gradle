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

package org.gradle.api.plugins.quality.checkstyle

import org.gradle.api.plugins.quality.CodeQualityParametersFixture
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.dsl.GradleDsl

import static org.gradle.api.plugins.quality.checkstyle.CheckstylePluginMultiProjectTest.javaClassWithNewLineAtEnd
import static org.gradle.api.plugins.quality.checkstyle.CheckstylePluginMultiProjectTest.simpleCheckStyleConfig

class CheckstyleParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile "rootProject.name = 'cs'"
        file('src/main/java/Dummy.java') << javaClassWithNewLineAtEnd()
        file('config/checkstyle/checkstyle.xml') << simpleCheckStyleConfig()
    }

    private void groovyBuild() {
        buildFile """
            plugins {
                id 'java'
                id 'checkstyle'
            }
            ${mavenCentralRepository()}
        """
    }

    def "Checkstyle values are one value in two forms in the Groovy DSL"() {
        groovyBuild()
        buildFile """
            tasks.named('checkstyleMain', Checkstyle) {
                parameters.configure {
                    maxErrors = 3
                    maxWarnings = 7
                    showViolations = false
                    ignoreFailures = true
                    configProperties.put('lazy', 'yes')
                    config = resources.text.fromString('<module name="Checker"/>')
                    classpath.from('extra.jar')
                    minHeapSize = '32m'
                    enableExternalDtdLoad = true
                    reports {
                        xml.required = false
                    }
                }
                println("parameters type: " + (parameters instanceof CheckstyleParameters))
                println("eager: " + [maxErrors, maxWarnings, showViolations, ignoreFailures, isIgnoreFailures(), configProperties, config.asString(), minHeapSize.get(), enableExternalDtdLoad.get(), reports.xml.required.get()])
                println("classpath has extra: " + classpath.files*.name.contains('extra.jar'))

                maxErrors = 4
                ignoreFailures = false
                configProperties = [eager: 'set']
                configFile = file('config/checkstyle/checkstyle.xml')
                println("lazy: " + [parameters.maxErrors.get(), parameters.ignoreFailures.get(), parameters.configProperties.get(), parameters.config.get().asFile().name])

                println("same objects: " + [
                    configDirectory.is(parameters.configDirectory),
                    enableExternalDtdLoad.is(parameters.enableExternalDtdLoad),
                    javaLauncher.is(parameters.javaLauncher),
                    minHeapSize.is(parameters.minHeapSize),
                    maxHeapSize.is(parameters.maxHeapSize),
                    reports.is(parameters.reports),
                    ignoreFailuresProperty.is(parameters.ignoreFailures)
                ])
            }
            tasks.named('checkstyleMain').get()
        """

        when:
        succeeds("help")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [3, 7, false, true, true, [lazy:yes], <module name=\"Checker\"/>, 32m, true, false]")
        outputContains("classpath has extra: true")
        outputContains("lazy: [4, false, [eager:set], checkstyle.xml]")
        outputContains("same objects: [true, true, true, true, true, true, true]")
    }

    def "Checkstyle values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins {
                java
                checkstyle
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            tasks.checkstyleMain {
                parameters.configure {
                    maxErrors = 3
                    showViolations = false
                    ignoreFailures = true
                    configProperties.put("lazy", "yes")
                    reports {
                        html.required = false
                    }
                }
                val typed: CheckstyleParameters = parameters
                println("eager: " + listOf(maxErrors, isShowViolations, isIgnoreFailures, ignoreFailures, configProperties, reports.html.required.get()))
                maxWarnings = 9
                isShowViolations = true
                println("lazy: " + listOf(typed.maxWarnings.get(), typed.showViolations.get()))
            }
            tasks.checkstyleMain.get()
        """

        when:
        succeeds("help")

        then:
        outputContains("eager: [3, false, true, true, {lazy=yes}, false]")
        outputContains("lazy: [9, true]")
    }

    def "plugin defaults show in parameters as conventions and a user value wins"() {
        groovyBuild()
        buildFile """
            checkstyle {
                maxErrors = 5
                configProperties = [fromExtension: 'x']
                ignoreFailures = true
            }
            def task = tasks.checkstyleMain
            println("conventions: " + [task.parameters.maxErrors.get(), task.parameters.maxWarnings.get(), task.parameters.showViolations.get(), task.parameters.ignoreFailures.get(), task.parameters.configProperties.get()])
            println("config: " + task.parameters.config.get().asFile().name)
            println("checkstyleClasspath is configuration: " + task.checkstyleClasspath.is(configurations.checkstyle))
            checkstyle.maxErrors = 6
            println("extension change: " + task.parameters.maxErrors.get())
            task.parameters.maxErrors = 1
            checkstyle.maxErrors = 8
            println("user value: " + task.maxErrors)
            task.parameters.maxErrors.unset()
            println("after unset: " + task.maxErrors)
            task.configProperties.put('added', 'y')
            println("task configProperties: " + task.configProperties)
            println("extension configProperties: " + checkstyle.configProperties)
        """

        when:
        succeeds("help")

        then:
        outputContains("conventions: [5, ${Integer.MAX_VALUE}, true, true, [fromExtension:x]]")
        outputContains("config: checkstyle.xml")
        outputContains("checkstyleClasspath is configuration: true")
        outputContains("extension change: 6")
        outputContains("user value: 1")
        outputContains("after unset: 8")
        outputContains("task configProperties: [fromExtension:x, added:y]")
        outputContains("extension configProperties: [fromExtension:x]")
    }

    def "classpath bound to another task's output runs that task first"() {
        groovyBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputDirectory abstract DirectoryProperty getOutputDirectory()
                @TaskAction void produce() { new File(outputDirectory.get().asFile, 'marker.txt').text = 'x' }
            }
            def producer = tasks.register('producer', Producer) {
                outputDirectory = layout.buildDirectory.dir('produced')
            }
            tasks.named('checkstyleMain', Checkstyle) {
                // map() fails when it is queried before the producer completed
                parameters.classpath.from(producer.flatMap { it.outputDirectory }.map { it })
                doLast { println("classpath has produced: " + classpath.files*.name.contains('produced')) }
            }
        """

        when:
        succeeds("checkstyleMain")

        then:
        executedAndNotSkipped(":producer", ":checkstyleMain")
        outputContains("classpath has produced: true")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        groovyBuild()
        buildFile """
            tasks.named('checkstyleMain', Checkstyle) {
                parameters.configure {
                    maxWarnings = providers.gradleProperty('maxWarnings').map { it as Integer }
                    configProperties.put('key', providers.gradleProperty('maxWarnings'))
                    reports { html.required = false }
                }
                doLast { println("at execution: " + [maxWarnings, configProperties, reports.html.required.get()]) }
            }
        """

        when:
        succeeds("checkstyleMain", "--configuration-cache", "-PmaxWarnings=12")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [12, [key:12], false]")
        !file("build/reports/checkstyle/main.html").exists()
        file("build/reports/checkstyle/main.xml").exists()

        when:
        file("build/reports/checkstyle/main.xml").delete()
        succeeds("checkstyleMain", "--configuration-cache", "-PmaxWarnings=12")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [12, [key:12], false]")
        file("build/reports/checkstyle/main.xml").exists()
    }

    def "input names of a Checkstyle task are those of Gradle 9"() {
        groovyBuild()
        buildFile """
            ${CodeQualityParametersFixture.NAMES}
            tasks.register('printNames') {
                def t = tasks.named('checkstyleMain').get()
                doLast { println("NAMES checkstyleMain: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES checkstyleMain: file:checkstyleClasspath,file:classpath,file:config.inputFiles,file:configDirectory,file:source,output:reports.enabledReports.html.outputLocation,output:reports.enabledReports.xml.outputLocation,value:config,value:config.inputProperties,value:configProperties,value:enableExternalDtdLoad,value:ignoreFailures,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:maxErrors,value:maxHeapSize,value:maxWarnings,value:minHeapSize,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required,value:reports.enabledReports.xml,value:reports.enabledReports.xml.displayName,value:reports.enabledReports.xml.name,value:reports.enabledReports.xml.outputType,value:reports.enabledReports.xml.required")
    }
}
