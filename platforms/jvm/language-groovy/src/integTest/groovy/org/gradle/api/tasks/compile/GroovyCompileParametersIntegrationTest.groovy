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
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class GroovyCompileParametersIntegrationTest extends AbstractIntegrationSpec {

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

    def setup() {
        settingsFile "rootProject.name = 'demo'"
        file("src/main/groovy/Hello.groovy") << """
            class Hello {
                String greet(String name) { "Hello " + name }
            }
        """
    }

    private void groovyBuild() {
        buildFile """
            plugins { id 'groovy' }
            dependencies { implementation localGroovy() }
        """
    }

    def "a value is one value in two forms in the Groovy DSL"() {
        groovyBuild()
        buildFile """
            tasks.named('compileGroovy', GroovyCompile) {
                parameters.configure {
                    sourceCompatibility = '11'
                    options.encoding = 'ISO-8859-1'
                    groovyOptions {
                        encoding = 'UTF-16'
                        parameters = true
                        keepStubs = true
                        fileExtensions = ['groovy']
                        optimizationOptions.put('indy', true)
                        forkOptions {
                            memoryMaximumSize = '1g'
                        }
                    }
                }
                println("task eager: " + sourceCompatibility)
                println("options eager: " + options.encoding)
                println("groovyOptions eager: " + [groovyOptions.encoding, groovyOptions.parameters, groovyOptions.keepStubs, groovyOptions.fileExtensions, groovyOptions.optimizationOptions])
                println("fork eager: " + groovyOptions.forkOptions.memoryMaximumSize)

                // GroovyCompile has no groovyOptions(Action), on Gradle 9.9.3 neither
                groovyOptions.with {
                    parameters = false
                    encoding = 'US-ASCII'
                    fork = false
                    listFiles = true
                    verbose = true
                    failOnError = false
                    javaAnnotationProcessing = true
                    optimizationOptions = [int: false]
                    forkOptions.jvmArgs = ['-Da=b']
                }
                def lazy = parameters.groovyOptions
                println("groovyOptions lazy: " + [lazy.parameters.get(), lazy.encoding.get(), lazy.fork.get(), lazy.listFiles.get(), lazy.verbose.get(), lazy.failOnError.get(), lazy.javaAnnotationProcessing.get(), lazy.optimizationOptions.get()])
                println("fork lazy: " + lazy.forkOptions.jvmArgs.get())
            }
        """

        when:
        succeeds("compileGroovy", "--dry-run")

        then:
        outputContains("task eager: 11")
        outputContains("options eager: ISO-8859-1")
        outputContains("groovyOptions eager: [UTF-16, true, true, [groovy], [indy:true]]")
        outputContains("fork eager: 1g")
        outputContains("groovyOptions lazy: [false, US-ASCII, false, true, true, false, true, [int:false]]")
        outputContains("fork lazy: [-Da=b]")
    }

    def "a value is one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { groovy }
            dependencies { implementation(localGroovy()) }

            tasks.compileGroovy {
                parameters.configure {
                    val narrow: GroovyCompileParameters = this
                    groovyClasspath.from(files("lazy.jar"))
                    groovyOptions {
                        val nested: GroovyCompileOptionsParameters = this
                        parameters = true
                        encoding = "UTF-16"
                        forkOptions {
                            memoryInitialSize = "256m"
                        }
                    }
                }
                println("eager parameters: " + groovyOptions.isParameters)
                println("eager encoding: " + groovyOptions.encoding)
                println("eager fork: " + groovyOptions.forkOptions.memoryInitialSize)
                println("eager groovyClasspath has lazy.jar: " + groovyClasspath.files.any { it.name == "lazy.jar" })

                groovyOptions.isParameters = false
                groovyOptions.fileExtensions = listOf("groovy", "gvy")
                println("lazy parameters: " + parameters.groovyOptions.parameters.get())
                println("lazy fileExtensions: " + parameters.groovyOptions.fileExtensions.get())
                parameters.groovyOptions.parameters = true
                println("without block: " + groovyOptions.isParameters)
            }
        """

        when:
        succeeds("compileGroovy", "--dry-run")

        then:
        outputContains("eager parameters: true")
        outputContains("eager encoding: UTF-16")
        outputContains("eager fork: 256m")
        outputContains("eager groovyClasspath has lazy.jar: true")
        outputContains("lazy parameters: false")
        outputContains("lazy fileExtensions: [groovy, gvy]")
        outputContains("without block: true")
    }

    def "type defaults are on the parameters object when the task is created"() {
        buildFile """
            plugins { id 'groovy-base' }

            tasks.register('probe', GroovyCompile) {
                def lazy = parameters.groovyOptions
                println("groovyOptions: " + [lazy.failOnError.get(), lazy.verbose.get(), lazy.listFiles.get(), lazy.encoding.get(), lazy.fork.get(), lazy.keepStubs.get(), lazy.javaAnnotationProcessing.get(), lazy.parameters.get()])
                println("collections: " + [lazy.fileExtensions.get(), lazy.optimizationOptions.get(), lazy.forkOptions.jvmArgs.get()])
                println("options: " + [parameters.options.incremental.get(), parameters.options.incrementalAfterFailure.get(), options.incremental])
                println("eager collections: " + [groovyOptions.fileExtensions, groovyOptions.optimizationOptions])
                groovyOptions.fileExtensions.add('gvy')
                println("eager add: " + groovyOptions.fileExtensions)
            }
        """

        when:
        succeeds("probe", "--dry-run")

        then:
        outputContains("groovyOptions: [true, false, false, UTF-8, true, false, false, false]")
        outputContains("collections: [[java, groovy], [:], []]")
        outputContains("options: [false, true, false]")
        outputContains("eager collections: [[java, groovy], [:]]")
        // Gradle 9.9.3 fails here: the default list is immutable
        outputContains("eager add: [java, groovy, gvy]")
    }

    def "properties that are lazy today are the same object on the task and in parameters"() {
        groovyBuild()
        buildFile """
            tasks.named('compileGroovy', GroovyCompile) {
                println("astTransformationClasspath: " + astTransformationClasspath.is(parameters.astTransformationClasspath))
                println("javaLauncher: " + javaLauncher.is(parameters.javaLauncher))
                println("destinationDirectory: " + destinationDirectory.is(parameters.destinationDirectory))
                println("configurationScriptFile: " + groovyOptions.configurationScriptFile.is(parameters.groovyOptions.configurationScriptFile))
                println("stubDirectory: " + groovyOptions.stubDirectory.is(parameters.groovyOptions.stubDirectory))
                println("disabledGlobalASTTransformations: " + groovyOptions.disabledGlobalASTTransformations.is(parameters.groovyOptions.disabledGlobalASTTransformations))
                println("release: " + options.release.is(parameters.options.release))
            }
        """

        when:
        succeeds("compileGroovy", "--dry-run")

        then:
        ["astTransformationClasspath", "javaLauncher", "destinationDirectory", "configurationScriptFile", "stubDirectory",
         "disabledGlobalASTTransformations", "release"].each {
            outputContains("$it: true")
        }
    }

    def "plugin conventions show in parameters and a user value wins"() {
        groovyBuild()
        buildFile """
            def task = tasks.compileGroovy
            def groovyJar = { files -> files.any { it.name.startsWith('groovy') } }
            println("groovyClasspath convention: " + groovyJar(task.parameters.groovyClasspath.files) + " " + groovyJar(task.groovyClasspath.files))
            println("disabled transformations: " + task.parameters.groovyOptions.disabledGlobalASTTransformations.get())
            println("javaLauncher present: " + task.parameters.javaLauncher.present)

            task.parameters.groovyClasspath.from(files('added.jar'))
            println("after lazy from: " + groovyJar(task.groovyClasspath.files) + " " + task.groovyClasspath.files*.name.contains('added.jar'))

            def custom = files('custom.jar')
            task.groovyClasspath = custom
            println("eager set: " + task.groovyClasspath.is(custom) + " " + task.parameters.groovyClasspath.files*.name)
            task.parameters.groovyClasspath.setFrom(files('lazy.jar'))
            println("lazy set: " + task.groovyClasspath.files*.name)
        """

        when:
        succeeds("help")

        then:
        outputContains("groovyClasspath convention: true true")
        outputContains("disabled transformations: [groovy.grape.GrabAnnotationTransformation]")
        outputContains("javaLauncher present: true")
        outputContains("after lazy from: true true")
        outputContains("eager set: true [custom.jar]")
        outputContains("lazy set: [lazy.jar]")
    }

    def "values set through parameters reach the compiler"() {
        groovyBuild()
        file("config.groovy") << """
            new File(configuration.targetDirectory, "config-ran.txt").text = "ran"
        """
        buildFile """
            tasks.named('compileGroovy', GroovyCompile) {
                parameters.configure {
                    groovyOptions {
                        parameters = true
                        fork = false
                        configurationScriptFile = layout.projectDirectory.file('config.groovy')
                    }
                    destinationDirectory = layout.buildDirectory.dir('custom-classes')
                }
            }
        """

        when:
        succeeds("compileGroovy")

        then:
        def classFile = file("build/custom-classes/Hello.class")
        hasParameterNames(classFile)
        file("build/custom-classes/config-ran.txt").text == "ran"
    }

    def "groovyClasspath bound to another task's output runs that task first"() {
        groovyBuild()
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputDirectory abstract DirectoryProperty getOutputDirectory()
                @TaskAction void produce() { new File(outputDirectory.get().asFile, 'marker.txt').text = 'x' }
            }
            def producer = tasks.register('producer', Producer) {
                outputDirectory = layout.buildDirectory.dir('produced')
            }
            tasks.named('compileGroovy', GroovyCompile) {
                // map() fails when it is queried before the producer completed
                parameters.groovyClasspath.setFrom(configurations.compileClasspath, producer.flatMap { it.outputDirectory }.map { it })
                doLast { println("groovyClasspath has produced: " + groovyClasspath.files*.name.contains('produced')) }
            }
        """

        when:
        succeeds("compileGroovy")

        then:
        result.assertTaskOrder(":producer", ":compileGroovy")
        outputContains("groovyClasspath has produced: true")
        file("build/classes/groovy/main/Hello.class").exists()
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        groovyBuild()
        buildFile """
            tasks.named('compileGroovy', GroovyCompile) {
                parameters.configure {
                    groovyOptions {
                        parameters = providers.gradleProperty('withParameters').map { it.toBoolean() }
                        optimizationOptions.put('int', false)
                        forkOptions.memoryMaximumSize = '512m'
                    }
                    options.encoding = 'UTF-8'
                }
                doLast { println("at execution: " + [groovyOptions.parameters, groovyOptions.optimizationOptions, groovyOptions.forkOptions.memoryMaximumSize, options.encoding]) }
            }
        """

        when:
        succeeds("compileGroovy", "--configuration-cache", "-PwithParameters=true")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: [true, [int:false], 512m, UTF-8]")
        hasParameterNames(file("build/classes/groovy/main/Hello.class"))

        when:
        file("build/classes/groovy/main/Hello.class").delete()
        succeeds("compileGroovy", "--configuration-cache", "-PwithParameters=true")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: [true, [int:false], 512m, UTF-8]")
        hasParameterNames(file("build/classes/groovy/main/Hello.class"))
    }

    def "input names of a GroovyCompile task are those of Gradle 9"() {
        groovyBuild()
        buildFile """
            ${NAMES}
            tasks.register('printNames') {
                def t = tasks.named('compileGroovy').get()
                doLast { println("NAMES compileGroovy: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES compileGroovy: file:astTransformationClasspath,file:classpath,file:groovyClasspath,file:groovyOptions.configurationScriptFile,file:options.annotationProcessorPath,file:options.bootstrapClasspath,file:options.sourcepath,file:stableSources,output:destinationDirectory,output:options.generatedSourceOutputDirectory,output:options.headerOutputDirectory,output:previousCompilationData,value:groovyCompilerJvmVersion,value:groovyOptions,value:groovyOptions.disabledGlobalASTTransformations,value:groovyOptions.encoding,value:groovyOptions.failOnError,value:groovyOptions.fileExtensions,value:groovyOptions.fork,value:groovyOptions.forkOptions,value:groovyOptions.forkOptions.jvmArgs,value:groovyOptions.javaAnnotationProcessing,value:groovyOptions.keepStubs,value:groovyOptions.optimizationOptions,value:groovyOptions.parameters,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:options,value:options.compilerArgs,value:options.debug,value:options.debugOptions,value:options.debugOptions.debugLevel,value:options.encoding,value:options.extensionDirs,value:options.failOnError,value:options.fork,value:options.forkOptions,value:options.forkOptions.executable,value:options.forkOptions.jvmArgs,value:options.incrementalAfterFailure,value:options.javaModuleMainClass,value:options.javaModuleVersion,value:options.release,value:sourceCompatibility,value:targetCompatibility")
    }

    private static boolean hasParameterNames(File classFile) {
        return new String(classFile.bytes, "ISO-8859-1").contains("MethodParameters")
    }
}
