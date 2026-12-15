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

package org.gradle.api.tasks

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter

class ExecParametersIntegrationTest extends AbstractIntegrationSpec {

    private static final String GROOVY_LOCATIONS = """
        def java = org.gradle.internal.jvm.Jvm.current().javaExecutable.absolutePath
        def main = file('Main.java').absolutePath
    """

    private static final String PRODUCER = """
        abstract class Producer extends DefaultTask {
            @Input abstract Property<String> getText()
            @OutputFile abstract RegularFileProperty getOutputFile()
            @TaskAction void produce() { outputFile.get().asFile.text = text.get() }
        }
        def producer = tasks.register('producer', Producer) {
            text = 'produced'
            outputFile = layout.buildDirectory.file('produced.txt')
        }
    """

    def setup() {
        // Started with the source launcher of the JVM that runs the build, so the test needs no compile step
        file("Main.java") << """
            public class Main {
                public static void main(String[] args) throws Exception {
                    System.out.println("ARGS " + String.join(",", args));
                    System.out.println("ENV " + System.getenv("LAZY_ENV") + " " + System.getenv("EAGER_ENV"));
                    System.out.println("DIR " + new java.io.File(".").getCanonicalFile().getName());
                }
            }
        """
        file("lazy-work").mkdirs()
        file("eager-work").mkdirs()
    }

    def "Exec values are one value in two forms in the Groovy DSL"() {
        buildFile """
            ${GROOVY_LOCATIONS}

            class Extra implements CommandLineArgumentProvider {
                @Input String value
                Iterable<String> asArguments() { [value] }
            }

            tasks.register('run', Exec) {
                parameters.configure {
                    executable = java
                    args.addAll(main, 'lazy1')
                    argumentProviders.add(new Extra(value: 'provided'))
                    environment.put('LAZY_ENV', 'lazy')
                    ignoreExitValue = true
                    workingDirectory = layout.projectDirectory.dir('lazy-work')
                }
                println("executable eager: " + (executable == java))
                println("args eager: " + args.drop(1))
                println("argumentProviders eager: " + argumentProviders.size())
                println("environment eager: " + environment['LAZY_ENV'])
                println("ignoreExitValue eager: " + ignoreExitValue)
                println("workingDir eager: " + workingDir.name)
                println("commandLine eager: " + commandLine.drop(2))
                println("same workingDirectory: " + workingDirectory.is(parameters.workingDirectory))
                println("parameters type: " + (parameters instanceof AbstractExecTaskParameters))

                args('eager1')
                environment('EAGER_ENV', 'eager')
                ignoreExitValue = false
                workingDir = file('eager-work')
                println("args lazy: " + parameters.args.get().drop(1))
                println("environment lazy: " + parameters.environment.get()['EAGER_ENV'] + " " + parameters.environment.get()['LAZY_ENV'])
                println("ignoreExitValue lazy: " + parameters.ignoreExitValue.get())
                println("workingDirectory lazy: " + parameters.workingDirectory.get().asFile.name)
            }
        """

        when:
        succeeds("run")

        then:
        outputContains("executable eager: true")
        outputContains("args eager: [lazy1]")
        outputContains("argumentProviders eager: 1")
        outputContains("environment eager: lazy")
        outputContains("ignoreExitValue eager: true")
        outputContains("workingDir eager: lazy-work")
        outputContains("commandLine eager: [lazy1, provided]")
        outputContains("same workingDirectory: true")
        outputContains("parameters type: true")
        outputContains("args lazy: [lazy1, eager1]")
        outputContains("environment lazy: eager lazy")
        outputContains("ignoreExitValue lazy: false")
        outputContains("workingDirectory lazy: eager-work")
        outputContains("ARGS lazy1,eager1,provided")
        outputContains("ENV lazy eager")
        outputContains("DIR eager-work")
    }

    def "Exec values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            val java = org.gradle.internal.jvm.Jvm.current().javaExecutable.absolutePath
            val main = file("Main.java").absolutePath

            tasks.register<Exec>("run") {
                parameters.configure {
                    executable = java
                    args.addAll(main, "lazy1")
                    argumentProviders.add(CommandLineArgumentProvider { listOf("provided") })
                    environment.put("LAZY_ENV", "lazy")
                    ignoreExitValue = true
                    workingDirectory = layout.projectDirectory.dir("lazy-work")
                }
                println("executable eager: " + (executable == java))
                println("args eager: " + args.drop(1))
                println("environment eager: " + environment["LAZY_ENV"])
                println("ignoreExitValue eager: " + isIgnoreExitValue)
                println("workingDir eager: " + workingDir.name)
                val typed: AbstractExecTaskParameters = parameters
                println("parameters type: " + (typed is AbstractExecTaskParameters))

                args("eager1")
                environment("EAGER_ENV", "eager")
                isIgnoreExitValue = false
                workingDir = file("eager-work")
                parameters.args.add("lazy2")
                println("args lazy: " + parameters.args.get().drop(1))
                println("environment lazy: " + parameters.environment.get()["EAGER_ENV"] + " " + parameters.environment.get()["LAZY_ENV"])
                println("ignoreExitValue lazy: " + parameters.ignoreExitValue.get())
                println("workingDirectory lazy: " + parameters.workingDirectory.get().asFile.name)
            }
        """

        when:
        succeeds("run")

        then:
        outputContains("executable eager: true")
        outputContains("args eager: [lazy1]")
        outputContains("environment eager: lazy")
        outputContains("ignoreExitValue eager: true")
        outputContains("workingDir eager: lazy-work")
        outputContains("parameters type: true")
        outputContains("args lazy: [lazy1, eager1, lazy2]")
        outputContains("environment lazy: eager lazy")
        outputContains("ignoreExitValue lazy: false")
        outputContains("workingDirectory lazy: eager-work")
        outputContains("ARGS lazy1,eager1,lazy2,provided")
        outputContains("ENV lazy eager")
    }

    def "commandLine writes the executable and the arguments of parameters"() {
        buildFile """
            ${GROOVY_LOCATIONS}

            tasks.register('run', Exec) {
                commandLine(java, main, 'a', 'b')
                println("executable lazy: " + (parameters.executable.get() == java))
                println("args lazy: " + parameters.args.get().drop(1))
                parameters.args.add('c')
                println("commandLine eager: " + commandLine.drop(2))
            }
        """

        when:
        succeeds("run")

        then:
        outputContains("executable lazy: true")
        outputContains("args lazy: [a, b]")
        outputContains("commandLine eager: [a, b, c]")
        outputContains("ARGS a,b,c")
    }

    def "streams are one value in two forms"() {
        buildFile """
            ${GROOVY_LOCATIONS}

            def eagerOut = new ByteArrayOutputStream()
            def lazyErr = new ByteArrayOutputStream()
            def input = new ByteArrayInputStream('in'.bytes)
            tasks.register('run', Exec) {
                commandLine(java, main, 'streams')
                standardOutput = eagerOut
                parameters.errorOutput = lazyErr
                parameters.standardInput = input
                println("standardOutput lazy: " + parameters.standardOutput.get().is(eagerOut))
                println("errorOutput eager: " + errorOutput.is(lazyErr))
                println("standardInput eager: " + standardInput.is(input))
                doLast {
                    println("captured: " + eagerOut.toString().readLines().first())
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("run")

        then:
        outputContains("standardOutput lazy: true")
        outputContains("errorOutput eager: true")
        outputContains("standardInput eager: true")
        outputContains("captured: ARGS streams")
    }

    def "a stream set through parameters gives the configuration cache problem of Gradle 9"() {
        buildFile """
            ${GROOVY_LOCATIONS}

            def lazyOut = new ByteArrayOutputStream()
            tasks.register('run', Exec) {
                commandLine(java, main, 'streams')
                parameters.standardOutput = lazyOut
            }
        """

        when:
        fails("run", "--configuration-cache")

        then:
        // Gradle 9.9.3 reports the same problem for the eager setter
        failure.assertHasDescription("Configuration cache problems found in this build.")
        failure.assertHasErrorOutput("serialize object of type 'java.io.ByteArrayOutputStream', a subtype of 'java.io.OutputStream', as these are not supported with the configuration cache. Only 'System.out' or 'System.err' can be used there.")
    }

    def "values bound to task outputs through parameters give dependencies and are read at execution"() {
        buildFile """
            ${GROOVY_LOCATIONS}
            ${PRODUCER}

            def javaProducer = tasks.register('javaProducer', Producer) {
                text = java
                outputFile = layout.buildDirectory.file('java.txt')
            }
            tasks.register('run', Exec) {
                parameters.executable = javaProducer.flatMap { it.outputFile }.map { it.asFile.text }
                parameters.args.add(main)
                parameters.args.add(producer.flatMap { it.outputFile }.map { it.asFile.text })
            }
            tasks.register('environmentOnly', Exec) {
                commandLine(java, main, 'env')
                parameters.environment.put('LAZY_ENV', producer.flatMap { it.outputFile }.map { it.asFile.text })
            }
            tasks.register('executableOnly', Exec) {
                parameters.executable = javaProducer.flatMap { it.outputFile }.map { it.asFile.text }
                args(main, 'exe')
            }
        """

        when:
        succeeds("run")

        then:
        executedAndNotSkipped(":producer", ":javaProducer", ":run")
        outputContains("ARGS produced")

        when:
        file("build").deleteDir()
        succeeds("environmentOnly")

        then:
        executedAndNotSkipped(":producer", ":environmentOnly")
        outputContains("ENV produced null")

        when:
        file("build").deleteDir()
        succeeds("executableOnly")

        then:
        executedAndNotSkipped(":javaProducer", ":executableOnly")
        outputContains("ARGS exe")
    }

    // Master's behavior: the walker does not visit a plain @Internal property, and this branch does not change that
    def "a plain internal property bound to a task output does not schedule the producer"() {
        buildFile """
            ${PRODUCER}

            abstract class Consumer extends DefaultTask {
                @Internal abstract Property<String> getValue()
                @TaskAction void consume() { println("VALUE " + value.get()) }
            }
            tasks.register('consumer', Consumer) {
                value = producer.flatMap { it.outputFile }.map { it.asFile.text }
            }
        """

        when:
        executer.withStackTraceChecksDisabled()
        fails("consumer", "--stacktrace")

        then:
        notExecuted(":producer")
        failure.assertHasCause("Failed to query the value of task ':consumer' property 'value'.")
        if (GradleContextualExecuter.configCache) {
            // After a load from the configuration cache the provider no longer knows its producer, so the mapping reads the missing file
            failure.assertHasErrorOutput("Caused by: java.io.FileNotFoundException")
            failure.assertHasErrorOutput("produced.txt (No such file or directory)")
        } else {
            failure.assertHasCause("Querying the mapped value of flatmap(provider(task 'producer', class Producer)) before task ':producer' has completed is not supported.")
        }
    }

    def "ExecOperations and providers.exec work as before"() {
        buildFile """
            ${GROOVY_LOCATIONS}

            abstract class UsesExecOperations extends DefaultTask {
                @Inject abstract ExecOperations getExecOperations()
                @Input abstract Property<String> getJava()
                @Input abstract Property<String> getMain()
                @TaskAction void run() {
                    def out = new ByteArrayOutputStream()
                    def result = execOperations.exec {
                        executable = java.get()
                        args(main.get(), 'operations')
                        environment('LAZY_ENV', 'operations-env')
                        standardOutput = out
                    }
                    println("OPERATIONS " + out.toString().readLines().take(2).join('|') + " exit " + result.exitValue)
                }
            }
            tasks.register('operations', UsesExecOperations) {
                it.java = java
                it.main = main
            }

            def providerOutput = providers.exec {
                commandLine(java, main, 'provider')
                environment('LAZY_ENV', 'provider-env')
            }.standardOutput.asText
            tasks.register('providerExec') {
                doLast { println("PROVIDER " + providerOutput.get().readLines().take(2).join('|')) }
            }
        """

        when:
        succeeds("operations", "providerExec")

        then:
        outputContains("OPERATIONS ARGS operations|ENV operations-env null exit 0")
        outputContains("PROVIDER ARGS provider|ENV provider-env null")
    }

    def "the execution result is readable through the task and through parameters"() {
        buildFile """
            ${GROOVY_LOCATIONS}

            tasks.register('run', Exec) {
                commandLine(java, main, 'result')
                println("result before: " + executionResult.present + " " + parameters.executionResult.present)
                doLast { t ->
                    println("result eager: " + t.executionResult.get().exitValue)
                    println("result lazy: " + t.parameters.executionResult.get().exitValue)
                    println("same result: " + t.executionResult.is(t.parameters.executionResult))
                }
            }
        """

        when:
        succeeds("run")

        then:
        outputContains("result eager: 0")
        outputContains("result lazy: 0")
        outputContains("same result: true")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            ${GROOVY_LOCATIONS}

            tasks.register('run', Exec) {
                parameters.configure {
                    executable = java
                    args.addAll(main, 'cached')
                    args.add(providers.gradleProperty('extra').orElse('none'))
                    environment.put('LAZY_ENV', 'cached-env')
                    workingDirectory = layout.projectDirectory.dir('lazy-work')
                }
                doLast { t -> println("same result: " + t.executionResult.is(t.parameters.executionResult)) }
            }
        """

        when:
        succeeds("run", "--configuration-cache", "-Pextra=one")

        then:
        configurationCache.assertStateStored()
        outputContains("ARGS cached,one")
        outputContains("ENV cached-env null")
        outputContains("DIR lazy-work")
        outputContains("same result: true")

        when:
        succeeds("run", "--configuration-cache", "-Pextra=one")

        then:
        configurationCache.assertStateLoaded()
        outputContains("ARGS cached,one")
        outputContains("ENV cached-env null")
        outputContains("DIR lazy-work")
        outputContains("same result: true")
    }

    def "a subclass of AbstractExecTask in buildSrc shares parameters"() {
        file("buildSrc/src/main/groovy/GreetingExec.groovy") << """
            import org.gradle.api.provider.Property
            import org.gradle.api.tasks.AbstractExecTask
            import org.gradle.api.tasks.Input

            abstract class GreetingExec extends AbstractExecTask<GreetingExec> {
                GreetingExec() { super(GreetingExec) }

                @Input
                abstract Property<String> getGreeting()

                @Override
                protected void exec() {
                    args(greeting.get())
                    environment('EAGER_ENV', 'from-exec')
                    super.exec()
                }
            }
        """
        buildFile """
            ${GROOVY_LOCATIONS}

            tasks.register('run', GreetingExec) {
                parameters.configure {
                    executable = java
                    args.add(main)
                    environment.put('LAZY_ENV', 'lazy')
                }
                greeting = 'hello'
                println("parameters type: " + (parameters instanceof AbstractExecTaskParameters))
            }
        """

        when:
        succeeds("run")

        then:
        outputContains("parameters type: true")
        outputContains("ARGS hello")
        outputContains("ENV lazy from-exec")
    }

    def "input names of an Exec task are those of Gradle 9"() {
        buildFile """
            import org.gradle.internal.properties.PropertyVisitor
            import org.gradle.internal.properties.bean.PropertyWalker
            import org.gradle.internal.reflect.validation.TypeValidationContext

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

            tasks.register('plainExec', Exec) {
                commandLine 'java', '-version'
                environment 'K', 'v'
                argumentProviders.add(new Args())
            }
            tasks.register('printNames') {
                def e = tasks.named('plainExec').get()
                doLast {
                    println("NAMES exec: " + names(e).join(','))
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains('NAMES exec: value:args,value:argumentProviders.$0,value:argumentProviders.$0.value,value:executable,value:ignoreExitValue')
    }
}
