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

package org.gradle.api.tasks.compile

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class JavaCompileParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        file("src/main/java/Main.java") << "public class Main {}"
    }

    def "a value is one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('compileJava', JavaCompile) {
                parameters.configure {
                    sourceCompatibility = '11'
                    options.encoding = 'ISO-8859-1'
                    options {
                        forkOptions.memoryMaximumSize = '1g'
                        debugOptions {
                            debugLevel = 'source'
                        }
                    }
                }
                println("task eager: " + sourceCompatibility)
                println("options eager: " + options.encoding)
                println("fork eager: " + options.forkOptions.memoryMaximumSize)
                println("debug eager: " + options.debugOptions.debugLevel)

                targetCompatibility = '17'
                options.encoding = 'UTF-16'
                options.forkOptions.memoryMaximumSize = '2g'
                options.debugOptions.debugLevel = 'lines'
                println("task lazy: " + parameters.targetCompatibility.get())
                println("options lazy: " + parameters.options.encoding.get())
                println("fork lazy: " + parameters.options.forkOptions.memoryMaximumSize.get())
                println("debug lazy: " + parameters.options.debugOptions.debugLevel.get())
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("task eager: 11")
        outputContains("options eager: ISO-8859-1")
        outputContains("fork eager: 1g")
        outputContains("debug eager: source")
        outputContains("task lazy: 17")
        outputContains("options lazy: UTF-16")
        outputContains("fork lazy: 2g")
        outputContains("debug lazy: lines")
    }

    def "a value is one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            tasks.compileJava {
                parameters.configure {
                    val narrow: JavaCompileParameters = this
                    sourceCompatibility = "11"
                    options.encoding = "ISO-8859-1"
                    options {
                        val nested: CompileOptionsParameters = this
                        forkOptions.memoryMaximumSize = "1g"
                        debugOptions {
                            debugLevel = "source"
                        }
                    }
                }
                println("task eager: " + sourceCompatibility)
                println("options eager: " + options.encoding)
                println("fork eager: " + options.forkOptions.memoryMaximumSize)
                println("debug eager: " + options.debugOptions.debugLevel)

                targetCompatibility = "17"
                options.encoding = "UTF-16"
                options.forkOptions.memoryMaximumSize = "2g"
                parameters.sourceCompatibility = "12"
                println("task lazy: " + parameters.targetCompatibility.get())
                println("options lazy: " + parameters.options.encoding.get())
                println("fork lazy: " + parameters.options.forkOptions.memoryMaximumSize.get())
                println("without block: " + sourceCompatibility)
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("task eager: 11")
        outputContains("options eager: ISO-8859-1")
        outputContains("fork eager: 1g")
        outputContains("debug eager: source")
        outputContains("task lazy: 17")
        outputContains("options lazy: UTF-16")
        outputContains("fork lazy: 2g")
        outputContains("without block: 12")
    }

    def "values set through parameters are used by the compiler"() {
        file("src/main/java/Main.java").text = """
            public class Main {
                // é is two bytes in UTF-8
                public static final String TEXT = "é";
            }
        """
        buildFile """
            plugins { id 'java' }

            tasks.named('compileJava', JavaCompile) {
                parameters.configure {
                    options.encoding = providers.provider { 'UTF-8' }
                    options.compilerArgs.add('-Xlint:all')
                    options.compilerArgumentProviders.add({ ['-Xlint:-options'] } as CommandLineArgumentProvider)
                    options.fork = true
                    options.forkOptions.jvmArgs.add('-Dfrom.parameters=true')
                    destinationDirectory = layout.buildDirectory.dir('custom-classes')
                }
                doFirst {
                    println("all compiler args: " + options.allCompilerArgs)
                    println("fork jvm args: " + options.forkOptions.allJvmArgs)
                }
            }
        """

        when:
        succeeds("compileJava")

        then:
        outputContains("all compiler args: [-Xlint:all, -Xlint:-options]")
        outputContains("fork jvm args: [-Dfrom.parameters=true]")
        file("build/custom-classes/java/main/Main.class").exists() || file("build/custom-classes/Main.class").exists()
    }

    def "properties that are lazy today are the same object on the task and in parameters"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('compileJava', JavaCompile) {
                println("destinationDirectory: " + destinationDirectory.is(parameters.destinationDirectory))
                println("javaCompiler: " + javaCompiler.is(parameters.javaCompiler))
                println("modularity: " + modularity.is(parameters.modularity))
                println("release: " + options.release.is(parameters.options.release))
                println("incrementalAfterFailure: " + options.incrementalAfterFailure.is(parameters.options.incrementalAfterFailure))
                println("javaModuleVersion: " + options.javaModuleVersion.is(parameters.options.javaModuleVersion))
                println("javaModuleMainClass: " + options.javaModuleMainClass.is(parameters.options.javaModuleMainClass))
                println("generatedSourceOutputDirectory: " + options.generatedSourceOutputDirectory.is(parameters.options.generatedSourceOutputDirectory))
                println("headerOutputDirectory: " + options.headerOutputDirectory.is(parameters.options.headerOutputDirectory))
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        ["destinationDirectory", "javaCompiler", "modularity", "release", "incrementalAfterFailure", "javaModuleVersion",
         "javaModuleMainClass", "generatedSourceOutputDirectory", "headerOutputDirectory"].each {
            outputContains("$it: true")
        }
    }

    def "type defaults are on the parameters object when the task is created"() {
        buildFile """
            plugins { id 'java' }

            tasks.register('probe', JavaCompile) {
                def options = parameters.options
                println("failOnError: " + options.failOnError.get())
                println("warnings: " + options.warnings.get())
                println("debug: " + options.debug.get())
                println("incremental: " + options.incremental.get())
                println("fork: " + options.fork.get())
                println("verbose: " + options.verbose.get())
                println("incrementalAfterFailure: " + options.incrementalAfterFailure.get())
                println("inferModulePath: " + parameters.modularity.inferModulePath.get())
                println("compilerArgs: " + options.compilerArgs.get())
                println("jvmArgs: " + options.forkOptions.jvmArgs.get())
                println("encoding present: " + options.encoding.present)
            }
        """

        when:
        succeeds("probe", "--dry-run")

        then:
        outputContains("failOnError: true")
        outputContains("warnings: true")
        outputContains("debug: true")
        outputContains("incremental: true")
        outputContains("fork: false")
        outputContains("verbose: false")
        outputContains("incrementalAfterFailure: true")
        outputContains("inferModulePath: true")
        outputContains("compilerArgs: []")
        outputContains("jvmArgs: []")
        outputContains("encoding present: false")
    }

    def "options and fork options that nobody attached work alone"() {
        buildFile """
            def options = objects.newInstance(CompileOptions)
            options.encoding = 'UTF-8'
            options.forkOptions.memoryMaximumSize = '1g'
            options.compilerArgs = ['-a']
            options.compilerArgs.add('-b')
            println("options: " + options.encoding + " " + options.forkOptions.memoryMaximumSize + " " + options.compilerArgs + " " + options.failOnError)

            def fork = objects.newInstance(ForkOptions)
            fork.executable = 'javac'
            fork.jvmArgs = ['-Xmx1g', ' ', null]
            println("fork: " + fork.executable + " " + fork.jvmArgs)

            def base = new BaseForkOptions()
            base.memoryInitialSize = '256m'
            base.jvmArgs.add('-ea')
            println("base: " + base.memoryInitialSize + " " + base.jvmArgs)

            def debug = new DebugOptions()
            debug.debugLevel = 'none'
            println("debug: " + debug.debugLevel)
        """

        when:
        succeeds("help")

        then:
        outputContains("options: UTF-8 1g [-a, -b] true")
        outputContains("fork: javac [-Xmx1g]")
        outputContains("base: 256m [-ea]")
        outputContains("debug: none")
    }

    def "a provider set on parameters is not resolved early and gives the task dependency"() {
        buildFile """
            plugins { id 'java' }

            abstract class Producer extends DefaultTask {
                @OutputFile
                abstract RegularFileProperty getOutputFile()

                @TaskAction
                void run() {
                    outputFile.get().asFile.text = 'UTF-8'
                }
            }

            def producer = tasks.register('producer', Producer) {
                outputFile = layout.buildDirectory.file('encoding.txt')
            }

            tasks.named('compileJava', JavaCompile) {
                parameters.options.encoding = producer.flatMap { it.outputFile }.map {
                    println("resolving encoding")
                    it.asFile.text
                }
                doFirst {
                    println("encoding at execution: " + options.encoding)
                }
            }
        """

        when:
        succeeds("compileJava")

        then:
        executed(":producer", ":compileJava")
        outputContains("encoding at execution: UTF-8")
        output.indexOf("resolving encoding") > output.indexOf("> Task :producer")
    }

    def "convention mapping on a backed getter becomes the convention of the lazy property"() {
        buildFile """
            plugins { id 'java' }

            java.sourceCompatibility = JavaVersion.VERSION_11

            tasks.named('compileJava', JavaCompile) {
                println("plugin convention eager: " + sourceCompatibility)
                println("plugin convention lazy: " + parameters.sourceCompatibility.get())
                conventionMapping.map('targetCompatibility') { '12' }
                println("mapped lazy: " + parameters.targetCompatibility.get())
                options.conventionMapping.map('encoding') { 'ISO-8859-1' }
                println("mapped nested lazy: " + parameters.options.encoding.get())
                parameters.targetCompatibility = '13'
                println("explicit wins: " + targetCompatibility)
                doFirst {
                    println("at execution: " + sourceCompatibility + " " + targetCompatibility + " " + options.encoding)
                }
            }
        """

        when:
        succeeds("compileJava")

        then:
        outputContains("plugin convention eager: 11")
        outputContains("plugin convention lazy: 11")
        outputContains("mapped lazy: 12")
        outputContains("mapped nested lazy: ISO-8859-1")
        outputContains("explicit wins: 13")
        outputContains("at execution: 11 13 ISO-8859-1")
    }

    def "blocks of parameters bind to the parameters types in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('compileJava', JavaCompile) {
                parameters.configure {
                    options {
                        println("options block: " + (delegate instanceof CompileOptionsParameters))
                        forkOptions {
                            println("forkOptions block: " + (delegate instanceof ForkOptionsParameters))
                        }
                        debugOptions {
                            println("debugOptions block: " + (delegate instanceof DebugOptionsParameters))
                        }
                    }
                    modularity {
                        inferModulePath = false
                    }
                }
                println("inferModulePath: " + modularity.inferModulePath.get())
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("options block: true")
        outputContains("forkOptions block: true")
        outputContains("debugOptions block: true")
        outputContains("inferModulePath: false")
    }

    def "a name that parameters lacks binds to the task inside the block"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('compileJava', JavaCompile) {
                parameters.configure {
                    include('Main.java')
                }
                println("task includes: " + includes)
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("task includes: [Main.java]")
    }

    def "a name that parameters lacks binds to the task inside the block in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            tasks.compileJava {
                parameters.configure {
                    include("Main.java")
                }
                println("task includes: " + includes)
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("task includes: [Main.java]")
    }

    def "parameters without configure in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('compileJava', JavaCompile) {
                parameters {
                    sourceCompatibility = '11'
                }
            }
        """

        when:
        fails("compileJava", "--dry-run")

        then:
        failure.assertHasCause("No signature of method: org.gradle.api.tasks.compile.JavaCompile.parameters() is applicable for argument types")
    }

    def "parameters without configure does not compile in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            tasks.compileJava {
                parameters {
                    sourceCompatibility = "11"
                }
            }
        """

        when:
        fails("help")

        then:
        failure.assertHasErrorOutput("Script compilation error")
        failure.assertHasErrorOutput("None of the following candidates is applicable")
    }

    def "a project extension named parameters does not hide the parameters of the task"() {
        buildFile """
            plugins { id 'java' }

            abstract class Holder {
                abstract Property<String> getValue()
            }
            extensions.create('parameters', Holder)
            parameters.value = 'project'

            tasks.named('compileJava', JavaCompile) {
                parameters.configure {
                    sourceCompatibility = '11'
                }
                println("task: " + sourceCompatibility)
                println("project extension: " + project.parameters.value.get())
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("task: 11")
        outputContains("project extension: project")
    }

    def "a project extension named parameters does not hide the parameters of the task in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            abstract class Holder {
                abstract val value: Property<String>
            }
            extensions.create<Holder>("parameters").value = "project"

            tasks.compileJava {
                parameters.configure {
                    sourceCompatibility = "11"
                }
                println("task: " + sourceCompatibility)
            }
            println("project extension: " + the<Holder>().value.get())
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("task: 11")
        outputContains("project extension: project")
    }

    def "an extension on the eager options keeps working and a plugin can add one to the parameters object"() {
        buildFile """
            plugins { id 'java' }

            abstract class ErrorProneLike {
                abstract Property<Boolean> getEnabled()
            }

            tasks.named('compileJava', JavaCompile) {
                def ext = options.extensions.create('errorprone', ErrorProneLike)
                ext.enabled = true
                options.errorprone.enabled = false
                println("eager extension: " + options.errorprone.enabled.get())

                ((ExtensionAware) parameters.options).extensions.add('errorprone', ext)
                println("same on parameters: " + parameters.options.errorprone.is(options.errorprone))
            }
        """

        when:
        succeeds("compileJava", "--dry-run")

        then:
        outputContains("eager extension: false")
        outputContains("same on parameters: true")
    }

    def "configuration cache stores and reuses values set through parameters"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('compileJava', JavaCompile) {
                parameters.configure {
                    sourceCompatibility = providers.provider { '11' }
                    options.encoding = providers.provider { 'UTF-8' }
                    options.forkOptions.memoryMaximumSize = '1g'
                    options.compilerArgs.add('-parameters')
                }
                doFirst {
                    println("values: " + sourceCompatibility + " " + options.encoding + " " + options.forkOptions.memoryMaximumSize + " " + options.compilerArgs)
                    println("same: " + options.release.is(parameters.options.release))
                }
            }
        """

        when:
        succeeds("compileJava")

        then:
        outputContains("values: 11 UTF-8 1g [-parameters]")
        outputContains("same: true")

        when:
        file("src/main/java/Main.java").text = "public class Main { int x; }"
        succeeds("compileJava")

        then:
        outputContains("values: 11 UTF-8 1g [-parameters]")
        outputContains("same: true")
    }

    def "an output read through parameters carries its producer: #description"() {
        buildFile """
            plugins { id 'java' }

            def compile = tasks.named('compileJava', JavaCompile)
            tasks.register('consumer') {
                def location = compile.flatMap { ${expression} }
                inputs.files(location)
                doLast {
                    println("consumed: " + location.get().asFile.name)
                }
            }
        """

        when:
        succeeds("consumer")

        then:
        executed(":compileJava", ":consumer")
        outputContains("consumed: ${expectedName}")

        when:
        succeeds("consumer")

        then:
        outputContains("consumed: ${expectedName}")

        where:
        description                       | expression                                                  | expectedName
        "task level"                      | "it.parameters.destinationDirectory"                        | "main"
        "nested generated sources"        | "it.parameters.options.generatedSourceOutputDirectory"      | "main"
        "nested headers"                  | "it.parameters.options.headerOutputDirectory"               | "main"
    }

    def "a mapped read of an output through parameters at configuration time fails"() {
        buildFile """
            plugins { id 'java' }

            def compile = tasks.compileJava
            println("value: " + compile.parameters.options.headerOutputDirectory.map { it.asFile.name }.get())
        """

        when:
        fails("help")

        then:
        failure.assertHasCause("Querying the mapped value of task ':compileJava' property 'options.headerOutputDirectory' before task ':compileJava' has completed is not supported.")
    }

    def "the input and output names of the task do not change"() {
        buildFile """
            plugins { id 'java' }
            tasks.named('compileJava', JavaCompile) {
                options.fork = true
                options.forkOptions.executable = new File(new File(System.getProperty('java.home'), 'bin'), 'javac').absolutePath
            }
            // Walks at configuration time, so that the test also runs with the configuration cache
            gradle.projectsEvaluated {
                def task = tasks.compileJava
                def walker = gradle.services.get(org.gradle.internal.properties.bean.PropertyWalker)
                def names = new TreeSet()
                def visitor = java.lang.reflect.Proxy.newProxyInstance(getClass().classLoader, [org.gradle.internal.properties.PropertyVisitor] as Class[]) { proxy, method, args ->
                    if (method.name.startsWith('visit') && method.name != 'visitIgnoredLazyBackedProperty' && args && args[0] instanceof String) {
                        names << (method.name + ' ' + args[0])
                    }
                    null
                }
                walker.visitProperties(task, org.gradle.internal.reflect.validation.TypeValidationContext.NOOP, visitor)
                names.each { println("PROP " + it) }
            }
        """

        when:
        succeeds("help")

        then:
        def names = output.readLines().findAll { it.startsWith("PROP ") }.collect { it.substring(5) }
        // The names that Gradle 9.9.1 reports for the same build
        names == [
            "visitInputFileProperty classpath",
            "visitInputFileProperty options.annotationProcessorPath",
            "visitInputFileProperty options.bootstrapClasspath",
            "visitInputFileProperty options.sourcepath",
            "visitInputFileProperty stableSources",
            "visitInputProperty javaCompiler",
            "visitInputProperty javaCompiler.metadata",
            "visitInputProperty javaCompiler.metadata.languageVersion",
            "visitInputProperty javaCompiler.metadata.taskInputs",
            "visitInputProperty javaCompiler.metadata.taskInputs.implementation",
            "visitInputProperty javaCompiler.metadata.taskInputs.languageVersion",
            "visitInputProperty javaCompiler.metadata.taskInputs.vendor",
            "visitInputProperty javaVersion",
            "visitInputProperty modularity",
            "visitInputProperty modularity.inferModulePath",
            "visitInputProperty options",
            "visitInputProperty options.compilerArgs",
            "visitInputProperty options.debug",
            "visitInputProperty options.debugOptions",
            "visitInputProperty options.debugOptions.debugLevel",
            "visitInputProperty options.encoding",
            "visitInputProperty options.extensionDirs",
            "visitInputProperty options.failOnError",
            "visitInputProperty options.fork",
            "visitInputProperty options.forkOptions",
            "visitInputProperty options.forkOptions.executable",
            "visitInputProperty options.forkOptions.jvmArgs",
            "visitInputProperty options.incrementalAfterFailure",
            "visitInputProperty options.javaModuleMainClass",
            "visitInputProperty options.javaModuleVersion",
            "visitInputProperty options.release",
            "visitInputProperty sourceCompatibility",
            "visitInputProperty targetCompatibility",
            "visitOutputFileProperty destinationDirectory",
            "visitOutputFileProperty options.generatedSourceOutputDirectory",
            "visitOutputFileProperty options.headerOutputDirectory",
            "visitOutputFileProperty previousCompilationData"
        ]
    }
}
