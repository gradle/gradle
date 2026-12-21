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

package org.gradle.api.tasks.bundling

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter

class TarParametersIntegrationTest extends AbstractIntegrationSpec {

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
            text = 'GZIP'
            outputFile = layout.buildDirectory.file('produced.txt')
        }
    """

    def setup() {
        file("src/a.txt").text = "a"
    }

    def "Tar values are one value in two forms in the Groovy DSL"() {
        buildFile """
            tasks.register('tarIt', Tar) {
                from 'src'
                parameters.configure {
                    compression = Compression.GZIP
                    archiveBaseName = 'lazy'
                    destinationDirectory = layout.buildDirectory.dir('dist')
                }
                println("parameters type: " + (parameters instanceof TarParameters))
                println("compression eager: " + compression)
                println("extension: " + archiveExtension.get())
                compression = Compression.BZIP2
                println("compression lazy: " + parameters.compression.get())
                println("extension after eager: " + archiveExtension.get())
            }
        """

        when:
        succeeds("tarIt")

        then:
        outputContains("parameters type: true")
        outputContains("compression eager: GZIP")
        outputContains("extension: tgz")
        outputContains("compression lazy: BZIP2")
        outputContains("extension after eager: tbz2")
        file("build/dist/lazy.tbz2").exists()
    }

    def "the default compression is a convention"() {
        buildFile """
            tasks.register('tarIt', Tar) {
                from 'src'
                println("compression convention: " + parameters.compression.get())
                compression = null
                println("compression after null: " + parameters.compression.getOrNull())
                parameters.compression.unset()
                println("compression after unset: " + compression)
                destinationDirectory = layout.buildDirectory.dir('dist')
                archiveBaseName = 'plain'
            }
        """

        when:
        succeeds("tarIt")

        then:
        outputContains("compression convention: NONE")
        outputContains("compression after null: null")
        outputContains("compression after unset: NONE")
        file("build/dist/plain.tar").exists()
    }

    def "Tar values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            tasks.register<Tar>("tarIt") {
                from("src")
                parameters.configure {
                    compression = Compression.GZIP
                    archiveBaseName = "lazy"
                    destinationDirectory = layout.buildDirectory.dir("dist")
                }
                val typed: TarParameters = parameters
                println("compression eager: " + compression)
                compression = Compression.BZIP2
                println("compression lazy: " + typed.compression.get())
            }
        """

        when:
        succeeds("tarIt")

        then:
        outputContains("compression eager: GZIP")
        outputContains("compression lazy: BZIP2")
        file("build/dist/lazy.tbz2").exists()
    }

    def "compression bound to a task output gives the dependency when the extension is set"() {
        buildFile """
            ${PRODUCER}
            tasks.register('tarIt', Tar) {
                from 'src'
                archiveExtension = 'tar.gz'
                destinationDirectory = layout.buildDirectory.dir('dist')
                archiveBaseName = 'bound'
                parameters.compression = producer.flatMap { it.outputFile }.map { Compression.valueOf(it.asFile.text) }
                doLast { println("compression at execution: " + compression) }
            }
        """

        when:
        succeeds("tarIt")

        then:
        executedAndNotSkipped(":producer", ":tarIt")
        outputContains("compression at execution: GZIP")
        file("build/dist/bound.tar.gz").exists()
    }

    // The default extension reads the compression. The configuration cache stores the extension before the producer runs
    def "compression bound to a task output also gives the default extension, without the configuration cache"() {
        buildFile """
            ${PRODUCER}
            tasks.register('tarIt', Tar) {
                from 'src'
                destinationDirectory = layout.buildDirectory.dir('dist')
                archiveBaseName = 'bound'
                parameters.compression = producer.flatMap { it.outputFile }.map { Compression.valueOf(it.asFile.text) }
            }
        """

        when:
        if (GradleContextualExecuter.configCache) {
            fails("tarIt")
        } else {
            succeeds("tarIt")
        }

        then:
        if (GradleContextualExecuter.configCache) {
            failure.assertHasErrorOutput("Configuration cache state could not be cached")
            failure.assertHasCause("Querying the mapped value of flatmap(provider(task 'producer', class Producer)) before task ':producer' has completed is not supported")
        } else {
            executedAndNotSkipped(":producer", ":tarIt")
            assert file("build/dist/bound.tgz").exists()
        }
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            tasks.register('tarIt', Tar) {
                from 'src'
                parameters.configure {
                    compression = providers.gradleProperty('compression').map { Compression.valueOf(it) }
                    destinationDirectory = layout.buildDirectory.dir('dist')
                    archiveBaseName = 'cached'
                }
            }
        """

        when:
        succeeds("tarIt", "--configuration-cache", "-Pcompression=GZIP")

        then:
        configurationCache.assertStateStored()
        file("build/dist/cached.tgz").exists()

        when:
        file("build/dist/cached.tgz").delete()
        succeeds("tarIt", "--configuration-cache", "-Pcompression=GZIP")

        then:
        configurationCache.assertStateLoaded()
        file("build/dist/cached.tgz").exists()
    }

    def "input names of a Tar task are those of Gradle 9"() {
        buildFile """
            ${NAMES}
            tasks.register('tarIt', Tar) { from 'src'; compression = Compression.GZIP }
            tasks.register('printNames') {
                def t = tasks.named('tarIt').get()
                doLast { println("NAMES tarIt: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES tarIt: output:archiveFile,value:compression,value:preserveFileTimestamps,value:reproducibleFileOrder,value:reproducibleFileTimestamp')
    }
}
