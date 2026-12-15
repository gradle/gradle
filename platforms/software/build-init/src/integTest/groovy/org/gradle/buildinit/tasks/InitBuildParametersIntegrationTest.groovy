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

package org.gradle.buildinit.tasks

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class InitBuildParametersIntegrationTest extends AbstractIntegrationSpec {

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
            text = 'produced-project'
            outputFile = layout.buildDirectory.file('produced.txt')
        }
    """

    def setup() {
        executer.withRepositoryMirrors()
        mirrorMavenCentralForInit()
    }

    def "InitBuild values are one value in two forms in the Groovy DSL"() {
        buildFile """
            import org.gradle.buildinit.InsecureProtocolOption

            tasks.named('init', InitBuild) {
                parameters.configure {
                    type = 'basic'
                    dsl = 'groovy'
                    projectName = 'lazy-project'
                    packageName = 'org.lazy'
                    testFramework = 'junit'
                    useDefaults = true
                    allowFileOverwrite = true
                    splitProject = false
                    useIncubating = false
                    javaVersion = '17'
                    comments = false
                    insecureProtocol = InsecureProtocolOption.FAIL
                    projectDirectory = layout.projectDirectory.dir('generated')
                }
                println("parameters type: " + (parameters instanceof InitBuildParameters))
                println("eager: " + [type, dsl, projectName, packageName, testFramework])
                println("same objects: " + [useDefaults.is(parameters.useDefaults), allowFileOverwrite.is(parameters.allowFileOverwrite), splitProject.is(parameters.splitProject), useIncubating.is(parameters.useIncubating), javaVersion.is(parameters.javaVersion), comments.is(parameters.comments), insecureProtocol.is(parameters.insecureProtocol), projectDirectory.is(parameters.projectDirectory)])

                dsl = 'kotlin'
                projectName = 'eager-project'
                packageName = null
                testFramework = null
                println("lazy: " + [parameters.type.get(), parameters.dsl.get(), parameters.projectName.get(), parameters.packageName.orNull, parameters.testFramework.orNull])
                println("eager defaults: " + [packageName, testFramework])
            }
        """

        when:
        succeeds("init")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [basic, groovy, lazy-project, org.lazy, junit]")
        outputContains("same objects: [true, true, true, true, true, true, true, true]")
        outputContains("lazy: [basic, kotlin, eager-project, null, null]")
        outputContains("eager defaults: [, null]")
        file("generated/settings.gradle.kts").text.contains('rootProject.name = "eager-project"')
    }

    def "computed defaults are not values of parameters"() {
        buildFile """
            def t = tasks.named('init', InitBuild).get()
            println("eager: " + [t.type, t.dsl, t.projectName == projectDir.name, t.packageName])
            println("lazy: " + [t.parameters.type.orNull, t.parameters.dsl.orNull, t.parameters.projectName.orNull, t.parameters.packageName.orNull])
        """

        when:
        succeeds("help")

        then:
        outputContains("eager: [basic, kotlin, true, ]")
        outputContains("lazy: [null, null, null, null]")
    }

    def "InitBuild values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            tasks.named<InitBuild>("init") {
                parameters.configure {
                    type = "basic"
                    dsl = "kotlin"
                    projectName = "lazy-project"
                    useDefaults = true
                    projectDirectory = layout.projectDirectory.dir("generated")
                }
                val typed: InitBuildParameters = parameters
                println("eager: " + listOf(type, dsl, projectName))
                setDsl("groovy")
                println("lazy: " + typed.dsl.get())
            }
        """

        when:
        succeeds("init")

        then:
        outputContains("eager: [basic, kotlin, lazy-project]")
        outputContains("lazy: groovy")
        file("generated/settings.gradle").text.contains("rootProject.name = 'lazy-project'")
    }

    def "command-line options write parameters"() {
        buildFile """
            tasks.named('init', InitBuild) {
                doFirst { t ->
                    def p = t.parameters
                    println("options: " + [p.type.get(), p.dsl.get(), p.projectName.get(), p.useDefaults.get(), p.comments.get(), p.projectDirectory.get().asFile.name])
                }
            }
        """

        when:
        succeeds("init", "--type", "basic", "--dsl", "groovy", "--project-name", "from-option", "--use-defaults", "--no-comments", "--into", "generated")

        then:
        outputContains("options: [basic, groovy, from-option, true, false, generated]")
        file("generated/settings.gradle").text.contains("rootProject.name = 'from-option'")
    }

    def "help shows the options of Gradle 9"() {
        when:
        succeeds("help", "--task", "init")

        then:
        def options = output.readLines().findAll { it.matches(/^\s+--[a-z0-9-]+\s.*/) }.collect { it.trim().split(/\s+/)[0] }
        // Printed by Gradle 9.9.3
        options == ["--comments", "--no-comments", "--dsl", "--incubating", "--no-incubating", "--insecure-protocol", "--into", "--java-version", "--overwrite", "--no-overwrite", "--package", "--project-name", "--split-project", "--no-split-project", "--test-framework", "--type", "--use-defaults", "--no-use-defaults", "--rerun"]
    }

    def "the build init plugin sets conventions on parameters"() {
        buildFile """
            def p = tasks.named('init', InitBuild).get().parameters
            println("conventions: " + [p.useDefaults.get(), p.insecureProtocol.get(), p.allowFileOverwrite.get(), p.comments.get(), p.projectDirectory.get().asFile == projectDir])
            p.comments = false
            println("user value wins: " + p.comments.get())
            p.comments.unset()
            println("after unset: " + p.comments.get())
        """

        when:
        succeeds("help", "-Porg.gradle.buildinit.comments=false")

        then:
        outputContains("conventions: [false, WARN, false, false, true]")
        outputContains("user value wins: false")
        outputContains("after unset: false")

        when:
        succeeds("help")

        then:
        outputContains("conventions: [false, WARN, false, true, true]")
        outputContains("after unset: true")
    }

    def "projectName bound to a task output gives the dependency and is read at execution"() {
        buildFile """
            ${PRODUCER}
            tasks.named('init', InitBuild) {
                parameters.configure {
                    type = 'basic'
                    dsl = 'groovy'
                    useDefaults = true
                    projectDirectory = layout.projectDirectory.dir('generated')
                    projectName = producer.flatMap { it.outputFile }.map { it.asFile.text }
                }
            }
        """

        when:
        succeeds("init")

        then:
        executedAndNotSkipped(":producer", ":init")
        file("generated/settings.gradle").text.contains("rootProject.name = 'produced-project'")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            tasks.named('init', InitBuild) {
                parameters.configure {
                    type = 'basic'
                    dsl = 'groovy'
                    useDefaults = true
                    projectName = providers.gradleProperty('name')
                    projectDirectory = layout.projectDirectory.dir('generated')
                }
            }
        """

        when:
        succeeds("init", "--configuration-cache", "-Pname=cached")

        then:
        configurationCache.assertStateStored()
        file("generated/settings.gradle").text.contains("rootProject.name = 'cached'")

        when:
        file("generated").deleteDir()
        succeeds("init", "--configuration-cache", "-Pname=cached")

        then:
        configurationCache.assertStateLoaded()
        file("generated/settings.gradle").text.contains("rootProject.name = 'cached'")
    }

    def "input names of the init task are those of Gradle 9"() {
        buildFile """
            ${NAMES}
            tasks.register('printNames') {
                def t = tasks.named('init').get()
                doLast { println("NAMES init: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES init: value:allowFileOverwrite,value:comments,value:dsl,value:insecureProtocol,value:javaVersion,value:packageName,value:projectName,value:splitProject,value:testFramework,value:type,value:useDefaults,value:useIncubating')
    }
}
