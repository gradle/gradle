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

package org.gradle.api.plugins

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.dsl.GradleDsl

class JavaExecParametersPluginsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        file("src/main/java/Main.java") << """
            import java.lang.management.ManagementFactory;
            import java.util.stream.Collectors;

            public class Main {
                public static void main(String[] args) {
                    System.out.println("ARGS " + String.join(",", args));
                    System.out.println("ENV " + System.getenv("LAZY_ENV"));
                    System.out.println("JVM " + ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                        .filter(a -> a.startsWith("-D") && a.contains("arg") || a.startsWith("-XX:TieredStopAtLevel"))
                        .sorted()
                        .collect(Collectors.joining(",")));
                }
            }
        """
    }

    def "the application plugin sets conventions on the parameters of run"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            plugins { id 'application' }

            application {
                mainClass = 'Main'
                applicationDefaultJvmArgs = ['-Ddefaultarg=1']
            }

            tasks.register('probe') {
                def run = tasks.named('run', JavaExec).get()
                def p = run.parameters
                println("values: " + [p.mainClass.get(), p.jvmArgs.get(), p.classpath.files.collect { it.name }])
                println("eager: " + [run.mainClass.get(), run.jvmArgs, run.classpath.files.collect { it.name }])
                p.mainClass.unset()
                p.jvmArgs.unset()
                p.classpath.unset()
                println("after unset: " + [p.mainClass.get(), p.jvmArgs.get(), p.classpath.files.collect { it.name }])
                p.mainClass.unsetConvention()
                p.jvmArgs.unsetConvention()
                p.classpath.unsetConvention()
                println("after unsetConvention: " + [p.mainClass.orNull, p.jvmArgs.orNull, p.classpath.files.collect { it.name }])
            }
        """

        when:
        succeeds("probe")

        then:
        outputContains("values: [Main, [-Ddefaultarg=1], [main, main]]")
        outputContains("eager: [Main, [-Ddefaultarg=1], [main, main]]")
        outputContains("after unset: [Main, [-Ddefaultarg=1], [main, main]]")
        outputContains("after unsetConvention: [null, null, []]")

        when:
        buildFile << """
            tasks.named('run', JavaExec) {
                parameters.args.add('lazy')
            }
        """
        succeeds("run", "--configuration-cache")

        then:
        configurationCache.assertStateStored()
        outputContains("ARGS lazy")
        outputContains("JVM -Ddefaultarg=1")

        when:
        succeeds("run", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        outputContains("ARGS lazy")
        outputContains("JVM -Ddefaultarg=1")
    }

    def "the JaCoCo plugin registers parameters.jacoco on a JavaExec task in the Groovy DSL"() {
        buildFile """
            plugins {
                id 'application'
                id 'jacoco'
            }
            ${mavenCentralRepository()}

            application { mainClass = 'Main' }
            jacoco.applyTo(tasks.named('run', JavaExec).get())

            tasks.named('run', JavaExec) {
                println("jacoco registered: " + (parameters.extensions.findByName('jacoco') instanceof org.gradle.testing.jacoco.plugins.JacocoTaskExtensionParameters))
                parameters.jacoco.destinationFile = layout.buildDirectory.file('jacoco/custom-groovy.exec')
                println("eager destinationFile: " + jacoco.destinationFile.name)
            }
        """

        when:
        succeeds("run")

        then:
        outputContains("jacoco registered: true")
        outputContains("eager destinationFile: custom-groovy.exec")
        file("build/jacoco/custom-groovy.exec").assertIsFile()
    }

    def "the Kotlin accessor parameters.jacoco works for a JavaExec task"() {
        buildKotlinFile """
            plugins {
                application
                jacoco
            }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}

            application { mainClass = "Main" }
            jacoco.applyTo(tasks.named<JavaExec>("run").get())

            tasks.named<JavaExec>("run") {
                parameters.jacoco.destinationFile = layout.buildDirectory.file("jacoco/custom-kotlin.exec")
                parameters.jacoco { includes = listOf("Main*") }
                println("eager destinationFile: " + the<JacocoTaskExtension>().destinationFile!!.name)
                println("eager includes: " + the<JacocoTaskExtension>().includes)
            }
        """

        when:
        succeeds("run", "--configuration-cache")

        then:
        outputContains("eager destinationFile: custom-kotlin.exec")
        outputContains("eager includes: [Main*]")
        file("build/jacoco/custom-kotlin.exec").assertIsFile()

        when:
        file("build/jacoco/custom-kotlin.exec").delete()
        succeeds("run", "--configuration-cache")

        then:
        file("build/jacoco/custom-kotlin.exec").assertIsFile()
    }

    def "the Spring Boot plugin compiled against Gradle 9 runs bootRun with values set through parameters"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            plugins {
                id 'java'
                id 'org.springframework.boot' version '4.2.0'
            }
            ${mavenCentralRepository()}

            tasks.named('bootRun') {
                parameters.configure {
                    args.add('lazy')
                    environment.put('LAZY_ENV', 'lazy')
                    jvmArgs.add('-Dlazyarg=1')
                }
                println("bootRun parameters: " + (parameters instanceof JavaExecParameters))
            }
        """

        when:
        succeeds("bootRun", "--configuration-cache")

        then:
        configurationCache.assertStateStored()
        outputContains("bootRun parameters: true")
        outputContains("ARGS lazy")
        outputContains("ENV lazy")
        outputContains("JVM -Dlazyarg=1,-XX:TieredStopAtLevel=1")

        when:
        // Gradle 9.9.3 does the same: the first run creates 'build/classes/java/main', which the plugin checked at configuration time
        succeeds("bootRun", "--configuration-cache")
        succeeds("bootRun", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        outputContains("ARGS lazy")
        outputContains("ENV lazy")
        outputContains("JVM -Dlazyarg=1,-XX:TieredStopAtLevel=1")
    }

    def "input names of the run task are those of Gradle 9"() {
        buildFile """
            import org.gradle.internal.properties.PropertyVisitor
            import org.gradle.internal.properties.bean.PropertyWalker
            import org.gradle.internal.reflect.validation.TypeValidationContext

            plugins { id 'application' }

            application { mainClass = 'Main' }

            class Args implements CommandLineArgumentProvider {
                @Input String value = 'x'
                Iterable<String> asArguments() { [value] }
            }

            def names = { Task task ->
                def result = new TreeSet<String>()
                def visitor = [
                    visitInputFileProperty: { String n, Object... rest -> result << "file:" + n },
                    visitInputProperty: { String n, Object... rest -> result << "value:" + n },
                    visitOutputFileProperty: { String n, Object... rest -> result << "output:" + n },
                    visitDestroyableProperty: { Object v -> },
                    visitLocalStateProperty: { Object v -> },
                    visitServiceReference: { String n, Object... rest -> result << "service:" + n },
                    visitIgnoredLazyBackedProperty: { String n, Object v -> }
                ] as PropertyVisitor
                services.get(PropertyWalker).visitProperties(task, TypeValidationContext.NOOP, visitor)
                result
            }

            tasks.named('run', JavaExec) {
                args 'a'
                jvmArgs '-Dx=y'
                argumentProviders.add(new Args())
                jvmArgumentProviders.add(new Args())
            }
            tasks.register('printNames') {
                def r = tasks.named('run').get()
                doLast {
                    println("NAMES run: " + names(r).join(','))
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES run: file:bootstrapClasspath,file:classpath,value:args,value:argumentProviders.$0,value:argumentProviders.$0.value,value:debug,value:debugOptions,value:debugOptions.enabled,value:debugOptions.host,value:debugOptions.port,value:debugOptions.server,value:debugOptions.suspend,value:defaultCharacterEncoding,value:enableAssertions,value:ignoreExitValue,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:jvmArgs,value:jvmArgumentProviders.$0,value:jvmArgumentProviders.$0.value,value:mainClass,value:mainModule,value:maxHeapSize,value:minHeapSize,value:modularity,value:modularity.inferModulePath,value:systemProperties')
    }
}
