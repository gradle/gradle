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

package org.gradle.api.plugins.quality.pmd

import org.gradle.api.plugins.quality.CodeQualityParametersFixture
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.dsl.GradleDsl

class PmdParametersIntegrationTest extends AbstractIntegrationSpec {

    private static final String RULE_SET = '''<?xml version="1.0"?>
<ruleset name="Custom" xmlns="http://pmd.sourceforge.net/ruleset/2.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://pmd.sourceforge.net/ruleset/2.0.0 https://pmd.sourceforge.io/ruleset_2_0_0.xsd">
    <description>Custom</description>
    <rule ref="category/java/errorprone.xml/EmptyCatchBlock"/>
</ruleset>
'''

    def setup() {
        settingsFile "rootProject.name = 'pm'"
        file("src/main/java/org/gradle/Class1.java") << "package org.gradle; public class Class1 { public boolean is() { return true; } }"
    }

    private void groovyBuild() {
        buildFile """
            plugins {
                id 'java'
                id 'pmd'
            }
            ${mavenCentralRepository()}
        """
    }

    def "Pmd values are one value in two forms in the Groovy DSL"() {
        groovyBuild()
        buildFile """
            tasks.named('pmdMain', Pmd) {
                parameters.configure {
                    ruleSets = ['category/java/bestpractices.xml']
                    ruleSetConfig = resources.text.fromString('<ruleset/>')
                    ruleSetFiles.from('rules.xml')
                    consoleOutput = true
                    classpath.from('extra.jar')
                    maxFailures = 3
                    rulesMinimumPriority = 2
                    incrementalAnalysis = false
                    threads = 4
                    ignoreFailures = true
                    reports {
                        html.required = false
                    }
                }
                println("parameters type: " + (parameters instanceof PmdParameters))
                println("eager: " + [ruleSets, ruleSetConfig.asString(), ruleSetFiles.files*.name, consoleOutput, maxFailures.get(), rulesMinimumPriority.get(), incrementalAnalysis.get(), threads.get(), ignoreFailures, reports.html.required.get()])
                println("classpath has extra: " + classpath.files*.name.contains('extra.jar'))

                ruleSets = ['category/java/errorprone.xml']
                ruleSets.add('category/java/design.xml')
                consoleOutput = false
                ruleSetConfig = null
                println("lazy: " + [parameters.ruleSets.get(), parameters.consoleOutput.get(), parameters.ruleSetConfig.present])
                println("same objects: " + [maxFailures.is(parameters.maxFailures), rulesMinimumPriority.is(parameters.rulesMinimumPriority), incrementalAnalysis.is(parameters.incrementalAnalysis), threads.is(parameters.threads), reports.is(parameters.reports)])
            }
            tasks.named('pmdMain').get()
        """

        when:
        succeeds("help")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [[category/java/bestpractices.xml], <ruleset/>, [rules.xml], true, 3, 2, false, 4, true, false]")
        outputContains("classpath has extra: true")
        outputContains("lazy: [[category/java/errorprone.xml, category/java/design.xml], false, false]")
        outputContains("same objects: [true, true, true, true, true]")
    }

    def "Pmd values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins {
                java
                pmd
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            tasks.pmdMain {
                parameters.configure {
                    ruleSets = listOf("category/java/bestpractices.xml")
                    consoleOutput = true
                    threads = 2
                    reports {
                        xml.required = false
                    }
                }
                val typed: PmdParameters = parameters
                println("eager: " + listOf(ruleSets, isConsoleOutput, threads.get(), reports.xml.required.get()))
                ruleSets = listOf("category/java/design.xml")
                println("lazy: " + typed.ruleSets.get())
            }
            tasks.pmdMain.get()
        """

        when:
        succeeds("help")

        then:
        outputContains("eager: [[category/java/bestpractices.xml], true, 2, false]")
        outputContains("lazy: [category/java/design.xml]")
    }

    def "plugin defaults show in parameters as conventions and a user value wins"() {
        groovyBuild()
        buildFile """
            pmd {
                ruleSets = ['category/java/errorprone.xml']
                consoleOutput = true
                maxFailures = 7
            }
            def task = tasks.pmdMain
            println("conventions: " + [task.parameters.ruleSets.get(), task.parameters.consoleOutput.get(), task.parameters.maxFailures.get(), task.parameters.threads.get()])
            println("pmdClasspath is configuration: " + task.pmdClasspath.is(configurations.pmd))
            println("ruleSetFiles is extension's: " + task.ruleSetFiles.is(pmd.ruleSetFiles))
            task.parameters.ruleSets.append('category/java/design.xml')
            println("after lazy append: " + task.ruleSets)
            task.parameters.ruleSets.unset()
            task.parameters.ruleSets.add('category/java/design.xml')
            println("after lazy add: " + task.ruleSets)
            task.parameters.ruleSets.unset()
            pmd.ruleSets = ['category/java/bestpractices.xml']
            println("after unset and extension change: " + task.ruleSets)
            task.consoleOutput = false
            pmd.consoleOutput = true
            println("user value: " + task.parameters.consoleOutput.get())
        """
        settingsFile """
            include 'bare'
        """
        buildFile "bare/build.gradle", """
            def custom = tasks.register('custom', Pmd).get()
            println("bare task: " + [custom.ruleSets, custom.consoleOutput, custom.classpath, custom.ruleSetConfig])
            custom.parameters.ruleSets.add('category/java/design.xml')
            println("bare task after lazy add: " + custom.ruleSets)
        """

        when:
        succeeds("help")

        then:
        outputContains("conventions: [[category/java/errorprone.xml], true, 7, 1]")
        outputContains("pmdClasspath is configuration: true")
        outputContains("ruleSetFiles is extension's: true")
        outputContains("after lazy append: [category/java/errorprone.xml, category/java/design.xml]")
        // add() replaces the convention, as on every ListProperty
        outputContains("after lazy add: [category/java/design.xml]")
        outputContains("after unset and extension change: [category/java/bestpractices.xml]")
        outputContains("user value: false")
        // Gradle 9 returns null for ruleSets of a task that no plugin configured
        outputContains("bare task: [[], false, null, null]")
        outputContains("bare task after lazy add: [category/java/design.xml]")
    }

    def "rule set files bound to another task's output run that task first"() {
        groovyBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @Input abstract Property<String> getText()
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction void produce() { outputFile.get().asFile.text = text.get() }
            }
            def producer = tasks.register('producer', Producer) {
                text = '''${RULE_SET}'''
                outputFile = layout.buildDirectory.file('rules.xml')
            }
            tasks.named('pmdMain', Pmd) {
                parameters.configure {
                    ruleSets = []
                    // map() fails when it is queried before the producer completed
                    ruleSetFiles.from(producer.flatMap { it.outputFile }.map { it })
                }
                doLast { println("ruleSetFiles: " + ruleSetFiles.files*.name) }
            }
        """

        when:
        succeeds("pmdMain")

        then:
        executedAndNotSkipped(":producer", ":pmdMain")
        outputContains("ruleSetFiles: [rules.xml]")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        groovyBuild()
        buildFile """
            tasks.named('pmdMain', Pmd) {
                parameters.configure {
                    ruleSets.set(providers.gradleProperty('ruleSet').map { [it] })
                    threads = providers.gradleProperty('threads').map { it as Integer }
                    reports { html.required = false }
                }
                doLast { println("at execution: " + [ruleSets, threads.get(), reports.html.required.get()]) }
            }
        """

        when:
        succeeds("pmdMain", "--configuration-cache", "-PruleSet=category/java/errorprone.xml", "-Pthreads=2")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [[category/java/errorprone.xml], 2, false]")
        file("build/reports/pmd/main.xml").exists()
        !file("build/reports/pmd/main.html").exists()

        when:
        file("build/reports/pmd/main.xml").delete()
        succeeds("pmdMain", "--configuration-cache", "-PruleSet=category/java/errorprone.xml", "-Pthreads=2")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [[category/java/errorprone.xml], 2, false]")
        file("build/reports/pmd/main.xml").exists()
    }

    def "input names of a Pmd task are those of Gradle 9"() {
        groovyBuild()
        buildFile """
            ${CodeQualityParametersFixture.NAMES}
            tasks.register('printNames') {
                def t = tasks.named('pmdMain').get()
                doLast { println("NAMES pmdMain: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3, which also has the input targetJdk. Master removed it before this change
        outputContains("NAMES pmdMain: file:classpath,file:pmdClasspath,file:ruleSetFiles,file:source,localState,output:reports.enabledReports.html.outputLocation,output:reports.enabledReports.xml.outputLocation,value:consoleOutput,value:ignoreFailures,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:maxFailures,value:maxHeapSize,value:minHeapSize,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required,value:reports.enabledReports.xml,value:reports.enabledReports.xml.displayName,value:reports.enabledReports.xml.name,value:reports.enabledReports.xml.outputType,value:reports.enabledReports.xml.required,value:ruleSets,value:rulesMinimumPriority,value:threads")
    }
}
