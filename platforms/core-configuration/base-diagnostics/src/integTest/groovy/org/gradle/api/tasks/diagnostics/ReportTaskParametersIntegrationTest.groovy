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

package org.gradle.api.tasks.diagnostics

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter

class ReportTaskParametersIntegrationTest extends AbstractIntegrationSpec {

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
            text = 'version'
            outputFile = layout.buildDirectory.file('produced.txt')
        }
    """

    def setup() {
        createDirs("sub")
        settingsFile """
            rootProject.name = 'root'
            include 'sub'
        """
    }

    def "TaskReportTask values are one value in two forms in the Groovy DSL"() {
        buildFile """
            tasks.register('myTasks', TaskReportTask) {
                parameters.configure {
                    showDetail = true
                    displayGroup = 'g1'
                    displayGroups.add('g2')
                    showTypes = false
                    showProvenance = false
                }
                println("parameters type: " + (parameters instanceof TaskReportTaskParameters))
                println("detail eager: " + detail)
                println("displayGroup eager: " + displayGroup)
                println("displayGroups eager: " + displayGroups)
                println("showTypes same: " + showTypes.is(parameters.showTypes))
                println("showProvenance same: " + showProvenance.is(parameters.showProvenance))
                println("projectReportDirectory same: " + projectReportDirectory.is(parameters.projectReportDirectory))
                showDetail = false
                displayGroup = 'build'
                displayGroups = ['g3']
                displayGroups.add('g4')
                println("showDetail lazy: " + parameters.showDetail.get())
                println("displayGroup lazy: " + parameters.displayGroup.get())
                println("displayGroups lazy: " + parameters.displayGroups.get())
                println("outputFile default: " + outputFile)
                outputFile = file('out/first.txt')
                println("outputFile lazy: " + parameters.outputFile.get().asFile.name)
                parameters.outputFile = layout.projectDirectory.file('out/tasks.txt')
                println("outputFile eager: " + outputFile.name)
                println("projects default: " + projects*.name)
                projects = [] as Set
                println("projects lazy empty: " + parameters.projects.get()*.name)
                projects.add(project)
                println("projects eager: " + projects*.name)
                println("projects lazy: " + parameters.projects.get()*.name)
            }
        """

        when:
        succeeds("myTasks")

        then:
        outputContains("parameters type: true")
        outputContains("detail eager: true")
        outputContains("displayGroup eager: g1")
        outputContains("displayGroups eager: [g2]")
        outputContains("showTypes same: true")
        outputContains("showProvenance same: true")
        outputContains("projectReportDirectory same: true")
        outputContains("showDetail lazy: false")
        outputContains("displayGroup lazy: build")
        outputContains("displayGroups lazy: [g2, g3, g4]")
        outputContains("outputFile default: null")
        outputContains("outputFile lazy: first.txt")
        outputContains("outputFile eager: tasks.txt")
        outputContains("projects default: [root]")
        outputContains("projects lazy empty: []")
        outputContains("projects eager: [root]")
        outputContains("projects lazy: [root]")
        file("out/tasks.txt").text.contains("Tasks runnable from root project 'root'")
        !file("out/first.txt").exists()
    }

    def "TaskReportTask values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            tasks.register<TaskReportTask>("myTasks") {
                parameters.configure {
                    showDetail = true
                    displayGroup = "help"
                    showTypes = false
                    showProvenance = false
                    outputFile = layout.projectDirectory.file("out/tasks.txt")
                }
                val typed: TaskReportTaskParameters = parameters
                println("detail eager: " + isDetail)
                println("outputFile eager: " + outputFile!!.name)
                setShowDetail(false)
                displayGroups = listOf("g1")
                println("showDetail lazy: " + typed.showDetail.get())
                println("displayGroups lazy: " + typed.displayGroups.get())
                println("projects eager: " + projects.map { it.name })
            }
            tasks.named<PropertyReportTask>("properties") {
                parameters.configure {
                    property = "version"
                }
                val typed: PropertyReportTaskParameters = parameters
                println("property same: " + (property === typed.property))
            }
        """

        when:
        succeeds("myTasks", "properties")

        then:
        outputContains("detail eager: true")
        outputContains("outputFile eager: tasks.txt")
        outputContains("showDetail lazy: false")
        outputContains("displayGroups lazy: [g1]")
        outputContains("projects eager: [root]")
        outputContains("property same: true")
        outputContains("version: unspecified")
        file("out/tasks.txt").text.contains("Help tasks")
    }

    def "command-line options of the tasks report write parameters"() {
        buildFile """
            tasks.named('tasks', TaskReportTask) {
                doFirst { t ->
                    println("showDetail: " + t.parameters.showDetail.get())
                    println("displayGroup: " + t.parameters.displayGroup.getOrNull())
                    println("displayGroups: " + t.parameters.displayGroups.get())
                    println("showTypes: " + t.parameters.showTypes.get())
                }
            }
        """

        when:
        succeeds("tasks", "--all", "--group", "help")

        then:
        outputContains("showDetail: true")
        outputContains("displayGroup: help")
        outputContains("displayGroups: []")
        outputContains("showTypes: false")
        outputContains("Help tasks")

        when:
        succeeds("tasks", "--groups", "help", "--groups", "other", "--types")

        then:
        outputContains("showDetail: false")
        outputContains("displayGroup: null")
        outputContains("displayGroups: [help, other]")
        outputContains("showTypes: true")
    }

    // The report model is computed when the configuration cache entry is stored, before the producer runs. Gradle 9.9.3 fails the same way
    def "property of the properties report bound to a task output gives the dependency and is read at execution, without the configuration cache"() {
        buildFile """
            ${PRODUCER}
            tasks.named('properties', PropertyReportTask) {
                parameters.property = producer.flatMap { it.outputFile }.map { it.asFile.text }
            }
        """

        when:
        if (GradleContextualExecuter.configCache) {
            fails("properties")
        } else {
            succeeds("properties")
        }

        then:
        executedAndNotSkipped(":producer")
        if (GradleContextualExecuter.configCache) {
            failure.assertHasCause("Querying the mapped value of flatmap(provider(task 'producer', class Producer)) before task ':producer' has completed is not supported")
        } else {
            executedAndNotSkipped(":properties")
            outputContains("version: unspecified")
            outputDoesNotContain("rootProject: ")
        }
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            tasks.register('myTasks', TaskReportTask) {
                parameters.configure {
                    displayGroup = 'help'
                    showTypes = false
                    showProvenance = false
                    outputFile = layout.buildDirectory.file('reports/tasks.txt')
                    projects = [project] as Set
                }
            }
            tasks.named('properties', PropertyReportTask) {
                parameters.configure {
                    property = 'description'
                    outputFile = layout.buildDirectory.file('reports/properties.txt')
                }
            }
            description = 'the root'
        """

        when:
        succeeds("myTasks", "properties", "projects", "--configuration-cache")

        then:
        configurationCache.assertStateStored()
        file("build/reports/tasks.txt").text.contains("Tasks runnable from root project 'root'")
        file("build/reports/properties.txt").text.contains("description: the root")
        outputContains("\\--- Project ':sub'")

        when:
        file("build/reports").deleteDir()
        succeeds("myTasks", "properties", "projects", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        file("build/reports/tasks.txt").text.contains("Tasks runnable from root project 'root'")
        file("build/reports/properties.txt").text.contains("description: the root")
        outputContains("\\--- Project ':sub'")
    }

    def "built-in report tasks are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        succeeds("tasks", "--all", "--configuration-cache")

        then:
        configurationCache.assertStateStored()
        outputContains("Help tasks")

        when:
        succeeds("tasks", "--all", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        outputContains("Help tasks")
    }

    def "input and output names of the report tasks are those of Gradle 9"() {
        buildFile """
            ${NAMES}
            tasks.register('printNames') {
                def ts = ['tasks', 'properties', 'projects'].collect { tasks.named(it).get() }
                doLast {
                    ts.each { println("NAMES \${it.name}: " + names(it).join(',')) }
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES tasks: output:outputFile')
        outputContains('NAMES properties: output:outputFile,value:property')
        outputContains('NAMES projects: output:outputFile')
    }
}
