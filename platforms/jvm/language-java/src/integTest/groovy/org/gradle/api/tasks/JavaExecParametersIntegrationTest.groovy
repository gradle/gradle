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

import javax.tools.ToolProvider

class JavaExecParametersIntegrationTest extends AbstractIntegrationSpec {

    private static final String MAIN = """
        import java.lang.management.ManagementFactory;
        import java.util.stream.Collectors;

        public class Main {
            public static void main(String[] args) throws Exception {
                System.out.println("ARGS " + String.join(",", args));
                System.out.println("ENV " + System.getenv("LAZY_ENV") + " " + System.getenv("EAGER_ENV"));
                System.out.println("PROPS " + System.getProperty("lazy.prop") + " " + System.getProperty("eager.prop"));
                System.out.println("ENCODING " + System.getProperty("file.encoding"));
                System.out.println("JVM " + ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                    .filter(a -> a.startsWith("-Xm") || a.equals("-ea") || a.startsWith("-D") && a.contains("arg") || a.startsWith("-agentlib:jdwp"))
                    .sorted()
                    .collect(Collectors.joining(",")));
                System.out.println("DIR " + new java.io.File(".").getCanonicalFile().getName());
                java.net.URL resource = ClassLoader.getSystemResource("res.txt");
                System.out.println("RES " + (resource == null ? "none" : resource.getPath().contains("src/main/resources") ? "source" : "build"));
            }
        }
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
        file("src/main/java/Main.java") << MAIN
        file("lazy-work").mkdirs()
        file("eager-work").mkdirs()
    }

    def "JavaExec values are one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            def java = org.gradle.internal.jvm.Jvm.current().javaExecutable.absolutePath

            tasks.register('run', JavaExec) {
                parameters.configure {
                    executable = java
                    classpath.from(sourceSets.main.runtimeClasspath)
                    mainClass = 'Main'
                    args.add('lazy1')
                    environment.put('LAZY_ENV', 'lazy')
                    systemProperties.put('lazy.prop', 'lazy')
                    jvmArgs.add('-Dlazyarg=1')
                    jvmArguments.add('-Dlazyarg2=1')
                    minHeapSize = '16m'
                    maxHeapSize = '256m'
                    defaultCharacterEncoding = 'ISO-8859-1'
                    enableAssertions = true
                    ignoreExitValue = true
                    workingDirectory = layout.projectDirectory.dir('lazy-work')
                    modularity { inferModulePath = false }
                }
                println("executable eager: " + (executable == java))
                println("classpath eager: " + classpath.files.collect { it.name })
                println("mainClass eager: " + mainClass.get())
                println("args eager: " + args)
                println("environment eager: " + environment['LAZY_ENV'])
                println("systemProperties eager: " + systemProperties)
                println("jvmArgs eager: " + jvmArgs)
                println("minHeapSize eager: " + minHeapSize)
                println("maxHeapSize eager: " + maxHeapSize)
                println("defaultCharacterEncoding eager: " + defaultCharacterEncoding)
                println("enableAssertions eager: " + enableAssertions)
                println("ignoreExitValue eager: " + ignoreExitValue)
                println("workingDir eager: " + workingDir.name)
                println("inferModulePath eager: " + modularity.inferModulePath.get())
                println("same objects: " + [
                    mainClass.is(parameters.mainClass),
                    mainModule.is(parameters.mainModule),
                    modularity.is(parameters.modularity),
                    javaLauncher.is(parameters.javaLauncher),
                    jvmArguments.is(parameters.jvmArgs),
                    parameters.jvmArguments.is(parameters.jvmArgs),
                    workingDirectory.is(parameters.workingDirectory),
                    debugOptions.is(parameters.debugOptions),
                    executionResult.is(parameters.executionResult)
                ])

                args('eager1')
                environment('EAGER_ENV', 'eager')
                systemProperty('eager.prop', 'eager')
                jvmArgs('-Deagerarg=1')
                maxHeapSize = '300m'
                ignoreExitValue = false
                workingDir = file('eager-work')
                println("args lazy: " + parameters.args.get())
                println("environment lazy: " + parameters.environment.get()['EAGER_ENV'] + " " + parameters.environment.get()['LAZY_ENV'])
                println("systemProperties lazy: " + parameters.systemProperties.get())
                println("jvmArgs lazy: " + parameters.jvmArgs.get())
                println("maxHeapSize lazy: " + parameters.maxHeapSize.get())
                println("ignoreExitValue lazy: " + parameters.ignoreExitValue.get())
                println("workingDirectory lazy: " + parameters.workingDirectory.get().asFile.name)
            }

            tasks.register('notRun', JavaExec) {
                parameters.bootstrapClasspath.from('lazy-boot.jar')
                parameters.debugOptions.enabled = true
                parameters.argumentProviders.add({ ['provided'] } as CommandLineArgumentProvider)
                parameters.jvmArgumentProviders.add({ ['-Dprovidedarg=1'] } as CommandLineArgumentProvider)
                println("bootstrapClasspath eager: " + bootstrapClasspath.files.collect { it.name })
                println("debug eager: " + debug)
                println("providers eager: " + argumentProviders.size() + " " + jvmArgumentProviders.size())
                bootstrapClasspath('eager-boot.jar')
                debug = false
                println("bootstrapClasspath lazy: " + parameters.bootstrapClasspath.files.collect { it.name })
                println("debug lazy: " + parameters.debugOptions.enabled.get())
            }
        """

        when:
        succeeds("run", "notRun", "--dry-run")

        then:
        outputContains("executable eager: true")
        outputContains("classpath eager: [main, main]")
        outputContains("mainClass eager: Main")
        outputContains("args eager: [lazy1]")
        outputContains("environment eager: lazy")
        outputContains("systemProperties eager: [lazy.prop:lazy]")
        outputContains("jvmArgs eager: [-Dlazyarg=1, -Dlazyarg2=1]")
        outputContains("minHeapSize eager: 16m")
        outputContains("maxHeapSize eager: 256m")
        outputContains("defaultCharacterEncoding eager: ISO-8859-1")
        outputContains("enableAssertions eager: true")
        outputContains("ignoreExitValue eager: true")
        outputContains("workingDir eager: lazy-work")
        outputContains("inferModulePath eager: false")
        outputContains("same objects: [true, true, true, true, true, true, true, true, true]")
        outputContains("args lazy: [lazy1, eager1]")
        outputContains("environment lazy: eager lazy")
        outputContains("systemProperties lazy: [lazy.prop:lazy, eager.prop:eager]")
        outputContains("jvmArgs lazy: [-Dlazyarg=1, -Dlazyarg2=1, -Deagerarg=1]")
        outputContains("maxHeapSize lazy: 300m")
        outputContains("ignoreExitValue lazy: false")
        outputContains("workingDirectory lazy: eager-work")
        outputContains("bootstrapClasspath eager: [lazy-boot.jar]")
        outputContains("debug eager: true")
        outputContains("providers eager: 1 1")
        outputContains("bootstrapClasspath lazy: [lazy-boot.jar, eager-boot.jar]")
        outputContains("debug lazy: false")

        when:
        succeeds("run")

        then:
        outputContains("ARGS lazy1,eager1")
        outputContains("ENV lazy eager")
        outputContains("PROPS lazy eager")
        outputContains("ENCODING ISO-8859-1")
        outputContains("JVM -Deagerarg=1,-Dlazyarg2=1,-Dlazyarg=1,-Xms16m,-Xmx300m,-ea")
        outputContains("DIR eager-work")
    }

    def "JavaExec values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            tasks.register<JavaExec>("run") {
                parameters.configure {
                    classpath.from(sourceSets.main.map { it.runtimeClasspath })
                    mainClass = "Main"
                    args.add("lazy1")
                    environment.put("LAZY_ENV", "lazy")
                    systemProperties.put("lazy.prop", "lazy")
                    jvmArgs.add("-Dlazyarg=1")
                    jvmArguments.add("-Dlazyarg2=1")
                    maxHeapSize = "256m"
                    enableAssertions = true
                    workingDirectory = layout.projectDirectory.dir("lazy-work")
                    modularity { inferModulePath = false }
                    debugOptions { port = 6006 }
                }
                println("mainClass eager: " + mainClass.get())
                println("args eager: " + args)
                println("environment eager: " + environment["LAZY_ENV"])
                println("systemProperties eager: " + systemProperties)
                println("jvmArgs eager: " + jvmArgs)
                println("maxHeapSize eager: " + maxHeapSize)
                println("enableAssertions eager: " + enableAssertions)
                println("workingDir eager: " + workingDir.name)
                println("inferModulePath eager: " + modularity.inferModulePath.get())
                println("debug port eager: " + debugOptions.port.get())
                println("same jvmArguments: " + (jvmArguments === parameters.jvmArgs))

                args("eager1")
                environment("EAGER_ENV", "eager")
                systemProperty("eager.prop", "eager")
                jvmArgs("-Deagerarg=1")
                maxHeapSize = "300m"
                workingDir = file("eager-work")
                println("args lazy: " + parameters.args.get())
                println("jvmArgs lazy: " + parameters.jvmArgs.get())
                println("maxHeapSize lazy: " + parameters.maxHeapSize.get())
            }
        """

        when:
        succeeds("run")

        then:
        outputContains("mainClass eager: Main")
        outputContains("args eager: [lazy1]")
        outputContains("environment eager: lazy")
        outputContains("systemProperties eager: {lazy.prop=lazy}")
        outputContains("jvmArgs eager: [-Dlazyarg=1, -Dlazyarg2=1]")
        outputContains("maxHeapSize eager: 256m")
        outputContains("enableAssertions eager: true")
        outputContains("workingDir eager: lazy-work")
        outputContains("inferModulePath eager: false")
        outputContains("debug port eager: 6006")
        outputContains("same jvmArguments: true")
        outputContains("args lazy: [lazy1, eager1]")
        outputContains("jvmArgs lazy: [-Dlazyarg=1, -Dlazyarg2=1, -Deagerarg=1]")
        outputContains("maxHeapSize lazy: 300m")
        outputContains("ARGS lazy1,eager1")
        outputContains("ENV lazy eager")
        outputContains("PROPS lazy eager")
        outputContains("JVM -Deagerarg=1,-Dlazyarg2=1,-Dlazyarg=1,-Xmx300m,-ea")
        outputContains("DIR eager-work")
    }

    def "one Groovy method and one Kotlin function that take JavaForkParameters configure Test and JavaExec"() {
        file("groovy/build.gradle") << """
            plugins { id 'java' }

            void forkDefaults(JavaForkParameters fork) {
                fork.maxHeapSize = '200m'
                fork.systemProperties.put('shared', 'groovy')
                fork.jvmArgs.add('-Dsharedarg=1')
                fork.environment.put('SHARED', 'groovy')
                fork.debugOptions { port = 7007 }
            }

            tasks.named('test', Test) { forkDefaults(parameters) }
            tasks.register('run', JavaExec) { parameters.configure { forkDefaults(delegate) } }

            [tasks.test, tasks.run].each { t ->
                println(t.name + ": " + [t.maxHeapSize, t.systemProperties['shared'], t.jvmArgs, t.environment['SHARED'], t.debugOptions.port.get()])
            }
        """
        file("kotlin/build.gradle.kts") << """
            plugins { java }

            fun JavaForkParameters.forkDefaults() {
                maxHeapSize = "200m"
                systemProperties.put("shared", "kotlin")
                jvmArgs.add("-Dsharedarg=1")
                environment.put("SHARED", "kotlin")
                debugOptions { port = 7007 }
            }

            tasks.test { parameters.forkDefaults() }
            tasks.register<JavaExec>("run") { parameters.configure { forkDefaults() } }

            listOf<JavaForkOptions>(tasks.test.get(), tasks.named<JavaExec>("run").get()).forEach { t ->
                println((t as Task).name + ": " + listOf(t.maxHeapSize, t.systemProperties["shared"], t.jvmArgs, t.environment["SHARED"], t.debugOptions.port.get()))
            }
        """
        settingsFile """
            rootProject.name = 'shared'
            include 'groovy', 'kotlin'
        """

        when:
        succeeds("help")

        then:
        outputContains("test: [200m, groovy, [-Dsharedarg=1], groovy, 7007]")
        outputContains("run: [200m, groovy, [-Dsharedarg=1], groovy, 7007]")
        outputContains("test: [200m, kotlin, [-Dsharedarg=1], kotlin, 7007]")
        outputContains("run: [200m, kotlin, [-Dsharedarg=1], kotlin, 7007]")
    }

    def "JavaExec values bound to task outputs through parameters give dependencies and are read at execution"() {
        buildFile """
            plugins { id 'java' }
            ${PRODUCER}

            def javaProducer = tasks.register('javaProducer', Producer) {
                text = org.gradle.internal.jvm.Jvm.current().javaExecutable.absolutePath
                outputFile = layout.buildDirectory.file('java.txt')
            }
            tasks.register('run', JavaExec) {
                mainClass = 'Main'
                parameters.classpath.from(tasks.named('jar'))
                parameters.args.add(producer.flatMap { it.outputFile }.map { it.asFile.text })
            }
            tasks.register('environmentOnly', JavaExec) {
                mainClass = 'Main'
                classpath = sourceSets.main.runtimeClasspath
                parameters.environment.put('LAZY_ENV', producer.flatMap { it.outputFile }.map { it.asFile.text })
            }
            tasks.register('executableOnly', JavaExec) {
                mainClass = 'Main'
                classpath = sourceSets.main.runtimeClasspath
                parameters.executable = javaProducer.flatMap { it.outputFile }.map { it.asFile.text }
                args('exe')
            }
        """

        when:
        succeeds("run")

        then:
        executedAndNotSkipped(":producer", ":jar", ":run")
        outputContains("ARGS produced")

        when:
        file("build/produced.txt").delete()
        succeeds("environmentOnly")

        then:
        executedAndNotSkipped(":producer", ":environmentOnly")
        outputContains("ENV produced null")

        when:
        // The configuration cache reads the executable early, see the next test
        executer.withArgument("--no-configuration-cache")
        succeeds("executableOnly")

        then:
        executedAndNotSkipped(":javaProducer", ":executableOnly")
        outputContains("ARGS exe")
    }

    def "a JavaExec executable bound to a task output is read when the configuration cache stores the Java launcher"() {
        buildFile """
            plugins { id 'java' }
            ${PRODUCER}

            tasks.register('executableOnly', JavaExec) {
                mainClass = 'Main'
                classpath = sourceSets.main.runtimeClasspath
                parameters.executable = producer.flatMap { it.outputFile }.map { it.asFile.text }
            }
        """

        when:
        executer.withStackTraceChecksDisabled()
        fails("executableOnly", "--configuration-cache", "--stacktrace")

        then:
        notExecuted(":producer")
        failure.assertHasDescription("Failed to query the value of task ':executableOnly' property 'parameters.executable'.")
        failure.assertHasCause("Querying the mapped value of flatmap(provider(task 'producer', class Producer)) before task ':producer' has completed is not supported.")
        failure.assertHasErrorOutput("JavaExecExecutableUtils.getExecutableOverrideToolchainSpec")
    }

    def "command-line options --args and --debug-jvm write parameters"() {
        def port = new ServerSocket(0).withCloseable { it.localPort }
        buildFile """
            plugins { id 'java' }

            tasks.register('run', JavaExec) {
                mainClass = 'Main'
                classpath = sourceSets.main.runtimeClasspath
                debugOptions {
                    server = true
                    suspend = false
                    host = '127.0.0.1'
                    port = ${port}
                }
                doFirst { t ->
                    println("args lazy: " + t.parameters.args.get())
                    println("debug lazy: " + t.parameters.debugOptions.enabled.get())
                }
            }
        """

        when:
        succeeds("run", "--args=one two", "--debug-jvm")

        then:
        outputContains("args lazy: [one, two]")
        outputContains("debug lazy: true")
        outputContains("ARGS one,two")
        outputContains("JVM -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:${port}")
    }

    def "ExecOperations.javaexec and providers.javaexec work as before"() {
        compileMainInto(file("prebuilt"))
        buildFile """
            abstract class UsesExecOperations extends DefaultTask {
                @Inject abstract ExecOperations getExecOperations()
                @InputFiles abstract ConfigurableFileCollection getRuntime()
                @TaskAction void run() {
                    def out = new ByteArrayOutputStream()
                    def result = execOperations.javaexec {
                        classpath(runtime)
                        mainClass = 'Main'
                        args('operations')
                        systemProperty('lazy.prop', 'operations-prop')
                        jvmArgs('-Xmx128m')
                        standardOutput = out
                    }
                    println("OPERATIONS " + out.toString().readLines().findAll { it.startsWith('ARGS') || it.startsWith('PROPS') || it.startsWith('JVM') }.join('|') + " exit " + result.exitValue)
                }
            }
            tasks.register('operations', UsesExecOperations) {
                runtime.from('prebuilt')
            }

            def providerOutput = providers.javaexec {
                classpath('prebuilt')
                mainClass = 'Main'
                args('provider')
                environment('LAZY_ENV', 'provider-env')
            }.standardOutput.asText
            tasks.register('providerJavaExec') {
                doLast { println("PROVIDER " + providerOutput.get().readLines().findAll { it.startsWith('ARGS') || it.startsWith('ENV') }.join('|')) }
            }
        """

        when:
        succeeds("operations", "providerJavaExec")

        then:
        outputContains("OPERATIONS ARGS operations|PROPS operations-prop null|JVM -Xmx128m exit 0")
        outputContains("PROVIDER ARGS provider|ENV provider-env null")
    }

    def "the execution result of JavaExec is readable through the task and through parameters"() {
        buildFile """
            plugins { id 'java' }

            tasks.register('run', JavaExec) {
                mainClass = 'Main'
                classpath = sourceSets.main.runtimeClasspath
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

    def "JavaExec values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        buildFile """
            plugins { id 'java' }

            tasks.register('run', JavaExec) {
                parameters.configure {
                    classpath.from(sourceSets.main.runtimeClasspath)
                    mainClass = 'Main'
                    args.add('cached')
                    args.add(providers.gradleProperty('extra').orElse('none'))
                    environment.put('LAZY_ENV', 'cached-env')
                    systemProperties.put('lazy.prop', 'cached-prop')
                    jvmArgs.add('-Dcachedarg=1')
                    maxHeapSize = '200m'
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
        outputContains("PROPS cached-prop null")
        outputContains("JVM -Dcachedarg=1,-Xmx200m")
        outputContains("DIR lazy-work")
        outputContains("same result: true")

        when:
        succeeds("run", "--configuration-cache", "-Pextra=one")

        then:
        configurationCache.assertStateLoaded()
        outputContains("ARGS cached,one")
        outputContains("ENV cached-env null")
        outputContains("PROPS cached-prop null")
        outputContains("JVM -Dcachedarg=1,-Xmx200m")
        outputContains("DIR lazy-work")
        outputContains("same result: true")
    }

    def "a subclass of JavaExec in buildSrc that changes values in exec() and filters its classpath shares parameters"() {
        file("src/main/resources/res.txt") << "resource"
        file("buildSrc/src/main/groovy/BootLikeRun.groovy") << """
            import org.gradle.api.tasks.JavaExec
            import org.gradle.api.tasks.SourceSet

            // The patterns of Spring Boot's BootRun
            abstract class BootLikeRun extends JavaExec {
                void sourceResources(SourceSet sourceSet) {
                    File resourcesDir = sourceSet.output.resourcesDir
                    setClasspath(project.files(sourceSet.resources.srcDirs, getClasspath()).filter { it != resourcesDir })
                }

                @Override
                void exec() {
                    environment('EAGER_ENV', 'from-exec')
                    jvmArgs('-Dexecarg=1')
                    args('from-exec')
                    super.exec()
                }
            }
        """
        buildFile """
            plugins { id 'java' }

            tasks.register('bootLike', BootLikeRun) {
                mainClass = 'Main'
                classpath = sourceSets.main.runtimeClasspath
                sourceResources(sourceSets.main)
                parameters.args.add('lazy')
                parameters.environment.put('LAZY_ENV', 'lazy')
                println("parameters type: " + (parameters instanceof JavaExecParameters))
            }
        """

        when:
        succeeds("bootLike")

        then:
        outputContains("parameters type: true")
        outputContains("ARGS lazy,from-exec")
        outputContains("ENV lazy from-exec")
        outputContains("JVM -Dexecarg=1")
        outputContains("RES source")
    }

    def "input names of a JavaExec task are those of Gradle 9"() {
        buildFile """
            import org.gradle.internal.properties.PropertyVisitor
            import org.gradle.internal.properties.bean.PropertyWalker
            import org.gradle.internal.reflect.validation.TypeValidationContext

            plugins { id 'java' }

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

            tasks.register('bareJavaExec', JavaExec) {
                mainClass = 'Main'
            }
            tasks.register('printNames') {
                def b = tasks.named('bareJavaExec').get()
                doLast {
                    println("NAMES bareJavaExec: " + names(b).join(','))
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES bareJavaExec: file:bootstrapClasspath,file:classpath,value:args,value:debug,value:debugOptions,value:debugOptions.enabled,value:debugOptions.host,value:debugOptions.port,value:debugOptions.server,value:debugOptions.suspend,value:defaultCharacterEncoding,value:enableAssertions,value:ignoreExitValue,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:jvmArgs,value:mainClass,value:mainModule,value:maxHeapSize,value:minHeapSize,value:modularity,value:modularity.inferModulePath,value:systemProperties")
    }

    private static void compileMainInto(File classesDir) {
        def sourceDir = new File(classesDir.parentFile, "prebuilt-src")
        sourceDir.mkdirs()
        classesDir.mkdirs()
        def source = new File(sourceDir, "Main.java")
        source.text = MAIN
        assert ToolProvider.systemJavaCompiler.run(null, null, null, "-d", classesDir.absolutePath, source.absolutePath) == 0
    }
}
