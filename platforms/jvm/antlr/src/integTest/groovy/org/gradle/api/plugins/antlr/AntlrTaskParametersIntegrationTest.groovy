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

package org.gradle.api.plugins.antlr

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.dsl.GradleDsl

class AntlrTaskParametersIntegrationTest extends AbstractIntegrationSpec {

    private static final String GRAMMAR = """class TestGrammar extends Parser;
        options {
            buildAST = true;
        }

        expr:   mexpr (PLUS^ mexpr)* SEMI!
        ;

        mexpr
        :   atom (STAR^ atom)*
        ;

        atom:   INT
        ;"""

    def setup() {
        settingsFile "rootProject.name = 'an'"
        file("src/main/antlr/TestGrammar.g") << GRAMMAR
    }

    private void groovyBuild() {
        buildFile """
            plugins {
                id 'java'
                id 'antlr'
            }
            ${mavenCentralRepository()}
        """
    }

    def "AntlrTask values are one value in two forms in the Groovy DSL"() {
        groovyBuild()
        buildFile """
            tasks.named('generateGrammarSource', AntlrTask) {
                parameters.configure {
                    trace = true
                    traceLexer = true
                    traceParser = true
                    traceTreeWalker = true
                    maxHeapSize = '64m'
                    arguments.add('-a')
                    outputDirectory = layout.buildDirectory.dir('lazy-out')
                    antlrClasspath.from('extra.jar')
                    packageName = 'org.acme'
                }
                println("parameters type: " + (parameters instanceof AntlrTaskParameters))
                println("eager: " + [trace, traceLexer, traceParser, traceTreeWalker, maxHeapSize, arguments, outputDirectory.name, packageName.get()])
                println("antlrClasspath has extra: " + antlrClasspath.files*.name.contains('extra.jar'))

                trace = false
                maxHeapSize = null
                arguments << '-b'
                arguments = arguments + ['-c']
                outputDirectory = file('build/eager-out')
                println("lazy: " + [parameters.trace.get(), parameters.maxHeapSize.present, parameters.arguments.get(), parameters.outputDirectory.get().asFile.name])
                println("same objects: " + [packageName.is(parameters.packageName)])
            }
            tasks.named('generateGrammarSource').get()
        """

        when:
        succeeds("help")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [true, true, true, true, 64m, [-a], lazy-out, org.acme]")
        outputContains("antlrClasspath has extra: true")
        outputContains("lazy: [false, false, [-a, -b, -c], eager-out]")
        outputContains("same objects: [true]")
    }

    def "AntlrTask values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins {
                java
                antlr
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            tasks.generateGrammarSource {
                parameters.configure {
                    trace = true
                    arguments.add("-a")
                    maxHeapSize = "64m"
                    outputDirectory = layout.buildDirectory.dir("lazy-out")
                }
                val typed: AntlrTaskParameters = parameters
                println("eager: " + listOf(isTrace, arguments, maxHeapSize, outputDirectory.name))
                isTraceLexer = true
                arguments = listOf("-x")
                println("lazy: " + listOf(typed.traceLexer.get(), typed.arguments.get()))
            }
            tasks.generateGrammarSource.get()
        """

        when:
        succeeds("help")

        then:
        outputContains("eager: [true, [-a], 64m, lazy-out]")
        outputContains("lazy: [true, [-x]]")
    }

    def "plugin defaults show in parameters as conventions and a user value wins"() {
        groovyBuild()
        buildFile """
            def task = tasks.generateGrammarSource
            println("outputDirectory convention: " + (task.parameters.outputDirectory.get().asFile == file('build/generated-src/antlr/main')))
            println("antlrClasspath is configuration: " + task.antlrClasspath.is(configurations.antlr))
            println("defaults: " + [task.parameters.trace.get(), task.parameters.arguments.get(), task.parameters.maxHeapSize.present])
            layout.buildDirectory = file('custom-build')
            println("outputDirectory follows buildDirectory: " + (task.outputDirectory == file('custom-build/generated-src/antlr/main')))
            task.outputDirectory = file('mine')
            layout.buildDirectory = file('other-build')
            println("user value: " + (task.outputDirectory == file('mine')))
            task.parameters.outputDirectory.unset()
            println("after unset: " + (task.outputDirectory == file('other-build/generated-src/antlr/main')))
        """

        when:
        succeeds("help")

        then:
        outputContains("outputDirectory convention: true")
        outputContains("antlrClasspath is configuration: true")
        outputContains("defaults: [false, [], false]")
        outputContains("outputDirectory follows buildDirectory: true")
        outputContains("user value: true")
        outputContains("after unset: true")
    }

    def "arguments bound to another task's output run that task first, and the output directory carries its producer"() {
        groovyBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @Input abstract Property<String> getText()
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction void produce() { outputFile.get().asFile.text = text.get() }
            }
            abstract class Consumer extends DefaultTask {
                @InputDirectory abstract DirectoryProperty getGenerated()
                @TaskAction void consume() { println("consumed: " + generated.get().asFile.list().sort()) }
            }
            def producer = tasks.register('producer', Producer) {
                text = '-traceParser'
                outputFile = layout.buildDirectory.file('argument.txt')
            }
            tasks.named('generateGrammarSource', AntlrTask) {
                parameters.arguments.add(producer.flatMap { it.outputFile }.map { it.asFile.text })
                doLast { println("arguments: " + arguments) }
            }
            tasks.register('consumer', Consumer) {
                generated = tasks.named('generateGrammarSource', AntlrTask).flatMap { it.parameters.outputDirectory }
            }
        """

        when:
        succeeds("consumer")

        then:
        executedAndNotSkipped(":producer", ":generateGrammarSource", ":consumer")
        outputContains("arguments: [-traceParser]")
        outputContains("consumed: [TestGrammar.java, TestGrammar.smap, TestGrammarTokenTypes.java, TestGrammarTokenTypes.txt]")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        groovyBuild()
        buildFile """
            tasks.named('generateGrammarSource', AntlrTask) {
                parameters.configure {
                    trace = providers.gradleProperty('trace').map { it.toBoolean() }
                    outputDirectory = layout.buildDirectory.dir(providers.gradleProperty('out'))
                }
                doLast { println("at execution: " + [trace, outputDirectory.name]) }
            }
        """

        when:
        succeeds("generateGrammarSource", "--configuration-cache", "-Ptrace=true", "-Pout=cc-out")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [true, cc-out]")
        file("build/cc-out/TestGrammar.java").exists()

        when:
        file("build/cc-out").deleteDir()
        succeeds("generateGrammarSource", "--configuration-cache", "-Ptrace=true", "-Pout=cc-out")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [true, cc-out]")
        file("build/cc-out/TestGrammar.java").exists()
    }

    def "input names of an AntlrTask are those of Gradle 9"() {
        groovyBuild()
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
            tasks.register('printNames') {
                def t = tasks.named('generateGrammarSource').get()
                doLast { println("NAMES generateGrammarSource: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES generateGrammarSource: file:antlrClasspath,file:stableSources,output:outputDirectory,value:arguments,value:packageName,value:trace,value:traceLexer,value:traceParser,value:traceTreeWalker")
    }
}
