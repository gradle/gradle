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

package org.gradle.testing.jacoco.plugins

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.testing.jacoco.plugins.fixtures.JacocoCoverage

import static org.gradle.integtests.fixtures.RepoScriptBlockUtil.mavenCentralRepository

class JacocoTaskExtensionParametersKotlinIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        JacocoCoverage.assumeDefaultJacocoWorksOnCurrentJdk()
    }

    def "parameters.jacoco and its block work in the Kotlin DSL"() {
        buildKotlinFile << """
            plugins {
                java
                jacoco
            }

            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            tasks.test {
                parameters.jacoco.destinationFile = layout.buildDirectory.file("custom/kotlin.exec")
                parameters.configure {
                    jacoco {                                   // binds to the parameters, not to the project extension
                        includes.add("org.gradle.*")
                        sessionId = providers.gradleProperty("session")
                    }
                }
                println("destinationFile eager: " + the<JacocoTaskExtension>().destinationFile!!.name)
                println("includes eager: " + the<JacocoTaskExtension>().includes)
                println("sessionId eager: " + the<JacocoTaskExtension>().sessionId)
            }
        """

        when:
        succeeds("test", "--dry-run", "-Psession=kotlinSession")

        then:
        outputContains("destinationFile eager: kotlin.exec")
        outputContains("includes eager: [org.gradle.*]")
        outputContains("sessionId eager: kotlinSession")
    }

    def "each value of the extension is one value in two forms in the Kotlin DSL"() {
        buildKotlinFile << """
            plugins {
                java
                jacoco
            }

            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            tasks.test {
                parameters.configure {
                    jacoco {
                        isEnabledProbe(this)
                        enabled = false
                        destinationFile = layout.buildDirectory.file("lazy.exec")
                        includes.add("lazy.*")
                        excludes.add("lazy.Excluded")
                        excludeClassLoaders.add("lazyLoader")
                        includeNoLocationClasses = true
                        sessionId = "lazySession"
                        dumpOnExit = false
                        output = JacocoTaskExtension.Output.TCP_SERVER
                        address = "lazy.host"
                        port = 1234
                        jmx = true
                        classDumpDirectory = layout.buildDirectory.dir("lazy-dump")
                    }
                }
                configure<JacocoTaskExtension> {
                    println("enabled eager: " + isEnabled)
                    println("destinationFile eager: " + destinationFile!!.name)
                    println("includes eager: " + includes)
                    println("excludes eager: " + excludes)
                    println("excludeClassLoaders eager: " + excludeClassLoaders)
                    println("includeNoLocationClasses eager: " + isIncludeNoLocationClasses)
                    println("sessionId eager: " + sessionId)
                    println("dumpOnExit eager: " + isDumpOnExit)
                    println("output eager: " + output)
                    println("address eager: " + address)
                    println("port eager: " + port)
                    println("jmx eager: " + isJmx)
                    println("classDumpDir eager: " + classDumpDir!!.name)

                    isEnabled = true
                    setDestinationFile(file("build/eager.exec"))
                    includes = listOf("eager.*")
                    excludes = listOf("eager.Excluded")
                    excludeClassLoaders = listOf("eagerLoader")
                    isIncludeNoLocationClasses = false
                    sessionId = "eagerSession"
                    isDumpOnExit = true
                    output = JacocoTaskExtension.Output.FILE
                    address = "eager.host"
                    port = 4321
                    isJmx = false
                    classDumpDir = file("build/eager-dump")
                }
                val lazy = parameters.jacoco
                println("enabled lazy: " + lazy.enabled.get())
                println("destinationFile lazy: " + lazy.destinationFile.get().asFile.name)
                println("includes lazy: " + lazy.includes.get())
                println("excludes lazy: " + lazy.excludes.get())
                println("excludeClassLoaders lazy: " + lazy.excludeClassLoaders.get())
                println("includeNoLocationClasses lazy: " + lazy.includeNoLocationClasses.get())
                println("sessionId lazy: " + lazy.sessionId.get())
                println("dumpOnExit lazy: " + lazy.dumpOnExit.get())
                println("output lazy: " + lazy.output.get())
                println("address lazy: " + lazy.address.get())
                println("port lazy: " + lazy.port.get())
                println("jmx lazy: " + lazy.jmx.get())
                println("classDumpDirectory lazy: " + lazy.classDumpDirectory.get().asFile.name)
            }

            fun isEnabledProbe(parameters: JacocoTaskExtensionParameters) {
                println("block receiver: " + parameters.javaClass.simpleName.substringBefore("_"))
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("block receiver: JacocoTaskExtensionParameters")
        outputContains("enabled eager: false")
        outputContains("destinationFile eager: lazy.exec")
        outputContains("includes eager: [lazy.*]")
        outputContains("excludes eager: [lazy.Excluded]")
        outputContains("excludeClassLoaders eager: [lazyLoader]")
        outputContains("includeNoLocationClasses eager: true")
        outputContains("sessionId eager: lazySession")
        outputContains("dumpOnExit eager: false")
        outputContains("output eager: TCP_SERVER")
        outputContains("address eager: lazy.host")
        outputContains("port eager: 1234")
        outputContains("jmx eager: true")
        outputContains("classDumpDir eager: lazy-dump")
        outputContains("enabled lazy: true")
        outputContains("destinationFile lazy: eager.exec")
        outputContains("includes lazy: [eager.*]")
        outputContains("excludes lazy: [eager.Excluded]")
        outputContains("excludeClassLoaders lazy: [eagerLoader]")
        outputContains("includeNoLocationClasses lazy: false")
        outputContains("sessionId lazy: eagerSession")
        outputContains("dumpOnExit lazy: true")
        outputContains("output lazy: FILE")
        outputContains("address lazy: eager.host")
        outputContains("port lazy: 4321")
        outputContains("jmx lazy: false")
        outputContains("classDumpDirectory lazy: eager-dump")
    }

    def "the Kotlin accessor reaches the parameters of a subclass of Test registered by the build"() {
        buildKotlinFile << """
            plugins {
                java
                jacoco
            }

            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            abstract class MyTest : Test()

            val myTest = tasks.register<MyTest>("myTest") {
                parameters.jacoco.sessionId = "subclass"
            }
            tasks.register("consumer") {
                inputs.file(myTest.flatMap { it.parameters.jacoco.destinationFile })
                doLast { }
            }
        """

        when:
        succeeds("consumer", "--dry-run")

        then:
        outputContains(":myTest SKIPPED")
    }

    def "values set through the Kotlin accessor reach the agent"() {
        buildKotlinFile << """
            plugins {
                java
                jacoco
            }

            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            dependencies {
                testImplementation("junit:junit:4.13")
            }

            tasks.test {
                testLogging.showStandardStreams = true
                parameters.configure {
                    jacoco {
                        destinationFile = layout.buildDirectory.file("custom/kotlin.exec")
                        sessionId = "kotlinSession"
                    }
                }
            }
        """
        file("src/test/java/org/gradle/AgentTest.java") << """
            package org.gradle;
            public class AgentTest {
                @org.junit.Test
                public void printsAgent() {
                    for (String argument : java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                        if (argument.startsWith("-javaagent")) {
                            System.out.println("AGENT " + argument.substring(argument.indexOf('=') + 1));
                        }
                    }
                }
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("destfile=build/custom/kotlin.exec")
        outputContains("sessionid=kotlinSession")
        file("build/custom/kotlin.exec").assertIsFile()
    }

    def "the Kotlin accessor at execution time"() {
        buildKotlinFile << """
            plugins {
                java
                jacoco
            }

            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            dependencies {
                testImplementation("junit:junit:4.13")
            }

            tasks.test {
                parameters.jacoco.sessionId = "atExecution"
                doFirst {
                    val result = try {
                        (this as Test).parameters.jacoco.sessionId.get()
                    } catch (e: Exception) {
                        e.message
                    }
                    println("AT EXECUTION " + result)
                    throw StopExecutionException()
                }
            }
        """

        file("src/test/java/org/gradle/SomeTest.java") << "package org.gradle; public class SomeTest { @org.junit.Test public void ok() {} }"

        when:
        succeeds("test")

        then:
        if (GradleContextualExecuter.configCache) {
            outputContains("AT EXECUTION Cannot get 'jacoco' of task ':test' property 'parameters'. The 'jacoco' plugin adds it")
        } else {
            outputContains("AT EXECUTION atExecution")
        }
    }

    def "without the plugin the Kotlin accessor compiles and fails with a clear message"() {
        buildKotlinFile << """
            plugins {
                java
            }

            tasks.test {
                parameters.jacoco.sessionId = "nope"
            }
        """

        when:
        fails("test", "--dry-run")

        then:
        failure.assertHasCause("Cannot get 'jacoco' of task ':test' property 'parameters'. The 'jacoco' plugin adds it at configuration time to each task it applies to. With the configuration cache it is not available at execution time.")
    }

    def "without the plugin the Kotlin block compiles and fails with a clear message"() {
        buildKotlinFile << """
            plugins {
                java
            }

            tasks.test {
                parameters.configure {
                    jacoco { sessionId = "nope" }
                }
            }
        """

        when:
        fails("test", "--dry-run")

        then:
        failure.assertHasCause("Cannot get 'jacoco' of task ':test' property 'parameters'. The 'jacoco' plugin adds it at configuration time to each task it applies to. With the configuration cache it is not available at execution time.")
    }
}
