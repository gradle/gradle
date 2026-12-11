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
import org.gradle.testing.jacoco.plugins.fixtures.JacocoCoverage
import org.gradle.testing.jacoco.plugins.fixtures.JavaProjectUnderTest

class JacocoTaskExtensionParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        JacocoCoverage.assumeDefaultJacocoWorksOnCurrentJdk()
        new JavaProjectUnderTest(testDirectory).writeBuildScript()
        file("src/main/java/org/gradle/Covered.java") << """
            package org.gradle;
            public class Covered {
                public boolean isFoo() { return true; }
            }
        """
        file("src/test/java/org/gradle/CoveredTest.java") << """
            package org.gradle;
            public class CoveredTest {
                @org.junit.Test
                public void printsAgent() {
                    new Covered().isFoo();
                    for (String argument : java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                        if (argument.startsWith("-javaagent")) {
                            System.out.println("AGENT " + argument.substring(argument.indexOf('=') + 1));
                        }
                    }
                }
            }
        """
        buildFile << """
            test.testLogging.showStandardStreams = true
        """
    }

    def "each value of the extension is one value in two forms in the Groovy DSL"() {
        buildFile << """
            tasks.named('test', Test) {
                parameters.configure {
                    jacoco {
                        enabled = false
                        destinationFile = layout.buildDirectory.file('lazy.exec')
                        includes.add('lazy.*')
                        excludes.add('lazy.Excluded')
                        excludeClassLoaders.add('lazyLoader')
                        includeNoLocationClasses = true
                        sessionId = 'lazySession'
                        dumpOnExit = false
                        output = JacocoTaskExtension.Output.TCP_SERVER
                        address = 'lazy.host'
                        port = 1234
                        jmx = true
                        classDumpDirectory = layout.buildDirectory.dir('lazy-dump')
                    }
                }
                println("enabled eager: " + jacoco.enabled)
                println("destinationFile eager: " + jacoco.destinationFile.name)
                println("includes eager: " + jacoco.includes)
                println("excludes eager: " + jacoco.excludes)
                println("excludeClassLoaders eager: " + jacoco.excludeClassLoaders)
                println("includeNoLocationClasses eager: " + jacoco.includeNoLocationClasses)
                println("sessionId eager: " + jacoco.sessionId)
                println("dumpOnExit eager: " + jacoco.dumpOnExit)
                println("output eager: " + jacoco.output)
                println("address eager: " + jacoco.address)
                println("port eager: " + jacoco.port)
                println("jmx eager: " + jacoco.jmx)
                println("classDumpDir eager: " + jacoco.classDumpDir.name)
                println("classDumpDirectory same: " + jacoco.classDumpDirectory.is(parameters.jacoco.classDumpDirectory))

                jacoco {
                    enabled = true
                    destinationFile = file('build/eager.exec')
                    includes = ['eager.*']
                    excludes = ['eager.Excluded']
                    excludeClassLoaders = ['eagerLoader']
                    includeNoLocationClasses = false
                    sessionId = 'eagerSession'
                    dumpOnExit = true
                    output = JacocoTaskExtension.Output.FILE
                    address = 'eager.host'
                    port = 4321
                    jmx = false
                    classDumpDir = file('build/eager-dump')
                }
                println("enabled lazy: " + parameters.jacoco.enabled.get())
                println("destinationFile lazy: " + parameters.jacoco.destinationFile.get().asFile.name)
                println("includes lazy: " + parameters.jacoco.includes.get())
                println("excludes lazy: " + parameters.jacoco.excludes.get())
                println("excludeClassLoaders lazy: " + parameters.jacoco.excludeClassLoaders.get())
                println("includeNoLocationClasses lazy: " + parameters.jacoco.includeNoLocationClasses.get())
                println("sessionId lazy: " + parameters.jacoco.sessionId.get())
                println("dumpOnExit lazy: " + parameters.jacoco.dumpOnExit.get())
                println("output lazy: " + parameters.jacoco.output.get())
                println("address lazy: " + parameters.jacoco.address.get())
                println("port lazy: " + parameters.jacoco.port.get())
                println("jmx lazy: " + parameters.jacoco.jmx.get())
                println("classDumpDirectory lazy: " + parameters.jacoco.classDumpDirectory.get().asFile.name)

                jacoco.includes.add('eagerAdded.*')
                parameters.jacoco.includes.add('lazyAdded.*')
                println("includes mixed: " + jacoco.includes)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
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
        outputContains("classDumpDirectory same: true")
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
        outputContains("includes mixed: [eager.*, eagerAdded.*, lazyAdded.*]")
    }

    def "the defaults of the extension are on the parameters object"() {
        buildFile << """
            tasks.named('test', Test) {
                println("enabled: " + parameters.jacoco.enabled.get())
                println("destinationFile: " + parameters.jacoco.destinationFile.get().asFile.name)
                println("destinationFile explicit: " + parameters.jacoco.destinationFile.explicit)
                println("includes: " + parameters.jacoco.includes.get())
                println("output: " + parameters.jacoco.output.get())
                println("dumpOnExit: " + parameters.jacoco.dumpOnExit.get())
                println("port: " + parameters.jacoco.port.get())
                println("sessionId present: " + parameters.jacoco.sessionId.present)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("enabled: true")
        outputContains("destinationFile: test.exec")
        outputContains("destinationFile explicit: false")
        outputContains("includes: []")
        outputContains("output: FILE")
        outputContains("dumpOnExit: true")
        outputContains("port: 0")
        outputContains("sessionId present: false")
    }

    def "values set through parameters reach the agent and the execution data file"() {
        buildFile << """
            tasks.named('test', Test) {
                parameters.jacoco.destinationFile = layout.buildDirectory.file('custom/lazy.exec')
                parameters.jacoco.includes.add(providers.provider { 'org.gradle.*' })
                parameters.configure {
                    jacoco { sessionId = providers.gradleProperty('session') }
                }
            }
        """

        when:
        succeeds("test", "-Psession=fromProvider")

        then:
        outputContains("destfile=build/custom/lazy.exec")
        outputContains("includes=org.gradle.*")
        outputContains("sessionid=fromProvider")
        file("build/custom/lazy.exec").assertIsFile()
        !file("build/jacoco/test.exec").exists()

        when:
        succeeds("test", "-Psession=fromProvider")

        then:
        skipped(":test")

        when:
        succeeds("test", "-Psession=other")

        then:
        executedAndNotSkipped(":test")
        outputContains("sessionid=other")
    }

    def "a provider with a task dependency set through parameters adds the dependency"() {
        buildFile << """
            abstract class Producer extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction void run() { outputFile.get().asFile.text = 'org.gradle.Covered' }
            }
            def producer = tasks.register('producer', Producer) {
                outputFile = layout.buildDirectory.file('includes.txt')
            }
            tasks.named('test', Test) {
                parameters.jacoco.includes.add(producer.flatMap { it.outputFile }.map { it.asFile.text })
            }
        """

        when:
        succeeds("test")

        then:
        executedAndNotSkipped(":producer")
        outputContains("includes=org.gradle.Covered")
    }

    def "the execution data read through parameters carries the test task"() {
        buildFile << """
            def test = tasks.named('test', Test)
            tasks.register('consumer') {
                def data = test.flatMap { it.parameters.jacoco.destinationFile }
                inputs.file(data)
                doLast { println("CONSUMED " + data.get().asFile.name) }
            }
            tasks.register('customTest', Test) {
                testClassesDirs = test.get().testClassesDirs
                classpath = test.get().classpath
                parameters.jacoco.destinationFile = layout.buildDirectory.file('custom.exec')
            }
            tasks.register('customConsumer') {
                inputs.file(tasks.named('customTest', Test).flatMap { it.parameters.jacoco.destinationFile })
                doLast { }
            }
        """

        when:
        succeeds("consumer")

        then:
        executedAndNotSkipped(":test", ":consumer")
        outputContains("CONSUMED test.exec")

        when:
        succeeds("customConsumer", "--dry-run")

        then:
        outputContains(":customTest SKIPPED")
    }

    def "the report task depends on the test task as in Gradle 9"() {
        when:
        succeeds("jacocoTestReport", "--dry-run")

        then:
        // Gradle 9.9.3 prints the same: the report only must run after the test task
        outputContains(":jacocoTestReport SKIPPED")
        outputDoesNotContain(":test SKIPPED")

        when:
        succeeds("test", "jacocoTestReport")

        then:
        executedAndNotSkipped(":test", ":jacocoTestReport")
        file("build/reports/jacoco/test/html/index.html").assertIsFile()
    }

    def "a mapped read of the execution data at configuration time fails"() {
        buildFile << """
            tasks.named('test', Test) {
                println("NAME " + parameters.jacoco.destinationFile.map { it.asFile.name }.get())
            }
        """

        when:
        fails("test", "--dry-run")

        then:
        failure.assertHasCause("Querying the mapped value of property 'destinationFile' before task ':test' has completed is not supported")
    }

    def "a task that only has the eager extension works as in Gradle 9"() {
        file("src/main/java/org/gradle/Main.java") << """
            package org.gradle;
            public class Main {
                public static void main(String[] args) { new Covered().isFoo(); }
            }
        """
        buildFile << """
            abstract class MyForkTask extends DefaultTask implements org.gradle.process.JavaForkOptions {
                @Delegate
                private final org.gradle.process.JavaForkOptions forkOptions

                @javax.inject.Inject
                MyForkTask(org.gradle.process.internal.JavaForkOptionsFactory factory) {
                    forkOptions = factory.newJavaForkOptions()
                }
            }

            def run = tasks.register('runMain', JavaExec) {
                classpath = sourceSets.main.runtimeClasspath
                mainClass = 'org.gradle.Main'
            }
            def fork = tasks.register('fork', MyForkTask)
            jacoco.applyTo(run.get())
            jacoco.applyTo(fork.get())
            run.configure {
                jacoco.destinationFile = file('build/run.exec')
                jacoco.includes = ['org.gradle.*']
                println("run has parameters: " + metaClass.respondsTo(it, 'getParameters').size())
            }
            fork.configure {
                jacoco.sessionId = 'forkSession'
                println("fork agent: " + allJvmArgs.find { it.startsWith('-javaagent') }.contains('sessionid=forkSession'))
                println("fork has parameters: " + metaClass.respondsTo(it, 'getParameters').size())
            }
        """

        when:
        succeeds("runMain", "fork", "--dry-run")

        then:
        outputContains("run has parameters: 0")
        outputContains("fork agent: true")
        outputContains("fork has parameters: 0")

        when:
        succeeds("runMain")

        then:
        file("build/run.exec").assertIsFile()
    }

    def "enabled bound to a provider without a task dependency decides whether the agent runs"() {
        buildFile << """
            tasks.named('test', Test) {
                parameters.jacoco.enabled = providers.gradleProperty('coverage').map { it.toBoolean() }.orElse(true)
            }
        """

        when:
        succeeds("test", "-Pcoverage=false")

        then:
        outputDoesNotContain("AGENT ")
        !file("build/jacoco/test.exec").exists()

        when:
        succeeds("test", "-Pcoverage=true")

        then:
        executedAndNotSkipped(":test")
        outputContains("destfile=build/jacoco/test.exec")
        file("build/jacoco/test.exec").assertIsFile()
    }

    def "enabled bound to the output of another task fails"() {
        buildFile << """
            abstract class Producer extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()
                @TaskAction void run() { outputFile.get().asFile.text = 'false' }
            }
            def producer = tasks.register('producer', Producer) {
                outputFile = layout.buildDirectory.file('enabled.txt')
            }
            tasks.named('test', Test) {
                parameters.jacoco.enabled = producer.flatMap { it.outputFile }.map { it.asFile.text.toBoolean() }
            }
        """

        when:
        fails("test")

        then:
        // enabled decides whether the extension is a nested input at all, so its dependency is not found before it is read
        notExecuted(":producer")
        failure.assertHasCause("Failed to query the value of property 'enabled'.")
        failure.assertHasCause("Querying the mapped value of flatmap(provider(task 'producer', class Producer)) before task ':producer' has completed is not supported.")
    }

    def "input names of the test task with the JaCoCo plugin are those of Gradle 9"() {
        buildFile << """
            import org.gradle.internal.properties.PropertyVisitor
            import org.gradle.internal.properties.bean.PropertyWalker
            import org.gradle.internal.reflect.validation.TypeValidationContext

            def names = { Task task ->
                def result = new TreeSet<String>()
                def visitor = [
                    visitInputFileProperty: { String n, Object... rest -> result << "file:" + n },
                    visitInputProperty: { String n, Object... rest -> result << "value:" + n },
                    visitOutputFileProperty: { String n, Object... rest -> result << "output:" + n },
                    visitDestroyableProperty: { Object v -> },
                    visitLocalStateProperty: { Object v -> result << "localState" },
                    visitServiceReference: { String n, Object... rest -> result << "service:" + n },
                    visitIgnoredLazyBackedProperty: { String n, Object v -> }
                ] as PropertyVisitor
                services.get(PropertyWalker).visitProperties(task, TypeValidationContext.NOOP, visitor)
                result.findAll { it.contains('jacoco') || it == 'localState' }
            }

            tasks.register('disabledTest', Test) { jacoco.enabled = false }
            tasks.register('dumpTest', Test) { jacoco.classDumpDir = file('dump') }

            tasks.register('printNames') {
                def t = tasks.named('test').get()
                def d = tasks.named('disabledTest').get()
                def c = tasks.named('dumpTest').get()
                doLast {
                    println("NAMES test: " + names(t).join(','))
                    println("NAMES disabled: " + names(d).join(','))
                    println("NAMES dump: " + names(c).join(','))
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES test: ${JACOCO_NAMES}")
        outputContains("NAMES disabled: value:jvmArgumentProviders.jacocoAgent\$0")
        outputContains("NAMES dump: ${JACOCO_NAMES}")
    }

    def "values set through parameters survive a configuration cache store and load"() {
        def registration = GradleContextualExecuter.configCache ? "null" : "registered"

        buildFile << """
            tasks.named('test', Test) {
                parameters.configure {
                    jacoco {
                        destinationFile = layout.buildDirectory.file('cc/lazy.exec')
                        sessionId = 'ccSession'
                        includes.add('org.gradle.*')
                    }
                }
                println("CONFIGURING test")
                doLast { task ->
                    def registered = task.parameters.extensions.findByName('jacoco')
                    println("AFTER LOAD parameters.jacoco: " + (registered == null ? 'null' : 'registered'))
                }
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("destfile=build/cc/lazy.exec")
        outputContains("sessionid=ccSession")
        outputContains("includes=org.gradle.*")
        outputContains("AFTER LOAD parameters.jacoco: ${registration}")
        file("build/cc/lazy.exec").assertIsFile()

        when:
        file("build/cc/lazy.exec").delete()
        succeeds("test")

        then:
        if (GradleContextualExecuter.configCache) {
            outputDoesNotContain("CONFIGURING test")
        }
        outputContains("destfile=build/cc/lazy.exec")
        outputContains("sessionid=ccSession")
        outputContains("includes=org.gradle.*")
        outputContains("AFTER LOAD parameters.jacoco: ${registration}")
        file("build/cc/lazy.exec").assertIsFile()
    }

    def "parameters.jacoco without the plugin is an unknown property"() {
        buildFile.text = """
            plugins { id 'java' }
            tasks.named('test', Test) {
                println(parameters.jacoco)
            }
        """

        when:
        fails("test", "--dry-run")

        then:
        failure.assertHasCause("Could not get unknown property 'jacoco'")
    }

    static final String JACOCO_NAMES = "file:jvmArgumentProviders.jacocoAgent\$0.jacoco.agentClasspath,localState,output:jvmArgumentProviders.jacocoAgent\$0.jacoco.destinationFile,value:jvmArgumentProviders.jacocoAgent\$0,value:jvmArgumentProviders.jacocoAgent\$0.jacoco,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.address,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.dumpOnExit,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.enabled,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.excludeClassLoaders,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.excludes,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.includeNoLocationClasses,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.includes,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.jmx,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.output,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.port,value:jvmArgumentProviders.jacocoAgent\$0.jacoco.sessionId"
}
