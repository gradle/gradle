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

package org.gradle.scala.compile

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.ScalaCoverage
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.test.fixtures.file.TestFile

import static org.gradle.scala.ScalaCompilationFixture.scalaDependency

class ScalaCompileParametersIntegrationTest extends AbstractIntegrationSpec {

    // Prints the names of the inputs and outputs of a task. The expected values were printed by the same script with Gradle 9.9.3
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

    private static final String NON_ASCII = "ä"

    def setup() {
        settingsFile "rootProject.name = 'demo'"
        file("src/main/scala/Hello.scala") << """
            class Hello {
                def greet(name: String): String = "Hello " + name
            }
        """
    }

    private void scalaBuild() {
        executer.withRepositoryMirrors()
        buildFile """
            plugins { id 'scala' }
            ${mavenCentralRepository()}
            dependencies {
                implementation "${scalaDependency(ScalaCoverage.latestSupportedScala3Version)}"
            }
        """
    }

    def "a value is one value in two forms in the Groovy DSL"() {
        scalaBuild()
        buildFile """
            tasks.named('compileScala', ScalaCompile) {
                parameters.configure {
                    sourceCompatibility = '11'
                    options.encoding = 'ISO-8859-1'
                    scalaCompileOptions {
                        encoding = 'UTF-16'
                        force = true
                        debugLevel = 'vars'
                        additionalParameters.add('-feature')
                        loggingPhases = ['typer']
                        forkOptions {
                            memoryMaximumSize = '1g'
                        }
                        incrementalOptions {
                            analysisFile = layout.buildDirectory.file('lazy.analysis')
                        }
                    }
                }
                println("task eager: " + sourceCompatibility)
                println("options eager: " + options.encoding)
                def o = scalaCompileOptions
                println("scalaCompileOptions eager: " + [o.encoding, o.force, o.debugLevel, o.additionalParameters, o.loggingPhases])
                println("fork eager: " + o.forkOptions.memoryMaximumSize)
                println("incremental eager: " + o.incrementalOptions.analysisFile.get().asFile.name)

                // ScalaCompile has no scalaCompileOptions(Action), on Gradle 9.9.3 neither
                scalaCompileOptions.with {
                    failOnError = false
                    deprecation = false
                    unchecked = false
                    optimize = true
                    encoding = 'US-ASCII'
                    force = false
                    listFiles = true
                    loggingLevel = 'verbose'
                    additionalParameters = ['-deprecation']
                    loggingPhases.add('erasure')
                    forkOptions.jvmArgs = ['-Da=b', ' ']
                }
                def lazy = parameters.scalaCompileOptions
                println("scalaCompileOptions lazy: " + [lazy.failOnError.get(), lazy.deprecation.get(), lazy.unchecked.get(), lazy.optimize.get(), lazy.encoding.get(), lazy.force.get(), lazy.listFiles.get(), lazy.loggingLevel.get(), lazy.additionalParameters.get(), lazy.loggingPhases.get()])
                println("fork lazy: " + lazy.forkOptions.jvmArgs.get())
            }
        """

        when:
        succeeds("compileScala", "--dry-run")

        then:
        outputContains("task eager: 11")
        outputContains("options eager: ISO-8859-1")
        outputContains("scalaCompileOptions eager: [UTF-16, true, vars, [-feature], [typer]]")
        outputContains("fork eager: 1g")
        outputContains("incremental eager: lazy.analysis")
        outputContains("scalaCompileOptions lazy: [false, false, false, true, US-ASCII, false, true, verbose, [-deprecation], [typer, erasure]]")
        outputContains("fork lazy: [-Da=b]")
    }

    def "a value is one value in two forms in the Kotlin DSL"() {
        executer.withRepositoryMirrors()
        buildKotlinFile """
            plugins { scala }
            ${mavenCentralRepository(GradleDsl.KOTLIN)}
            dependencies { implementation("${scalaDependency(ScalaCoverage.latestSupportedScala3Version)}") }

            tasks.compileScala {
                parameters.configure {
                    val narrow: ScalaCompileParameters = this
                    zincClasspath.from(files("lazy.jar"))
                    scalaCompileOptions {
                        val nested: org.gradle.language.scala.tasks.BaseScalaCompileOptionsParameters = this
                        encoding = "UTF-16"
                        additionalParameters.add("-feature")
                        forkOptions {
                            memoryInitialSize = "256m"
                        }
                    }
                }
                println("eager encoding: " + scalaCompileOptions.encoding)
                println("eager additionalParameters: " + scalaCompileOptions.additionalParameters)
                println("eager fork: " + scalaCompileOptions.forkOptions.memoryInitialSize)
                println("eager zincClasspath has lazy.jar: " + zincClasspath.files.any { it.name == "lazy.jar" })

                scalaCompileOptions.isForce = true
                scalaCompileOptions.loggingPhases = listOf("typer")
                println("lazy force: " + parameters.scalaCompileOptions.force.get())
                println("lazy loggingPhases: " + parameters.scalaCompileOptions.loggingPhases.get())
                parameters.scalaCompileOptions.force = false
                println("without block: " + scalaCompileOptions.isForce)
            }
        """

        when:
        succeeds("compileScala", "--dry-run")

        then:
        outputContains("eager encoding: UTF-16")
        outputContains("eager additionalParameters: [-feature]")
        outputContains("eager fork: 256m")
        outputContains("eager zincClasspath has lazy.jar: true")
        outputContains("lazy force: true")
        outputContains("lazy loggingPhases: [typer]")
        outputContains("without block: false")
    }

    def "type defaults are on the parameters object when the task is created"() {
        executer.withRepositoryMirrors()
        buildFile """
            plugins { id 'scala-base' }
            // The configuration cache resolves the zinc classpath convention when it stores the task, as on Gradle 9.9.3
            ${mavenCentralRepository()}

            tasks.register('probe', ScalaCompile) {
                def lazy = parameters.scalaCompileOptions
                println("scalaCompileOptions: " + [lazy.failOnError.get(), lazy.deprecation.get(), lazy.unchecked.get(), lazy.optimize.get(), lazy.force.get(), lazy.listFiles.get(), lazy.encoding.getOrNull(), lazy.debugLevel.getOrNull(), lazy.loggingLevel.getOrNull()])
                println("collections: " + [lazy.additionalParameters.get(), lazy.loggingPhases.present, lazy.forkOptions.jvmArgs.get()])
                println("keepAliveMode: " + lazy.keepAliveMode.get())
                def o = scalaCompileOptions
                println("eager: " + [o.failOnError, o.deprecation, o.unchecked, o.optimize, o.force, o.listFiles, o.encoding, o.debugLevel, o.loggingLevel, o.additionalParameters, o.loggingPhases])
                o.additionalParameters.add('-feature')
                println("eager add: " + [o.additionalParameters, lazy.additionalParameters.get()])
            }
        """

        when:
        succeeds("probe", "--dry-run")

        then:
        outputContains("scalaCompileOptions: [true, true, true, false, false, false, null, null, null]")
        outputContains("collections: [[], false, []]")
        outputContains("keepAliveMode: SESSION")
        // The values of Gradle 9.9.3
        outputContains("eager: [true, true, true, false, false, false, null, null, null, [], null]")
        outputContains("eager add: [[-feature], [-feature]]")
    }

    def "properties that are lazy today are the same object on the task and in parameters"() {
        scalaBuild()
        buildFile """
            tasks.named('compileScala', ScalaCompile) {
                println("javaLauncher: " + javaLauncher.is(parameters.javaLauncher))
                println("analysisFiles: " + analysisFiles.is(parameters.analysisFiles))
                println("analysisMappingFile: " + analysisMappingFile.is(parameters.analysisMappingFile))
                println("destinationDirectory: " + destinationDirectory.is(parameters.destinationDirectory))
                println("incrementalOptions: " + scalaCompileOptions.incrementalOptions.is(parameters.scalaCompileOptions.incrementalOptions))
                println("keepAliveMode: " + scalaCompileOptions.keepAliveMode.is(parameters.scalaCompileOptions.keepAliveMode))
                println("release: " + options.release.is(parameters.options.release))
            }
        """

        when:
        succeeds("compileScala", "--dry-run")

        then:
        ["javaLauncher", "analysisFiles", "analysisMappingFile", "destinationDirectory", "incrementalOptions", "keepAliveMode", "release"].each {
            outputContains("$it: true")
        }
    }

    def "plugin conventions show in parameters and a user value wins"() {
        scalaBuild()
        buildFile """
            def task = tasks.compileScala
            def lazy = task.parameters
            println("zincClasspath convention: " + [task.zincClasspath.is(configurations.zinc), lazy.zincClasspath.from.size()])
            println("scalaCompilerPlugins convention: " + task.scalaCompilerPlugins.is(configurations.scalaCompilerPlugins))
            println("scalaClasspath convention: " + lazy.scalaClasspath.files.any { it.name.startsWith('scala3-compiler_3') })
            println("keepAliveMode convention: " + lazy.scalaCompileOptions.keepAliveMode.get())
            println("incremental analysisFile: " + lazy.scalaCompileOptions.incrementalOptions.analysisFile.get().asFile.name)

            lazy.zincClasspath.from(files('added.jar'))
            println("after lazy from: " + task.zincClasspath.files*.name.contains('added.jar') + " " + task.zincClasspath.files.any { it.name.startsWith('zinc_') })

            def custom = files('custom.jar')
            task.scalaClasspath = custom
            println("eager set: " + task.scalaClasspath.is(custom) + " " + lazy.scalaClasspath.files*.name)
            lazy.scalaClasspath.setFrom(files('lazy.jar'))
            println("lazy set: " + task.scalaClasspath.files*.name)
            lazy.scalaCompileOptions.keepAliveMode = org.gradle.language.scala.tasks.KeepAliveMode.DAEMON
            println("keepAliveMode set: " + task.scalaCompileOptions.keepAliveMode.get())
        """

        when:
        succeeds("help")

        then:
        outputContains("zincClasspath convention: [true, 1]")
        outputContains("scalaCompilerPlugins convention: true")
        outputContains("scalaClasspath convention: true")
        outputContains("keepAliveMode convention: SESSION")
        outputContains("incremental analysisFile: compileScala.analysis")
        outputContains("after lazy from: true true")
        outputContains("eager set: true [custom.jar]")
        outputContains("lazy set: [lazy.jar]")
        outputContains("keepAliveMode set: DAEMON")
    }

    def "values set through parameters reach the compiler"() {
        scalaBuild()
        writeNonAsciiSource()
        buildFile """
            tasks.named('compileScala', ScalaCompile) {
                parameters.configure {
                    scalaCompileOptions {
                        encoding = 'ISO-8859-1'
                        listFiles = true
                        forkOptions.memoryMaximumSize = '301m'
                    }
                    destinationDirectory = layout.buildDirectory.dir('custom-classes')
                }
                doLast { println("additionalParameters after execution: " + scalaCompileOptions.additionalParameters) }
            }
        """

        when:
        succeeds("compileScala", "-i")

        then:
        outputContains("Source files to be compiled:")
        outputContains("maxHeapSize=301m")
        containsNonAsciiConstant(file("build/custom-classes/Umlaut.class"))
        // As on Gradle 9.9.3, the task adds the target parameter of the toolchain to its own options while it runs
        outputContains("additionalParameters after execution: [-")
    }

    def "scalaClasspath bound to another task's output runs that task first"() {
        scalaBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputDirectory abstract DirectoryProperty getOutputDirectory()
                @TaskAction void produce() { new File(outputDirectory.get().asFile, 'marker.txt').text = 'x' }
            }
            def producer = tasks.register('producer', Producer) {
                outputDirectory = layout.buildDirectory.dir('produced')
            }
            tasks.named('compileScala', ScalaCompile) {
                // map() fails when it is queried before the producer completed
                parameters.scalaClasspath.from(producer.flatMap { it.outputDirectory }.map { it })
                doLast { println("scalaClasspath: " + [scalaClasspath.files*.name.contains('produced'), scalaClasspath.files.any { it.name.startsWith('scala3-compiler_3') }]) }
            }
        """

        when:
        succeeds("compileScala")

        then:
        result.assertTaskOrder(":producer", ":compileScala")
        outputContains("scalaClasspath: [true, true]")
        file("build/classes/scala/main/Hello.class").exists()

        when:
        succeeds("compileScala")

        then:
        result.assertTaskSkipped(":compileScala")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        scalaBuild()
        writeNonAsciiSource()
        buildFile """
            tasks.named('compileScala', ScalaCompile) {
                parameters.configure {
                    scalaCompileOptions {
                        encoding = providers.gradleProperty('sourceEncoding')
                        additionalParameters.add('-feature')
                        forkOptions.memoryMaximumSize = '302m'
                    }
                }
                doLast { println("at execution: " + [scalaCompileOptions.encoding, scalaCompileOptions.additionalParameters[0], scalaCompileOptions.forkOptions.memoryMaximumSize]) }
            }
        """

        when:
        succeeds("compileScala", "--configuration-cache", "-PsourceEncoding=ISO-8859-1")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [ISO-8859-1, -feature, 302m]")
        containsNonAsciiConstant(classFile("Umlaut"))

        when:
        classFile("Umlaut").delete()
        succeeds("compileScala", "--configuration-cache", "-PsourceEncoding=ISO-8859-1")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [ISO-8859-1, -feature, 302m]")
        containsNonAsciiConstant(classFile("Umlaut"))
    }

    def "input names of a ScalaCompile task are those of Gradle 9"() {
        scalaBuild()
        buildFile """
            ${NAMES}
            tasks.register('printNames') {
                def t = tasks.named('compileScala').get()
                doLast { println("NAMES compileScala: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES compileScala: ${COMPILE_SCALA_NAMES_993}")
    }

    static final String COMPILE_SCALA_NAMES_993 = "file:classpath,file:options.annotationProcessorPath,file:options.bootstrapClasspath,file:options.sourcepath,file:scalaClasspath,file:scalaCompilerPlugins,file:source,file:zincClasspath,localState,output:destinationDirectory,output:options.generatedSourceOutputDirectory,output:options.headerOutputDirectory,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:jvmVersion,value:options,value:options.compilerArgs,value:options.debug,value:options.debugOptions,value:options.debugOptions.debugLevel,value:options.encoding,value:options.extensionDirs,value:options.failOnError,value:options.fork,value:options.forkOptions,value:options.forkOptions.executable,value:options.forkOptions.jvmArgs,value:options.incrementalAfterFailure,value:options.javaModuleMainClass,value:options.javaModuleVersion,value:options.release,value:scalaCompileOptions,value:scalaCompileOptions.additionalParameters,value:scalaCompileOptions.debugLevel,value:scalaCompileOptions.encoding,value:scalaCompileOptions.failOnError,value:scalaCompileOptions.force,value:scalaCompileOptions.forkOptions,value:scalaCompileOptions.forkOptions.jvmArgs,value:scalaCompileOptions.incrementalOptions,value:scalaCompileOptions.keepAliveMode,value:scalaCompileOptions.optimize,value:sourceCompatibility,value:targetCompatibility"

    // A source file in ISO-8859-1 that only compiles to the right constant with that encoding
    private void writeNonAsciiSource() {
        file("src/main/scala/Umlaut.scala").createFile().bytes = """
            class Umlaut {
                def value: String = "${NON_ASCII}"
            }
        """.getBytes("ISO-8859-1")
    }

    private TestFile classFile(String name) {
        return file("build/classes/scala/main/${name}.class")
    }

    private static boolean containsNonAsciiConstant(File classFile) {
        return new String(classFile.bytes, "ISO-8859-1").contains(new String(NON_ASCII.getBytes("UTF-8"), "ISO-8859-1"))
    }
}
