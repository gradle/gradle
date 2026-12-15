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

package org.gradle.api.tasks.wrapper

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class WrapperParametersIntegrationTest extends AbstractIntegrationSpec {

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
            text = 'producedsum'
            outputFile = layout.buildDirectory.file('produced.txt')
        }
    """

    private Properties wrapperProperties(String path = "gradle/wrapper/gradle-wrapper.properties") {
        def properties = new Properties()
        file(path).withInputStream { properties.load(it) }
        properties
    }

    def "Wrapper values are one value in two forms in the Groovy DSL"() {
        buildFile """
            tasks.named('wrapper', Wrapper) {
                parameters.configure {
                    gradleVersion = '8.0'
                    distributionType = Wrapper.DistributionType.ALL
                    distributionSha256Sum = 'lazysum'
                    distributionBase = Wrapper.PathBase.PROJECT
                    distributionPath = 'lazy/dists'
                    archiveBase = Wrapper.PathBase.PROJECT
                    archivePath = 'lazy/archives'
                    scriptFile = layout.projectDirectory.file('tools/gradlew')
                    jarFile = layout.projectDirectory.file('tools/wrapper/w.jar')
                    networkTimeout = 1234
                    retries = 2
                    retryBackOffMs = 10
                    validateDistributionUrl = false
                }
                println("parameters type: " + (parameters instanceof WrapperParameters))
                println("eager: " + [gradleVersion, distributionType, distributionUrl.endsWith('/gradle-8.0-all.zip'), distributionSha256Sum, distributionBase, distributionPath, archiveBase, archivePath])
                println("eager files: " + [scriptFile.name, batchScript.name, jarFile.name, propertiesFile.name])
                println("same objects: " + [networkTimeout.is(parameters.networkTimeout), retries.is(parameters.retries), retryBackOffMs.is(parameters.retryBackOffMs), validateDistributionUrl.is(parameters.validateDistributionUrl)])

                distributionUrl = 'https://example.com/custom.zip'
                gradleVersion = '8.1'
                distributionType = Wrapper.DistributionType.BIN
                distributionPath = 'eager/dists'
                archivePath = 'eager/archives'
                distributionSha256Sum = 'eagersum'
                jarFile = 'other/w.jar'
                println("lazy: " + [parameters.distributionUrl.get(), parameters.gradleVersion.get(), parameters.distributionType.get(), parameters.distributionPath.get(), parameters.archivePath.get(), parameters.distributionSha256Sum.get(), parameters.jarFile.get().asFile.name])
            }
        """

        when:
        succeeds("wrapper")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [8.0, ALL, true, lazysum, PROJECT, lazy/dists, PROJECT, lazy/archives]")
        outputContains("eager files: [gradlew, gradlew.bat, w.jar, w.properties]")
        outputContains("same objects: [true, true, true, true]")
        outputContains("lazy: [https://example.com/custom.zip, 8.1, BIN, eager/dists, eager/archives, eagersum, w.jar]")
        file("tools/gradlew").exists()
        file("tools/gradlew.bat").exists()
        file("other/w.jar").exists()
        def properties = wrapperProperties("other/w.properties")
        properties.distributionUrl == "https://example.com/custom.zip"
        properties.distributionPath == "eager/dists"
        properties.zipStorePath == "eager/archives"
        properties.distributionBase == "PROJECT"
        properties.distributionSha256Sum == "eagersum"
        properties.networkTimeout == "1234"
        properties.retries == "2"
    }

    def "Wrapper values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            tasks.named<Wrapper>("wrapper") {
                parameters.configure {
                    gradleVersion = "8.0"
                    distributionPath = "lazy/dists"
                    networkTimeout = 4321
                    validateDistributionUrl = false
                }
                val typed: WrapperParameters = parameters
                println("eager: " + listOf(gradleVersion, distributionPath, distributionUrl.endsWith("/gradle-8.0-bin.zip")))
                distributionType = Wrapper.DistributionType.ALL
                archivePath = "eager/archives"
                println("lazy: " + listOf(typed.distributionType.get(), typed.archivePath.get()))
            }
        """

        when:
        succeeds("wrapper")

        then:
        outputContains("eager: [8.0, lazy/dists, true]")
        outputContains("lazy: [ALL, eager/archives]")
        def properties = wrapperProperties()
        properties.distributionUrl.endsWith("/gradle-8.0-all.zip")
        properties.distributionPath == "lazy/dists"
        properties.zipStorePath == "eager/archives"
        properties.networkTimeout == "4321"
    }

    def "command-line options write parameters"() {
        buildFile """
            tasks.named('wrapper', Wrapper) {
                doFirst { t ->
                    def p = t.parameters
                    println("options: " + [p.gradleVersion.orNull, p.distributionType.get(), p.distributionSha256Sum.orNull, p.networkTimeout.get(), p.retries.get(), p.validateDistributionUrl.get()])
                    println("url option: " + p.distributionUrl.orNull)
                }
            }
        """

        when:
        succeeds("wrapper", "--gradle-version", "8.0", "--distribution-type", "all", "--gradle-distribution-sha256-sum", "optionsum", "--network-timeout", "99", "--retries", "3", "--no-validate-url")

        then:
        outputContains("options: [8.0, ALL, optionsum, 99, 3, false]")
        outputContains("url option: null")

        when:
        succeeds("wrapper", "--gradle-distribution-url", "https://example.com/option.zip", "--no-validate-url")

        then:
        outputContains("url option: https://example.com/option.zip")
        wrapperProperties().distributionUrl == "https://example.com/option.zip"
    }

    def "help shows the options of Gradle 9"() {
        when:
        succeeds("help", "--task", "wrapper")

        then:
        def options = output.readLines().findAll { it.matches(/^\s+--[a-z0-9-]+\s.*/) }.collect { it.trim().split(/\s+/)[0] }
        // Printed by Gradle 9.9.3
        options == ["--distribution-type", "--gradle-distribution-sha256-sum", "--gradle-distribution-url", "--gradle-version", "--network-timeout", "--retries", "--retry-back-off-ms", "--validate-url", "--no-validate-url", "--rerun"]
    }

    def "values of an existing wrapper properties file are conventions"() {
        file("gradle/wrapper/gradle-wrapper.properties").text = """
            distributionUrl=https\\://services.gradle.org/distributions/gradle-8.0-all.zip
            distributionBase=PROJECT
            distributionPath=existing/dists
            zipStoreBase=PROJECT
            zipStorePath=existing/archives
            networkTimeout=5000
        """.stripIndent().trim()
        buildFile """
            def w = tasks.named('wrapper', Wrapper).get()
            def p = w.parameters
            println("existing: " + [p.distributionType.get(), p.distributionBase.get(), p.distributionPath.get(), p.archiveBase.get(), p.archivePath.get(), p.networkTimeout.get()])
            p.distributionPath = 'mine'
            println("user value wins: " + w.distributionPath)
            p.distributionPath.unset()
            println("after unset: " + w.distributionPath)
            w.distributionUrl = 'https://example.com/custom.zip'
            println("type with a set url: " + p.distributionType.get())
        """

        when:
        succeeds("help")

        then:
        outputContains("existing: [ALL, PROJECT, existing/dists, PROJECT, existing/archives, 5000]")
        outputContains("user value wins: mine")
        outputContains("after unset: existing/dists")
        outputContains("type with a set url: BIN")
    }

    def "distributionSha256Sum bound to a task output gives the dependency and is read at execution"() {
        buildFile """
            ${PRODUCER}
            tasks.named('wrapper', Wrapper) {
                parameters.distributionSha256Sum = producer.flatMap { it.outputFile }.map { it.asFile.text }
                parameters.validateDistributionUrl = false
            }
        """

        when:
        succeeds("wrapper")

        then:
        executedAndNotSkipped(":producer", ":wrapper")
        wrapperProperties().distributionSha256Sum == "producedsum"
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            tasks.named('wrapper', Wrapper) {
                parameters.configure {
                    gradleVersion = providers.gradleProperty('version')
                    distributionPath = 'cached/dists'
                    validateDistributionUrl = false
                }
            }
        """

        when:
        succeeds("wrapper", "--configuration-cache", "-Pversion=8.0")

        then:
        configurationCache.assertStateStored()
        wrapperProperties().distributionUrl.endsWith("/gradle-8.0-bin.zip")
        wrapperProperties().distributionPath == "cached/dists"

        when:
        file("gradle/wrapper").deleteDir()
        succeeds("wrapper", "--configuration-cache", "-Pversion=8.0")

        then:
        configurationCache.assertStateLoaded()
        wrapperProperties().distributionUrl.endsWith("/gradle-8.0-bin.zip")
        wrapperProperties().distributionPath == "cached/dists"
    }

    def "input names of the wrapper task are those of Gradle 9"() {
        buildFile """
            ${NAMES}
            tasks.register('printNames') {
                def t = tasks.named('wrapper').get()
                doLast { println("NAMES wrapper: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES wrapper: output:batchScript,output:jarFile,output:propertiesFile,output:scriptFile,value:archiveBase,value:archivePath,value:distributionBase,value:distributionPath,value:distributionSha256Sum,value:distributionType,value:distributionUrl,value:gradleVersion,value:networkTimeout,value:retries,value:retryBackOffMs,value:validateDistributionUrl')
    }
}
