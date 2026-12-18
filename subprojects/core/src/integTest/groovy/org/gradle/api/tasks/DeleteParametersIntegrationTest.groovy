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

class DeleteParametersIntegrationTest extends AbstractIntegrationSpec {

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
            text = 'true'
            outputFile = layout.buildDirectory.file('produced.txt')
        }
    """

    def setup() {
        file("a.txt").text = "a"
        file("b.txt").text = "b"
        file("c.txt").text = "c"
    }

    def "Delete values are one value in two forms in the Groovy DSL"() {
        buildFile """
            tasks.register('del', Delete) {
                parameters.configure {
                    targetFiles.from('a.txt')
                    followSymlinks = true
                }
                delete('b.txt')
                println("parameters type: " + (parameters instanceof DeleteParameters))
                println("targetFiles eager: " + targetFiles.files*.name.sort())
                println("delete eager: " + getDelete())
                println("same collection: " + targetFiles.is(parameters.targetFiles))
                println("followSymlinks eager: " + followSymlinks)
                followSymlinks = false
                println("followSymlinks lazy: " + parameters.followSymlinks.get())
                parameters.targetFiles.from('c.txt')
                println("delete eager after lazy add: " + getDelete())
            }
        """

        when:
        succeeds("del")

        then:
        outputContains("parameters type: true")
        outputContains("targetFiles eager: [a.txt, b.txt]")
        outputContains("delete eager: [a.txt, b.txt]")
        outputContains("same collection: true")
        outputContains("followSymlinks eager: true")
        outputContains("followSymlinks lazy: false")
        outputContains("delete eager after lazy add: [a.txt, b.txt, c.txt]")
        !file("a.txt").exists()
        !file("b.txt").exists()
        !file("c.txt").exists()
    }

    def "setDelete replaces what parameters holds"() {
        buildFile """
            tasks.register('del', Delete) {
                parameters.targetFiles.from('a.txt')
                setDelete('b.txt')
                println("targetFiles lazy: " + parameters.targetFiles.files*.name.sort())
            }
        """

        when:
        succeeds("del")

        then:
        outputContains("targetFiles lazy: [b.txt]")
        file("a.txt").exists()
        !file("b.txt").exists()
    }

    def "Delete values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            tasks.register<Delete>("del") {
                parameters.configure {
                    targetFiles.from("a.txt")
                    followSymlinks = true
                }
                delete("b.txt")
                val typed: DeleteParameters = parameters
                println("targetFiles eager: " + targetFiles.files.map { it.name }.sorted())
                println("followSymlinks eager: " + isFollowSymlinks)
                isFollowSymlinks = false
                println("followSymlinks lazy: " + typed.followSymlinks.get())
            }
        """

        when:
        succeeds("del")

        then:
        outputContains("targetFiles eager: [a.txt, b.txt]")
        outputContains("followSymlinks eager: true")
        outputContains("followSymlinks lazy: false")
        !file("a.txt").exists()
        !file("b.txt").exists()
        file("c.txt").exists()
    }

    def "followSymlinks bound to a task output gives the dependency and is read at execution"() {
        buildFile """
            ${PRODUCER}
            tasks.register('del', Delete) {
                delete('a.txt')
                parameters.followSymlinks = producer.flatMap { it.outputFile }.map { it.asFile.text.toBoolean() }
                doLast { println("followSymlinks at execution: " + followSymlinks) }
            }
        """

        when:
        succeeds("del")

        then:
        executedAndNotSkipped(":producer", ":del")
        outputContains("followSymlinks at execution: true")
        !file("a.txt").exists()
    }

    def "the clean task of the base plugin holds the build directory in parameters"() {
        buildFile """
            plugins { id 'base' }
            tasks.named('clean', Delete) {
                println("clean targets: " + parameters.targetFiles.files.collect { it.name })
                parameters.targetFiles.from('a.txt')
            }
        """
        file("build/out.txt").text = "x"

        when:
        succeeds("clean")

        then:
        outputContains("clean targets: [build]")
        !file("build").exists()
        !file("a.txt").exists()
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            tasks.register('del', Delete) {
                parameters.configure {
                    targetFiles.from('a.txt', providers.gradleProperty('extra'))
                    followSymlinks = true
                }
                doLast { t -> println("followSymlinks at execution: " + t.followSymlinks) }
            }
        """

        when:
        succeeds("del", "--configuration-cache", "-Pextra=b.txt")

        then:
        configurationCache.assertStateStored()
        outputContains("followSymlinks at execution: true")
        !file("a.txt").exists()
        !file("b.txt").exists()

        when:
        file("a.txt").text = "a"
        file("b.txt").text = "b"
        succeeds("del", "--configuration-cache", "-Pextra=b.txt")

        then:
        configurationCache.assertStateLoaded()
        outputContains("followSymlinks at execution: true")
        !file("a.txt").exists()
        !file("b.txt").exists()
        file("c.txt").exists()
    }

    def "input names of a Delete task are those of Gradle 9"() {
        buildFile """
            ${NAMES}
            tasks.register('del', Delete) { delete 'x' }
            tasks.register('printNames') {
                def t = tasks.named('del').get()
                doLast { println("NAMES del: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES del: destroys,value:followSymlinks')
    }
}
