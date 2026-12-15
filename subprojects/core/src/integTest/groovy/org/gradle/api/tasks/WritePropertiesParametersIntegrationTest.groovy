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

package org.gradle.api.tasks

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class WritePropertiesParametersIntegrationTest extends AbstractIntegrationSpec {

    static final String NAMES = """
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
    """

    private static final String PRODUCER = """
        abstract class Producer extends DefaultTask {
            @Input abstract Property<String> getText()
            @OutputFile abstract RegularFileProperty getOutputFile()
            @TaskAction void produce() { outputFile.get().asFile.text = text.get() }
        }
        def producer = tasks.register('producer', Producer) {
            text = 'produced'
            outputFile = layout.buildDirectory.file('produced.txt')
        }
    """

    def "WriteProperties values are one value in two forms in the Groovy DSL"() {
        buildFile """
            tasks.register('props', WriteProperties) {
                parameters.configure {
                    properties.put('lazy', 'l')
                    comment = 'lazy comment'
                    encoding = 'UTF-8'
                    lineSeparator = '\\r\\n'
                    destinationFile = layout.buildDirectory.file('out.properties')
                }
                println("parameters type: " + (parameters instanceof WritePropertiesParameters))
                println("properties eager: " + properties)
                println("comment eager: " + comment)
                println("encoding eager: " + encoding)
                println("lineSeparator eager: " + (lineSeparator == '\\r\\n'))
                println("same destinationFile: " + destinationFile.is(parameters.destinationFile))

                property('eager', 'e')
                property('deferred', { 'd' })
                comment = 'eager comment'
                encoding = 'ISO_8859_1'
                lineSeparator = '\\n'
                println("properties lazy: " + new TreeMap(parameters.properties.get()))
                println("comment lazy: " + parameters.comment.get())
                println("encoding lazy: " + parameters.encoding.get())
                println("lineSeparator lazy: " + (parameters.lineSeparator.get() == '\\n'))
            }
        """

        when:
        succeeds("props")

        then:
        outputContains("parameters type: true")
        outputContains("properties eager: [lazy:l]")
        outputContains("comment eager: lazy comment")
        outputContains("encoding eager: UTF-8")
        outputContains("lineSeparator eager: true")
        outputContains("same destinationFile: true")
        outputContains("properties lazy: [deferred:d, eager:e, lazy:l]")
        outputContains("comment lazy: eager comment")
        outputContains("encoding lazy: ISO_8859_1")
        outputContains("lineSeparator lazy: true")
        file("build/out.properties").text == "#eager comment\ndeferred=d\neager=e\nlazy=l\n"
    }

    def "setProperties replaces what parameters holds, and defaults are conventions"() {
        buildFile """
            tasks.register('props', WriteProperties) {
                println("encoding convention: " + parameters.encoding.get())
                println("lineSeparator convention: " + (parameters.lineSeparator.get() == '\\n'))
                parameters.properties.put('lazy', 'l')
                properties = [eager: 'e']
                println("properties lazy: " + parameters.properties.get())
                destinationFile = file('out.properties')
            }
        """

        when:
        succeeds("props")

        then:
        outputContains("encoding convention: ISO_8859_1")
        outputContains("lineSeparator convention: true")
        outputContains("properties lazy: [eager:e]")
        file("out.properties").text == "eager=e\n"
    }

    def "WriteProperties values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            tasks.register<WriteProperties>("props") {
                parameters.configure {
                    properties.put("lazy", "l")
                    comment = "lazy comment"
                    destinationFile = layout.buildDirectory.file("out.properties")
                }
                val typed: WritePropertiesParameters = parameters
                println("properties eager: " + properties)
                println("comment eager: " + comment)
                property("eager", "e")
                comment = "eager comment"
                println("properties lazy: " + typed.properties.get().toSortedMap())
                println("comment lazy: " + typed.comment.get())
            }
        """

        when:
        succeeds("props")

        then:
        outputContains("properties eager: {lazy=l}")
        outputContains("comment eager: lazy comment")
        outputContains("properties lazy: {eager=e, lazy=l}")
        outputContains("comment lazy: eager comment")
        file("build/out.properties").text == "#eager comment\neager=e\nlazy=l\n"
    }

    def "property values bound to a task output give the dependency and are read at execution"() {
        buildFile """
            ${PRODUCER}
            tasks.register('props', WriteProperties) {
                property('eager', producer.flatMap { it.outputFile }.map { it.asFile.text })
                parameters.properties.put('lazy', producer.flatMap { it.outputFile }.map { it.asFile.text + '-lazy' })
                destinationFile = file('out.properties')
            }
        """

        when:
        succeeds("props")

        then:
        executedAndNotSkipped(":producer", ":props")
        file("out.properties").text == "eager=produced\nlazy=produced-lazy\n"
    }

    def "a deferred value that resolves to null fails as before"() {
        buildFile """
            tasks.register('props', WriteProperties) {
                property('key', { null })
                destinationFile = file('out.properties')
            }
        """

        when:
        fails("props")

        then:
        failure.assertHasCause("Property 'key' is not allowed to have a null value.")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            tasks.register('props', WriteProperties) {
                parameters.configure {
                    properties.put('fixed', 'f')
                    properties.put('extra', providers.gradleProperty('extra'))
                    comment = 'cached'
                    destinationFile = layout.projectDirectory.file('out.properties')
                }
            }
        """

        when:
        succeeds("props", "--configuration-cache", "-Pextra=one")

        then:
        configurationCache.assertStateStored()
        file("out.properties").text == "#cached\nextra=one\nfixed=f\n"

        when:
        file("out.properties").delete()
        succeeds("props", "--configuration-cache", "-Pextra=one")

        then:
        configurationCache.assertStateLoaded()
        file("out.properties").text == "#cached\nextra=one\nfixed=f\n"
    }

    def "input names of a WriteProperties task are those of Gradle 9"() {
        buildFile """
            ${NAMES}
            tasks.register('props', WriteProperties) { destinationFile = file('p.properties'); property('a', 'b'); comment = 'c' }
            tasks.register('printNames') {
                def t = tasks.named('props').get()
                doLast { println("NAMES props: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES props: output:destinationFile,value:comment,value:encoding,value:lineSeparator,value:properties')
    }
}
