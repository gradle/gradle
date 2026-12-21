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

package org.gradle.plugins.ear

import groovy.xml.XmlSlurper
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.test.fixtures.archive.JarTestFixture

class EarParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile "rootProject.name = 'root'"
        file("earLib.jar").createNewFile()
        file("moduleA.jar").createNewFile()
    }

    private def applicationXml() {
        new XmlSlurper().parseText(new JarTestFixture(file('build/libs/root.ear')).content('META-INF/application.xml'))
    }

    def "Ear values are one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'ear' }
            dependencies { earlib files('earLib.jar') }
            tasks.named('ear', Ear) {
                parameters.configure {
                    libDirName = 'APP-INF/lib'
                    generateDeploymentDescriptor = true
                    lib { from('moduleA.jar') }
                    deploymentDescriptor {
                        fileName = 'application.xml'
                        version = '8'
                        applicationName = 'app'
                        initializeInOrder = true
                        description = 'desc'
                        displayName = 'shown'
                        libraryDirectory = 'APP-INF/lib'
                        moduleTypeMappings.put('m.jar', 'java')
                    }
                }
                println("parameters type: " + (parameters instanceof EarParameters))
                def d = deploymentDescriptor
                println("eager: " + [libDirName, generateDeploymentDescriptor.get(), d.fileName, d.version, d.applicationName, d.initializeInOrder, d.description, d.displayName, d.libraryDirectory, d.moduleTypeMappings])

                libDirName = 'lib'
                deploymentDescriptor {
                    displayName = 'eager'
                    module('m.jar', 'ejb')
                    webModule('w.war', '/w')
                    securityRole 'admin'
                    securityRole { roleName = 'user'; description = 'a user' }
                }
                def p = parameters.deploymentDescriptor
                println("lazy: " + [parameters.libDirName.get(), p.displayName.get(), p.modules.get()*.path, p.securityRoles.get()*.roleName, p.moduleTypeMappings.get()])
                println("same objects: " + [generateDeploymentDescriptor.is(parameters.generateDeploymentDescriptor), appDirectory.is(parameters.appDirectory)])
            }
        """

        when:
        succeeds("ear")

        then:
        outputContains("parameters type: true")
        // The plugin's descriptor gives the display name and the description; the block above replaces them
        outputContains("eager: [APP-INF/lib, true, application.xml, 8, app, true, desc, shown, APP-INF/lib, [m.jar:java]]")
        outputContains("lazy: [lib, eager, [m.jar, w.war], [admin, user], [m.jar:ejb, w.war:web]]")
        outputContains("same objects: [true, true]")

        def ear = new JarTestFixture(file('build/libs/root.ear'))
        ear.assertContainsFile("lib/earLib.jar")
        ear.assertContainsFile("lib/moduleA.jar")
        def xml = applicationXml()
        xml.'display-name'.text() == 'eager'
        xml.'application-name'.text() == 'app'
        xml.'library-directory'.text() == 'APP-INF/lib'
        xml.module.ejb*.text() == ['m.jar']
        xml.'security-role'*.'role-name'*.text() == ['admin', 'user']
    }

    def "Ear values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { ear }
            dependencies { "earlib"(files("earLib.jar")) }
            tasks.ear {
                parameters.configure {
                    libDirName = "APP-INF/lib"
                    lib { from("moduleA.jar") }
                    deploymentDescriptor {
                        displayName = "kotlin"
                        initializeInOrder = true
                        securityRoles.add(org.gradle.plugins.ear.descriptor.internal.DefaultEarSecurityRole("admin"))
                    }
                }
                val typed: EarParameters = parameters
                println("eager: " + listOf(libDirName, deploymentDescriptor.displayName, deploymentDescriptor.initializeInOrder, deploymentDescriptor.securityRoles.map { it.roleName }))
                deploymentDescriptor { applicationName = "eagerApp" }
                println("lazy: " + typed.deploymentDescriptor.applicationName.get())
            }
        """

        when:
        succeeds("ear")

        then:
        outputContains("eager: [APP-INF/lib, kotlin, true, [admin]]")
        outputContains("lazy: eagerApp")
        def ear = new JarTestFixture(file('build/libs/root.ear'))
        ear.assertContainsFile("APP-INF/lib/earLib.jar")
        ear.assertContainsFile("APP-INF/lib/moduleA.jar")
        applicationXml().'display-name'.text() == 'kotlin'
    }

    def "deployment descriptor is created late and can be replaced"() {
        buildFile """
            plugins { id 'base' }
            def ear = tasks.register('ear', Ear) {
                archiveBaseName = 'root'
                destinationDirectory = layout.buildDirectory.dir('libs')
                from('moduleA.jar')
            }.get()
            def p = ear.parameters.deploymentDescriptor
            def show = { [p.fileName.get(), p.version.get(), p.displayName.getOrNull(), p.applicationName.getOrNull(), p.securityRoles.get()*.roleName] }

            println("before creation: eager " + ear.deploymentDescriptor + ", lazy " + show())
            p.displayName = 'lazy before creation'
            println("after lazy value without descriptor: eager " + ear.deploymentDescriptor)

            ear.deploymentDescriptor { applicationName = 'created' }
            def created = ear.deploymentDescriptor
            println("after creation: eager " + [created.displayName, created.applicationName] + ", lazy " + show())

            def replacement = new org.gradle.plugins.ear.descriptor.internal.DefaultDeploymentDescriptor(null, objects)
            replacement.version = '7'
            replacement.securityRole('admin')
            ear.deploymentDescriptor = replacement
            println("after replacement: lazy " + show())
            p.displayName = 'lazy after replacement'
            println("replacement reads: " + replacement.displayName + ", old descriptor keeps: " + [created.displayName, created.applicationName])
            created.applicationName = 'changed on old'
            println("old descriptor does not reach parameters: " + p.applicationName.getOrNull())

            ear.deploymentDescriptor = null
            println("after null: eager " + ear.deploymentDescriptor + ", lazy " + show())

            ear.parameters.deploymentDescriptor { applicationName = 'from parameters block' }
            println("parameters block creates: " + ear.deploymentDescriptor?.applicationName)
        """

        when:
        succeeds("ear")

        then:
        outputContains("before creation: eager null, lazy [application.xml, 6, null, null, []]")
        outputContains("after lazy value without descriptor: eager null")
        outputContains("after creation: eager [lazy before creation, created], lazy [application.xml, 6, lazy before creation, created, []]")
        outputContains("after replacement: lazy [application.xml, 7, null, null, [admin]]")
        outputContains("replacement reads: lazy after replacement, old descriptor keeps: [lazy before creation, created]")
        outputContains("old descriptor does not reach parameters: null")
        outputContains("after null: eager null, lazy [application.xml, 6, null, null, []]")
        outputContains("parameters block creates: from parameters block")
        applicationXml().'application-name'.text() == 'from parameters block'
    }

    def "plugin defaults show in parameters as conventions and a user value wins"() {
        buildFile """
            plugins { id 'ear' }
            description = 'project description'
            def ear = tasks.named('ear').get()
            println("conventions: " + [ear.parameters.libDirName.get(), ear.parameters.appDirectory.get().asFile.name, ear.parameters.generateDeploymentDescriptor.get()])
            println("descriptor from plugin: " + [ear.parameters.deploymentDescriptor.displayName.get(), ear.parameters.deploymentDescriptor.description.get()])
            ear.parameters.libDirName.convention('other')
            println("convention replaced: " + ear.libDirName)
            ear.libDirName = 'user'
            ear.parameters.libDirName.convention('again')
            println("user value: " + ear.parameters.libDirName.get())
            ear.parameters.deploymentDescriptor.displayName.convention('convention')
            println("plugin display name is an explicit value: " + ear.deploymentDescriptor.displayName)

            def bare = tasks.register('bareEar', Ear).get()
            println("other Ear task: " + [bare.libDirName, bare.deploymentDescriptor.is(bare.deploymentDescriptor), bare.parameters.deploymentDescriptor.displayName.getOrNull()])
        """

        when:
        succeeds("help")

        then:
        outputContains("conventions: [lib, application, true]")
        outputContains("descriptor from plugin: [root, project description]")
        outputContains("convention replaced: other")
        outputContains("user value: user")
        outputContains("plugin display name is an explicit value: root")
        // The plugin's convention mapping creates a new, unattached descriptor on each read for other Ear tasks, as in Gradle 9
        outputContains("other Ear task: [lib, false, null]")
    }

    // The configuration cache evaluates the destination of the lib spec when it stores the task, as in Gradle 9, where libDirName could not be bound at all
    def "library directory name bound to another task's output runs that task first, without the configuration cache"() {
        buildFile """
            plugins { id 'ear' }
            dependencies { earlib files('earLib.jar') }
            abstract class Producer extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction void produce() { outputFile.get().asFile.text = 'GENERATED/lib' }
            }
            def producer = tasks.register('producer', Producer) {
                outputFile = layout.buildDirectory.file('libDirName.txt')
            }
            tasks.named('ear', Ear) {
                // map() fails when it is queried before the producer completed
                parameters.libDirName = producer.flatMap { it.outputFile }.map { it.asFile.text }
            }
        """

        when:
        if (GradleContextualExecuter.configCache) {
            fails("ear")
        } else {
            succeeds("ear")
        }

        then:
        if (GradleContextualExecuter.configCache) {
            failure.assertHasErrorOutput("Configuration cache state could not be cached")
            failure.assertHasCause("Querying the mapped value of flatmap(provider(task 'producer', class Producer)) before task ':producer' has completed is not supported")
        } else {
            executedAndNotSkipped(":producer", ":ear")
            new JarTestFixture(file('build/libs/root.ear')).assertContainsFile("GENERATED/lib/earLib.jar")
            assert applicationXml().'library-directory'.text() == 'GENERATED/lib'
        }
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            plugins { id 'ear' }
            dependencies { earlib files('earLib.jar') }
            tasks.named('ear', Ear) {
                parameters.configure {
                    libDirName = providers.gradleProperty('libDir')
                    deploymentDescriptor {
                        displayName = providers.gradleProperty('shown')
                        modules.add(new org.gradle.plugins.ear.descriptor.internal.DefaultEarModule('m.jar'))
                    }
                }
                // The generated descriptor passes the copy action that drops a descriptor found in the archive, so the task has none after the copy, as in Gradle 9
                doLast { println("at execution: " + [libDirName, deploymentDescriptor]) }
            }
        """

        when:
        succeeds("ear", "--configuration-cache", "-PlibDir=CC/lib", "-Pshown=cached")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [CC/lib, null]")
        new JarTestFixture(file('build/libs/root.ear')).assertContainsFile("CC/lib/earLib.jar")
        applicationXml().'display-name'.text() == 'cached'
        applicationXml().module.ejb*.text() == ['m.jar']

        when:
        file('build/libs/root.ear').delete()
        succeeds("ear", "--configuration-cache", "-PlibDir=CC/lib", "-Pshown=cached")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [CC/lib, null]")
        new JarTestFixture(file('build/libs/root.ear')).assertContainsFile("CC/lib/earLib.jar")
        applicationXml().'display-name'.text() == 'cached'
        applicationXml().module.ejb*.text() == ['m.jar']
    }

    def "input names of an Ear task are those of Gradle 9"() {
        buildFile """
            plugins { id 'ear' }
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
                def t = tasks.named('ear').get()
                doLast { println("NAMES ear: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES ear: output:archiveFile,value:entryCompression,value:generateDeploymentDescriptor,value:libDirName,value:manifestContentCharset,value:metadataCharset,value:preserveFileTimestamps,value:reproducibleFileOrder,value:reproducibleFileTimestamp,value:zip64")
    }
}
