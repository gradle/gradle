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

package org.gradle.scala.scaladoc

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.ScalaCoverage
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.integtests.fixtures.modes.ToBeFixedForConfigurationCache
import org.gradle.scala.compile.ScalaCompileParametersIntegrationTest
import org.gradle.test.fixtures.dsl.GradleDsl

import static org.gradle.scala.ScalaCompilationFixture.scalaDependency

class ScalaDocParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile "rootProject.name = 'demo'"
        file("src/main/scala/Person.scala") << """
            /** A person. */
            class Person(val name: String)
        """
    }

    private void scalaBuild() {
        executer.withRepositoryMirrors()
        buildFile """
            plugins { id 'scala' }
            ${mavenCentralRepository()}
            dependencies {
                implementation "${scalaDependency(ScalaCoverage.latestSupportedScala3Version)}"
            }
        """
    }

    def "a value is one value in two forms in the Groovy DSL"() {
        scalaBuild()
        buildFile """
            tasks.named('scaladoc', ScalaDoc) {
                parameters.configure {
                    title = 'lazy title'
                    maxMemory = '256m'
                    scalaDocOptions {
                        deprecation = false
                        footer = 'lazy footer'
                        additionalParameters = ['-groups']
                    }
                }
                def o = scalaDocOptions
                println("task eager: " + [title, maxMemory.get()])
                println("scalaDocOptions eager: " + [o.deprecation, o.unchecked, o.footer, o.additionalParameters])

                scalaDocOptions {
                    unchecked = false
                    windowTitle = 'w'
                    docTitle = 'd'
                    header = 'h'
                    top = 't'
                    bottom = 'b'
                    additionalParameters.add('-implicits')
                }
                title = 'eager title'
                def lazy = parameters.scalaDocOptions
                println("scalaDocOptions lazy: " + [lazy.unchecked.get(), lazy.windowTitle.get(), lazy.docTitle.get(), lazy.header.get(), lazy.top.get(), lazy.bottom.get(), lazy.additionalParameters.get()])
                println("task lazy: " + parameters.title.get())
            }
        """

        when:
        succeeds("scaladoc", "--dry-run")

        then:
        outputContains("task eager: [lazy title, 256m]")
        outputContains("scalaDocOptions eager: [false, true, lazy footer, [-groups]]")
        outputContains("scalaDocOptions lazy: [false, w, d, h, t, b, [-groups, -implicits]]")
        outputContains("task lazy: eager title")
    }

    def "a value is one value in two forms in the Kotlin DSL"() {
        executer.withRepositoryMirrors()
        buildKotlinFile """
            plugins { scala }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}
            dependencies { implementation("${scalaDependency(ScalaCoverage.latestSupportedScala3Version)}") }

            tasks.scaladoc {
                parameters.configure {
                    val narrow: ScalaDocParameters = this
                    classpath.from(files("lazy.jar"))
                    scalaDocOptions {
                        val nested: ScalaDocOptionsParameters = this
                        footer = "lazy footer"
                        additionalParameters = listOf("-groups")
                    }
                }
                println("eager footer: " + scalaDocOptions.footer)
                println("eager additionalParameters: " + scalaDocOptions.additionalParameters)
                println("eager classpath has lazy.jar: " + classpath.files.any { it.name == "lazy.jar" })

                scalaDocOptions.isUnchecked = false
                title = "eager title"
                println("lazy: " + listOf(parameters.scalaDocOptions.unchecked.get(), parameters.title.get()))
            }
        """

        when:
        succeeds("scaladoc", "--dry-run")

        then:
        outputContains("eager footer: lazy footer")
        outputContains("eager additionalParameters: [-groups]")
        outputContains("eager classpath has lazy.jar: true")
        outputContains("lazy: [false, eager title]")
    }

    def "type defaults are on the parameters object and lazy properties of today are the same object"() {
        buildFile """
            plugins { id 'scala-base' }

            tasks.register('probe', ScalaDoc) {
                def lazy = parameters.scalaDocOptions
                println("defaults: " + [lazy.deprecation.get(), lazy.unchecked.get(), lazy.footer.present, lazy.additionalParameters.present, parameters.title.present])
                def o = scalaDocOptions
                println("eager defaults: " + [o.deprecation, o.unchecked, o.windowTitle, o.docTitle, o.header, o.footer, o.top, o.bottom, o.additionalParameters, classpath])
                println("same: " + [destinationDirectory.is(parameters.destinationDirectory), compilationOutputs.is(parameters.compilationOutputs), maxMemory.is(parameters.maxMemory), javaLauncher.is(parameters.javaLauncher)])
                lazy.additionalParameters.add('-groups')
                println("lazy add to no value: " + o.additionalParameters)
            }
        """

        when:
        succeeds("probe", "--dry-run")

        then:
        outputContains("defaults: [true, true, false, false, true]")
        // The values of Gradle 9.9.3
        outputContains("eager defaults: [true, true, null, null, null, null, null, null, null, null]")
        outputContains("same: [true, true, true, true]")
        // The default is "no value", as the eager default is null. A lazy add then does nothing
        outputContains("lazy add to no value: null")
    }

    def "plugin conventions show in parameters and a user value wins"() {
        scalaBuild()
        buildFile """
            def task = tasks.scaladoc
            def lazy = task.parameters
            println("title convention: " + [lazy.title.get(), task.title])
            println("classpath convention: " + [lazy.classpath.from.size(), task.classpath.files*.name.contains('main')])
            println("scalaClasspath convention: " + lazy.scalaClasspath.files.any { it.name.startsWith('scaladoc_3') })
            println("destinationDirectory convention: " + lazy.destinationDirectory.get().asFile.name)

            task.title = 'eager title'
            println("eager title: " + lazy.title.get())
            lazy.title.unset()
            println("unset title: " + task.title)

            def custom = files('custom.jar')
            task.classpath = custom
            println("eager classpath: " + task.classpath.is(custom) + " " + lazy.classpath.files*.name)
            lazy.scalaClasspath.setFrom(files('lazy.jar'))
            println("lazy scalaClasspath: " + task.scalaClasspath.files*.name)
        """

        when:
        succeeds("help")

        then:
        outputContains("title convention: [demo API, demo API]")
        outputContains("classpath convention: [1, true]")
        outputContains("scalaClasspath convention: true")
        outputContains("destinationDirectory convention: scaladoc")
        outputContains("eager title: eager title")
        outputContains("unset title: demo API")
        outputContains("eager classpath: true [custom.jar]")
        outputContains("lazy scalaClasspath: [lazy.jar]")
    }

    def "values set through parameters reach the tool"() {
        scalaBuild()
        buildFile """
            tasks.named('scaladoc', ScalaDoc) {
                parameters.configure {
                    title = 'Lazy Title'
                    scalaDocOptions {
                        footer = 'Lazy Footer'
                    }
                    destinationDirectory = layout.buildDirectory.dir('custom-docs')
                }
                doLast { println("docTitle after execution: " + scalaDocOptions.docTitle) }
            }
        """

        when:
        succeeds("scaladoc")

        then:
        docsContain("custom-docs", "Lazy Footer")
        docsContain("custom-docs", "Lazy Title")
        // As on Gradle 9.9.3, the task copies the title into its options while it runs
        outputContains("docTitle after execution: Lazy Title")
    }

    @ToBeFixedForConfigurationCache(because = "The mapped value is queried when the classpath is handed to the worker. Gradle 9.9.3 fails the same way with the eager setter")
    def "classpath bound to another task's output runs that task first"() {
        scalaBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputDirectory abstract DirectoryProperty getOutputDirectory()
                @TaskAction void produce() { new File(outputDirectory.get().asFile, 'marker.txt').text = 'x' }
            }
            def producer = tasks.register('producer', Producer) {
                outputDirectory = layout.buildDirectory.dir('produced')
            }
            tasks.named('scaladoc', ScalaDoc) {
                // map() fails when it is queried before the producer completed
                parameters.classpath.from(producer.flatMap { it.outputDirectory }.map { it })
                doLast { println("classpath has produced: " + classpath.files*.name.contains('produced')) }
            }
        """

        when:
        succeeds("scaladoc")

        then:
        result.assertTaskOrder(":producer", ":scaladoc")
        outputContains("classpath has produced: true")
        file("build/docs/scaladoc").listFiles().length > 0
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        scalaBuild()
        buildFile """
            tasks.named('scaladoc', ScalaDoc) {
                parameters.configure {
                    title = providers.gradleProperty('docTitle')
                    scalaDocOptions.footer = 'Stored Footer'
                    maxMemory = '256m'
                }
                doLast { println("at execution: " + [title, scalaDocOptions.footer, maxMemory.get()]) }
            }
        """

        when:
        succeeds("scaladoc", "--configuration-cache", "-PdocTitle=Stored Title")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [Stored Title, Stored Footer, 256m]")
        docsContain("docs/scaladoc", "Stored Footer")

        when:
        file("build/docs/scaladoc").deleteDir()
        succeeds("scaladoc", "--configuration-cache", "-PdocTitle=Stored Title")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [Stored Title, Stored Footer, 256m]")
        docsContain("docs/scaladoc", "Stored Footer")
        docsContain("docs/scaladoc", "Stored Title")
    }

    def "input names of a ScalaDoc task are those of Gradle 9"() {
        scalaBuild()
        buildFile """
            ${ScalaCompileParametersIntegrationTest.NAMES}
            tasks.register('printNames') {
                def t = tasks.named('scaladoc').get()
                doLast { println("NAMES scaladoc: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES scaladoc: file:classpath,file:filteredCompilationOutputs,file:scalaClasspath,file:source,output:destinationDirectory,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:scalaDocOptions,value:scalaDocOptions.additionalParameters,value:scalaDocOptions.bottom,value:scalaDocOptions.deprecation,value:scalaDocOptions.docTitle,value:scalaDocOptions.footer,value:scalaDocOptions.header,value:scalaDocOptions.top,value:scalaDocOptions.unchecked,value:scalaDocOptions.windowTitle,value:title")
    }

    private boolean docsContain(String directory, String text) {
        def files = []
        file("build/$directory").eachFileRecurse { if (it.name.endsWith(".html") || it.name.endsWith(".js")) { files << it } }
        return files.any { it.text.contains(text) }
    }
}
