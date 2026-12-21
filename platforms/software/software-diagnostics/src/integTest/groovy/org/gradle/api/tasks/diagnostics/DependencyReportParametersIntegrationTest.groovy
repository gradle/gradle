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

class DependencyReportParametersIntegrationTest extends AbstractIntegrationSpec {

    private static final String NAMES_IMPORTS = """
        import org.gradle.internal.properties.PropertyVisitor
        import org.gradle.internal.properties.bean.PropertyWalker
        import org.gradle.internal.reflect.validation.TypeValidationContext
    """

    private static final String NAMES = """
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
        createDirs("lib")
        settingsFile """
            rootProject.name = 'root'
            include 'lib'
        """
        file("lib/build.gradle") << "plugins { id 'java-library' }"
    }

    def "dependency report values are one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }
            dependencies { implementation(project(':lib')) }
            tasks.named('dependencies', DependencyReportTask) {
                println("parameters type: " + (parameters instanceof AbstractDependencyReportTaskParameters))
                println("configurations default: " + configurations)
                println("configurations lazy default: " + parameters.configurations.orNull)
                parameters.configurations.add(project.configurations.compileClasspath)
                println("configurations after lazy add to no value: " + configurations)
                parameters.configurations = [project.configurations.compileClasspath]
                println("configurations eager: " + configurations*.name)
                setConfiguration('runtimeClasspath')
                println("configurations lazy: " + parameters.configurations.get()*.name)
                configurations = [project.configurations.compileClasspath, project.configurations.runtimeClasspath] as Set
                println("configurations lazy after set: " + parameters.configurations.get()*.name.sort())
                configurations = null
                println("configurations after null: " + configurations)
                parameters.configurations = [project.configurations.compileClasspath]
            }
        """

        when:
        succeeds("dependencies")

        then:
        outputContains("parameters type: true")
        outputContains("configurations default: null")
        outputContains("configurations lazy default: null")
        outputContains("configurations after lazy add to no value: null")
        outputContains("configurations eager: [compileClasspath]")
        outputContains("configurations lazy: [runtimeClasspath]")
        outputContains("configurations lazy after set: [compileClasspath, runtimeClasspath]")
        outputContains("configurations after null: null")
        outputContains("compileClasspath - Compile classpath for source set 'main'.")
        outputDoesNotContain("runtimeClasspath - ")
    }

    def "dependency insight values are one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }
            dependencies { implementation(project(':lib')) }
            tasks.named('dependencyInsight', DependencyInsightReportTask) {
                println("parameters type: " + (parameters instanceof DependencyInsightReportTaskParameters))
                println("configuration convention: " + configuration.name)
                println("configuration lazy convention: " + parameters.configuration.get().name)
                parameters.configuration = project.configurations.runtimeClasspath
                println("configuration eager: " + configuration.name)
                setConfiguration('compileClasspath')
                println("configuration lazy: " + parameters.configuration.get().name)
                println("dependencySpec default: " + parameters.dependencySpec.present)
                setDependencySpec('lib')
                println("dependencySpec set: " + parameters.dependencySpec.present)
                parameters.showSinglePathToDependency = true
                println("showSinglePath eager: " + showSinglePathToDependency)
                showSinglePathToDependency = false
                println("showSinglePath lazy: " + parameters.showSinglePathToDependency.get())
                println("showingAllVariants same: " + showingAllVariants.is(parameters.showingAllVariants))
            }
        """

        when:
        succeeds("dependencyInsight")

        then:
        outputContains("parameters type: true")
        outputContains("configuration convention: compileClasspath")
        outputContains("configuration lazy convention: compileClasspath")
        outputContains("configuration eager: runtimeClasspath")
        outputContains("configuration lazy: compileClasspath")
        outputContains("dependencySpec default: false")
        outputContains("dependencySpec set: true")
        outputContains("showSinglePath eager: true")
        outputContains("showSinglePath lazy: false")
        outputContains("showingAllVariants same: true")
        outputContains("\\--- compileClasspath")
    }

    def "dependency report values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }
            dependencies { implementation(project(":lib")) }
            tasks.named<DependencyReportTask>("dependencies") {
                parameters.configure {
                    configurations.set(setOf(project.configurations["compileClasspath"]))
                }
                val typed: AbstractDependencyReportTaskParameters = parameters
                println("configurations eager: " + configurations!!.map { it.name })
                setConfiguration("runtimeClasspath")
                println("configurations lazy: " + typed.configurations.get().map { it.name })
            }
            tasks.named<DependencyInsightReportTask>("dependencyInsight") {
                parameters.configure {
                    configuration = project.configurations.runtimeClasspath
                    showSinglePathToDependency = true
                    showingAllVariants = false
                }
                val typed: DependencyInsightReportTaskParameters = parameters
                setDependencySpec("lib")
                println("configuration eager: " + configuration!!.name)
                println("showSinglePath eager: " + isShowSinglePathToDependency)
                println("dependencySpec lazy: " + typed.dependencySpec.isPresent)
            }
        """

        when:
        succeeds("dependencies", "dependencyInsight")

        then:
        outputContains("configurations eager: [compileClasspath]")
        outputContains("configurations lazy: [runtimeClasspath]")
        outputContains("configuration eager: runtimeClasspath")
        outputContains("showSinglePath eager: true")
        outputContains("dependencySpec lazy: true")
        outputContains("runtimeClasspath - Runtime classpath of source set 'main'.")
        outputContains("\\--- runtimeClasspath")
    }

    def "command-line options of the dependency reports write parameters"() {
        buildFile """
            plugins { id 'java' }
            dependencies { implementation(project(':lib')) }
            // Command-line options are applied before the task graph is ready. The configurations are not stored in the configuration cache
            gradle.taskGraph.whenReady { graph ->
                [graph.findTask(':dependencies'), graph.findTask(':dependencyInsight')].each { t ->
                    if (t instanceof DependencyReportTask) {
                        println("dependencies configurations: " + t.parameters.configurations.get()*.name)
                    }
                    if (t instanceof DependencyInsightReportTask) {
                        println("insight configuration: " + t.parameters.configuration.get().name)
                        println("insight spec: " + t.parameters.dependencySpec.present)
                        println("insight single path: " + t.parameters.showSinglePathToDependency.get())
                        println("insight all variants: " + t.parameters.showingAllVariants.get())
                    }
                }
            }
        """

        when:
        succeeds("dependencies", "--configuration", "runtimeClasspath")

        then:
        outputContains("dependencies configurations: [runtimeClasspath]")
        outputContains("runtimeClasspath - Runtime classpath of source set 'main'.")
        outputDoesNotContain("compileClasspath - ")

        when:
        succeeds("dependencyInsight", "--dependency", "lib", "--configuration", "runtimeClasspath", "--single-path", "--all-variants")

        then:
        outputContains("insight configuration: runtimeClasspath")
        outputContains("insight spec: true")
        outputContains("insight single path: true")
        outputContains("insight all variants: true")
        outputContains("\\--- runtimeClasspath")
    }

    def "showSinglePathToDependency bound to a task output gives the dependency and is read at execution"() {
        buildFile """
            plugins { id 'java' }
            dependencies { implementation(project(':lib')) }
            ${PRODUCER}
            tasks.named('dependencyInsight', DependencyInsightReportTask) {
                setDependencySpec('lib')
                parameters.showSinglePathToDependency = producer.flatMap { it.outputFile }.map { it.asFile.text.toBoolean() }
                doLast { t -> println("single path at execution: " + t.showSinglePathToDependency) }
            }
        """

        when:
        succeeds("dependencyInsight")

        then:
        executedAndNotSkipped(":producer", ":dependencyInsight")
        outputContains("single path at execution: true")
    }

    def "plugin conventions show in parameters and a user value wins"() {
        buildFile """
            plugins {
                id 'java'
                id 'project-report'
            }
            tasks.named('taskReport', TaskReportTask) {
                println("taskReport outputFile convention: " + parameters.outputFile.get().asFile.path.replace(File.separatorChar, (char) '/').substring(projectDir.path.length()))
                println("taskReport projects convention: " + parameters.projects.get()*.name)
                parameters.outputFile = layout.buildDirectory.file('custom/tasks.txt')
                println("taskReport outputFile eager: " + outputFile.name)
            }
            tasks.named('htmlDependencyReport', org.gradle.api.reporting.dependencies.HtmlDependencyReportTask) {
                println("html parameters type: " + (parameters instanceof org.gradle.api.reporting.dependencies.HtmlDependencyReportTaskParameters))
                println("html reports same: " + reports.is(parameters.reports))
                println("html projects convention: " + parameters.projects.get()*.name)
                parameters.reports { html.outputLocation = layout.buildDirectory.dir('custom/html') }
            }
            tasks.named('dependencyInsight', DependencyInsightReportTask) {
                println("insight configuration convention: " + parameters.configuration.get().name)
            }
        """

        when:
        succeeds("taskReport", "htmlDependencyReport", "dependencyInsight", "--dependency", "lib", "--configuration", "runtimeClasspath")

        then:
        outputContains("taskReport outputFile convention: /build/reports/project/tasks.txt")
        outputContains("taskReport projects convention: [root]")
        outputContains("taskReport outputFile eager: tasks.txt")
        outputContains("html parameters type: true")
        outputContains("html reports same: true")
        outputContains("html projects convention: [root]")
        outputContains("insight configuration convention: compileClasspath")
        file("build/custom/tasks.txt").exists()
        !file("build/reports/project/tasks.txt").exists()
        file("build/custom/html/index.html").exists()
    }

    def "dependency reports with values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            plugins {
                id 'java'
                id 'project-report'
            }
            dependencies { implementation(project(':lib')) }
            tasks.named('dependencyReport', DependencyReportTask) {
                parameters.configurations = [project.configurations.runtimeClasspath]
            }
            tasks.named('dependencyInsight', DependencyInsightReportTask) {
                parameters.configuration = project.configurations.runtimeClasspath
                parameters.showSinglePathToDependency = true
                setDependencySpec('lib')
            }
        """

        when:
        succeeds("dependencyReport", "htmlDependencyReport", "dependencyInsight", "dependencies", "--configuration", "compileClasspath", "--configuration-cache")

        then:
        configurationCache.assertStateStored()
        file("build/reports/project/dependencies.txt").text.contains("runtimeClasspath - Runtime classpath of source set 'main'.")
        !file("build/reports/project/dependencies.txt").text.contains("compileClasspath - ")
        file("build/reports/project/dependencies/index.html").exists()
        outputContains("compileClasspath - Compile classpath for source set 'main'.")
        outputContains("\\--- runtimeClasspath")

        when:
        file("build/reports").deleteDir()
        succeeds("dependencyReport", "htmlDependencyReport", "dependencyInsight", "dependencies", "--configuration", "compileClasspath", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        file("build/reports/project/dependencies.txt").text.contains("runtimeClasspath - Runtime classpath of source set 'main'.")
        !file("build/reports/project/dependencies.txt").text.contains("compileClasspath - ")
        file("build/reports/project/dependencies/index.html").exists()
        outputContains("compileClasspath - Compile classpath for source set 'main'.")
        outputContains("\\--- runtimeClasspath")
    }

    def "input and output names of the dependency report tasks are those of Gradle 9"() {
        buildFile """
            ${NAMES_IMPORTS}
            plugins { id 'java'; id 'project-report' }
            ${NAMES}
            tasks.named('dependencyInsight') { setDependencySpec('foo') }
            tasks.register('printNames') {
                def ts = ['dependencies', 'dependencyInsight', 'taskReport', 'propertyReport', 'dependencyReport', 'htmlDependencyReport'].collect { tasks.named(it).get() }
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
        outputContains('NAMES dependencies: output:outputFile')
        outputContains('NAMES dependencyInsight: value:rootComponentProperty')
        outputContains('NAMES taskReport: output:outputFile')
        outputContains('NAMES propertyReport: output:outputFile,value:property')
        outputContains('NAMES dependencyReport: output:outputFile')
        outputContains('NAMES htmlDependencyReport: output:outputFile,output:reports.enabledReports.html.outputLocation,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required')
    }
}
