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

package org.gradle.api

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class ConfigureWithActionIntegrationTest extends AbstractIntegrationSpec {

    def "can configure with an action from the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            val configuredConfigurations = configurations.configure { create("fromAction") }
            println("configurations: \${configurations.findByName("fromAction") != null}, same=\${configuredConfigurations === configurations}")

            repositories.mavenCentral { name = "fromAction" }
            val configuredRepositories = repositories.configure { remove(getByName("fromAction")) }
            println("repositories: \${repositories.findByName("fromAction") == null}, same=\${configuredRepositories === repositories}")

            tasks.test.get().run {
                val configuredReports = reports.configure { getByName("junitXml").required = false }
                val configuredReport = reports.html.configure { required = false }
                println("reports: \${reports.junitXml.required.get()}, same=\${configuredReports === reports}")
                println("report: \${reports.html.required.get()}, same=\${configuredReport === reports.html}")
            }
        """

        when:
        run "help"

        then:
        outputContains("configurations: true, same=true")
        outputContains("repositories: true, same=true")
        outputContains("reports: false, same=true")
        outputContains("report: false, same=true")
    }

    def "extension functions named configure are preferred over the action methods from the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            fun <T : Any> NamedDomainObjectContainer<T>.configure(block: NamedDomainObjectContainer<T>.() -> Unit): String = "container extension"
            fun ArtifactRepositoryContainer.configure(block: ArtifactRepositoryContainer.() -> Unit): String = "repositories extension"
            fun org.gradle.api.reporting.Report.configure(block: org.gradle.api.reporting.Report.() -> Unit): String = "report extension"

            println("configurations: " + configurations.configure { })
            println("repositories: " + repositories.configure { })
            println("report: " + tasks.test.get().reports.html.configure { })
        """

        when:
        run "help"

        then:
        outputContains("configurations: container extension")
        outputContains("repositories: repositories extension")
        outputContains("report: report extension")
    }

    def "closure is still preferred over action from the Groovy DSL"() {
        buildFile """
            def task = tasks.register("foo").get()
            task.configure { description = "configured by closure" }
            println("task: \${task.description}")

            configurations.configure {
                fromClosure
            }
            println("configurations: \${configurations.findByName("fromClosure") != null}")

            configurations.configure({ it.create("fromAction") } as Action)
            println("action: \${configurations.findByName("fromAction") != null}")
        """

        when:
        run "help"

        then:
        outputContains("task: configured by closure")
        outputContains("configurations: true")
        outputContains("action: true")
    }
}
