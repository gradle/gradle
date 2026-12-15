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

package org.gradle.api.tasks.javadoc

import org.gradle.api.tasks.compile.GroovyCompileParametersIntegrationTest
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class GroovydocParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile "rootProject.name = 'demo'"
        file("src/main/groovy/pkg/Thing.groovy") << """
            package pkg

            class Thing extends java.util.ArrayList<String> {}
        """
    }

    private void groovyBuild() {
        buildFile """
            plugins { id 'groovy' }
            dependencies { implementation localGroovy() }
        """
    }

    def "a value is one value in two forms in the Groovy DSL"() {
        groovyBuild()
        file("overview.html") << "<html><body>Overview</body></html>"
        buildFile """
            tasks.named('groovydoc', Groovydoc) {
                parameters.configure {
                    use = true
                    noTimestamp = false
                    noVersionStamp = false
                    windowTitle = 'window'
                    docTitle = 'doc'
                    header = 'header'
                    footer = 'footer'
                    overviewText = resources.text.fromFile('overview.html')
                    links.add(new org.gradle.api.tasks.javadoc.Groovydoc.Link('https://example.com/a/', 'a.'))
                    classpath.setFrom(files('cp.jar'))
                    groovyClasspath.setFrom(files('groovy.jar'))
                }
                println("eager: " + [use, noTimestamp, noVersionStamp, windowTitle, docTitle, header, footer, overviewText.asString().trim()])
                println("eager links: " + links.collect { it.url + ' ' + it.packages })
                println("eager classpath: " + [classpath.files*.name, groovyClasspath.files*.name])

                use = false
                noTimestamp = true
                windowTitle = 'window 2'
                header = null
                link('https://example.com/b/', 'b.', 'c.')
                classpath = files('cp2.jar')
                overviewText = null
                println("lazy: " + [parameters.use.get(), parameters.noTimestamp.get(), parameters.windowTitle.get(), parameters.header.present, parameters.overviewText.present])
                println("lazy links: " + parameters.links.get().collect { it.url })
                println("lazy classpath: " + parameters.classpath.files*.name)
            }
        """

        when:
        succeeds("groovydoc", "--dry-run")

        then:
        outputContains("eager: [true, false, false, window, doc, header, footer, <html><body>Overview</body></html>]")
        outputContains("eager links: [https://example.com/a/ [a.]]")
        outputContains("eager classpath: [[cp.jar], [groovy.jar]]")
        outputContains("lazy: [false, true, window 2, false, false]")
        outputContains("lazy links: [https://example.com/a/, https://example.com/b/]")
        outputContains("lazy classpath: [cp2.jar]")
    }

    def "a value is one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { groovy }
            dependencies { implementation(localGroovy()) }

            tasks.groovydoc {
                parameters.configure {
                    val narrow: GroovydocParameters = this
                    footer = "footer"
                    noVersionStamp = false
                    links.add(Groovydoc.Link("https://example.com/a/", "a."))
                }
                println("eager: " + listOf(footer, isNoVersionStamp, links.map { it.url }))

                docTitle = "doc"
                isUse = true
                println("lazy: " + listOf(parameters.docTitle.get(), parameters.use.get()))
            }
        """

        when:
        succeeds("groovydoc", "--dry-run")

        then:
        outputContains("eager: [footer, false, [https://example.com/a/]]")
        outputContains("lazy: [doc, true]")
    }

    def "links keep their eager behavior"() {
        groovyBuild()
        buildFile """
            def task = tasks.groovydoc
            println("default: " + task.links)
            task.link('https://example.com/a/', 'a.')
            task.link('https://example.com/a/', 'a.')
            println("duplicates: " + task.links.size())
            try {
                task.links.add(new org.gradle.api.tasks.javadoc.Groovydoc.Link('https://example.com/x/', 'x.'))
                println('links are modifiable')
            } catch (UnsupportedOperationException e) {
                println('links are unmodifiable')
            }
            def mine = new LinkedHashSet()
            task.links = mine
            mine << new org.gradle.api.tasks.javadoc.Groovydoc.Link('https://example.com/d/', 'd.')
            println("alias: " + task.links.collect { it.url })
            task.link('https://example.com/e/', 'e.')
            println("after link: " + task.links.collect { it.url } + " passed set: " + mine.collect { it.url })
        """

        when:
        succeeds("help")

        then:
        outputContains("default: []")
        outputContains("duplicates: 1")
        outputContains("links are unmodifiable")
        outputContains("alias: [https://example.com/d/]")
        // Gradle 9.9.3 also adds the link to the set that was passed to setLinks()
        outputContains("after link: [https://example.com/d/, https://example.com/e/] passed set: [https://example.com/d/]")
    }

    def "properties that are lazy today are the same object on the task and in parameters"() {
        groovyBuild()
        buildFile """
            tasks.named('groovydoc', Groovydoc) { t ->
                def names =['destinationDirectory', 'javaLauncher', 'maxMemory', 'access', 'includeAuthor', 'processScripts', 'includeMainForScripts',
                             'javaVersion', 'showInternal', 'noIndex', 'noDeprecatedList', 'noHelp', 'syntaxHighlighter', 'theme', 'preLanguage', 'additionalStylesheets']
                println("not same: " + names.findAll { !t."\$it".is(t.parameters."\$it") })
            }
        """

        when:
        succeeds("groovydoc", "--dry-run")

        then:
        outputContains("not same: []")
    }

    def "plugin conventions show in parameters and a user value wins"() {
        groovyBuild()
        buildFile """
            def task = tasks.groovydoc
            println("titles: " + [task.parameters.docTitle.get(), task.parameters.windowTitle.get(), task.docTitle])
            println("groovyClasspath: " + task.parameters.groovyClasspath.files.any { it.name.startsWith('groovy') })
            println("classpath: " + task.parameters.classpath.files.any { it.path.contains('classes') })
            println("defaults: " + [task.parameters.use.get(), task.parameters.noTimestamp.get(), task.parameters.noVersionStamp.get()])

            task.parameters.docTitle = 'mine'
            task.windowTitle = null
            println("user: " + [task.docTitle, task.windowTitle, task.parameters.windowTitle.present])
        """

        when:
        succeeds("help")

        then:
        outputContains("titles: [demo API, demo API, demo API]")
        outputContains("groovyClasspath: true")
        outputContains("classpath: true")
        outputContains("defaults: [false, true, true]")
        outputContains("user: [mine, null, false]")
    }

    def "footer bound to another task's output runs that task first and reaches Groovydoc"() {
        groovyBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction void produce() { outputFile.get().asFile.text = 'Produced Footer' }
            }
            def producer = tasks.register('producer', Producer) {
                outputFile = layout.buildDirectory.file('produced/footer.txt')
            }
            tasks.named('groovydoc', Groovydoc) {
                // map() fails when it is queried before the producer completed
                parameters.footer = producer.flatMap { it.outputFile }.map { it.asFile.text }
            }
        """

        when:
        succeeds("groovydoc")

        then:
        result.assertTaskOrder(":producer", ":groovydoc")
        file("build/docs/groovydoc/pkg/Thing.html").text.contains("Produced Footer")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        groovyBuild()
        buildFile """
            tasks.named('groovydoc', Groovydoc) {
                parameters.configure {
                    windowTitle = providers.gradleProperty('title')
                    footer = 'Footer From Parameters'
                    links.add(new org.gradle.api.tasks.javadoc.Groovydoc.Link('https://docs.oracle.com/en/java/javase/17/docs/api/', 'java.'))
                }
                doLast { println("at execution: " + [windowTitle, footer, links.collect { it.url }]) }
            }
        """

        when:
        succeeds("groovydoc", "--configuration-cache", "-Ptitle=Lazy Title")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [Lazy Title, Footer From Parameters, [https://docs.oracle.com/en/java/javase/17/docs/api/]]")
        file("build/docs/groovydoc/pkg/Thing.html").text.contains("Footer From Parameters")

        when:
        file("build/docs/groovydoc").deleteDir()
        succeeds("groovydoc", "--configuration-cache", "-Ptitle=Lazy Title")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [Lazy Title, Footer From Parameters, [https://docs.oracle.com/en/java/javase/17/docs/api/]]")
        file("build/docs/groovydoc/index.html").text.contains("Lazy Title")
        file("build/docs/groovydoc/pkg/Thing.html").text.contains("https://docs.oracle.com/en/java/javase/17/docs/api/java/util/ArrayList")
    }

    def "input names of a Groovydoc task are those of Gradle 9"() {
        groovyBuild()
        buildFile """
            ${GroovyCompileParametersIntegrationTest.NAMES}
            tasks.register('printNames') {
                def t = tasks.named('groovydoc').get()
                doLast { println("NAMES groovydoc: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES groovydoc: file:additionalStylesheets,file:classpath,file:groovyClasspath,file:source,output:destinationDirectory,value:access,value:docTitle,value:footer,value:header,value:includeAuthor,value:includeMainForScripts,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:javaVersion,value:links,value:noDeprecatedList,value:noHelp,value:noIndex,value:noTimestamp,value:noVersionStamp,value:preLanguage,value:processScripts,value:showInternal,value:syntaxHighlighter,value:theme,value:use,value:windowTitle")
    }
}
