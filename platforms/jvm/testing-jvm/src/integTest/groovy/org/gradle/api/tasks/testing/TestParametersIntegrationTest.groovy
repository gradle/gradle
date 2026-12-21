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

package org.gradle.api.tasks.testing

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class TestParametersIntegrationTest extends AbstractIntegrationSpec {

    def "task values are one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                parameters.configure {
                    failFast = true
                    ignoreFailures = true
                    maxParallelForks = 3
                    forkEvery = 5L
                    scanForTestClasses = false
                    classpath.from('lazy-classpath')
                    testClassesDirs.from('lazy-classes')
                    includes.add('**/*Lazy*')
                    excludes.add('**/*Skip*')
                }
                println("failFast eager: " + failFast)
                println("ignoreFailures eager: " + ignoreFailures)
                println("maxParallelForks eager: " + maxParallelForks)
                println("forkEvery eager: " + forkEvery)
                println("scanForTestClasses eager: " + scanForTestClasses)
                // The java plugin's values come first
                println("classpath eager: " + classpath.files.collect { it.name }.last())
                println("testClassesDirs eager: " + testClassesDirs.files.collect { it.name }.last())
                println("includes eager: " + includes)
                println("excludes eager: " + excludes)

                failFast = false
                ignoreFailures = false
                maxParallelForks = 2
                forkEvery = 7
                scanForTestClasses = true
                classpath = files('eager-classpath')
                include('**/*Eager*')
                exclude('**/*Other*')
                println("failFast lazy: " + parameters.failFast.get())
                println("ignoreFailures lazy: " + parameters.ignoreFailures.get())
                println("maxParallelForks lazy: " + parameters.maxParallelForks.get())
                println("forkEvery lazy: " + parameters.forkEvery.get())
                println("scanForTestClasses lazy: " + parameters.scanForTestClasses.get())
                println("classpath lazy: " + parameters.classpath.files.collect { it.name })
                println("includes lazy: " + parameters.includes.get())
                println("excludes lazy: " + parameters.excludes.get())
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("failFast eager: true")
        outputContains("ignoreFailures eager: true")
        outputContains("maxParallelForks eager: 3")
        outputContains("forkEvery eager: 5")
        outputContains("scanForTestClasses eager: false")
        outputContains("classpath eager: lazy-classpath")
        outputContains("testClassesDirs eager: lazy-classes")
        outputContains("includes eager: [**/*Lazy*]")
        outputContains("excludes eager: [**/*Skip*]")
        outputContains("failFast lazy: false")
        outputContains("ignoreFailures lazy: false")
        outputContains("maxParallelForks lazy: 2")
        outputContains("forkEvery lazy: 7")
        outputContains("scanForTestClasses lazy: true")
        outputContains("classpath lazy: [eager-classpath]")
        outputContains("includes lazy: [**/*Lazy*, **/*Eager*]")
        outputContains("excludes lazy: [**/*Skip*, **/*Other*]")
    }

    def "fork values are one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                parameters.configure {
                    systemProperties.put('lazy.prop', 'lazy')
                    environment.put('LAZY_ENV', 'lazy')
                    jvmArgs.add('-Dlazy.arg=1')
                    jvmArgs.add('-XX:+UseSerialGC')
                    minHeapSize = '16m'
                    maxHeapSize = '256m'
                    defaultCharacterEncoding = 'UTF-16'
                    enableAssertions = false
                    bootstrapClasspath.from('lazy-boot.jar')
                    executable = org.gradle.internal.jvm.Jvm.current().javaExecutable.absolutePath
                    workingDirectory = layout.projectDirectory.dir('lazy-work')
                    debugOptions {
                        port = 6006
                    }
                }
                println("systemProperties eager: " + systemProperties)
                println("environment eager: " + environment['LAZY_ENV'])
                println("jvmArgs eager: " + jvmArgs)
                println("minHeapSize eager: " + minHeapSize)
                println("maxHeapSize eager: " + maxHeapSize)
                println("defaultCharacterEncoding eager: " + defaultCharacterEncoding)
                println("enableAssertions eager: " + enableAssertions)
                println("bootstrapClasspath eager: " + bootstrapClasspath.files.collect { it.name })
                println("executable eager: " + (executable == org.gradle.internal.jvm.Jvm.current().javaExecutable.absolutePath))
                println("workingDir eager: " + workingDir.name)
                println("debug port eager: " + debugOptions.port.get())
                println("same workingDirectory: " + workingDirectory.is(parameters.workingDirectory))
                println("same debugOptions: " + debugOptions.is(parameters.debugOptions))

                systemProperty('eager.prop', 'eager')
                environment('EAGER_ENV', 'eager')
                jvmArgs('-Xss2m')
                maxHeapSize = '512m'
                debug = true
                enableAssertions = true
                workingDir = file('eager-work')
                println("systemProperties lazy: " + parameters.systemProperties.get())
                println("environment lazy: " + parameters.environment.get()['EAGER_ENV'] + " " + parameters.environment.get()['LAZY_ENV'])
                println("jvmArgs lazy: " + parameters.jvmArgs.get())
                println("maxHeapSize lazy: " + parameters.maxHeapSize.get())
                println("debug lazy: " + parameters.debugOptions.enabled.get())
                println("enableAssertions lazy: " + parameters.enableAssertions.get())
                println("workingDirectory lazy: " + parameters.workingDirectory.get().asFile.name)
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("systemProperties eager: [lazy.prop:lazy]")
        outputContains("environment eager: lazy")
        outputContains("jvmArgs eager: [-Dlazy.arg=1, -XX:+UseSerialGC]")
        outputContains("minHeapSize eager: 16m")
        outputContains("maxHeapSize eager: 256m")
        outputContains("defaultCharacterEncoding eager: UTF-16")
        outputContains("enableAssertions eager: false")
        outputContains("bootstrapClasspath eager: [lazy-boot.jar]")
        outputContains("executable eager: true")
        outputContains("workingDir eager: lazy-work")
        outputContains("debug port eager: 6006")
        outputContains("same workingDirectory: true")
        outputContains("same debugOptions: true")
        outputContains("systemProperties lazy: [lazy.prop:lazy, eager.prop:eager]")
        outputContains("environment lazy: eager lazy")
        outputContains("jvmArgs lazy: [-Dlazy.arg=1, -XX:+UseSerialGC, -Xss2m]")
        outputContains("maxHeapSize lazy: 512m")
        outputContains("debug lazy: true")
        outputContains("enableAssertions lazy: true")
        outputContains("workingDirectory lazy: eager-work")
    }

    def "filter, test logging and a log level are one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                parameters.configure {
                    filter {
                        includePatterns.add('*LazyTest')
                        failOnNoMatchingTests = false
                    }
                    testLogging {
                        showStackTraces = false
                        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                        info {
                            events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.STARTED)
                        }
                    }
                }
                println("filter eager: " + filter.includePatterns + " " + filter.failOnNoMatchingTests)
                println("testLogging eager: " + testLogging.showStackTraces + " " + testLogging.exceptionFormat + " " + testLogging.lifecycle.showStackTraces)
                println("info eager: " + testLogging.info.events.sort())

                filter.includeTestsMatching('*EagerTest')
                testLogging.showCauses = false
                testLogging.info.events('passed')
                testLogging.debug { minGranularity = 3 }
                println("filter lazy: " + parameters.filter.includePatterns.get())
                println("testLogging lazy: " + parameters.testLogging.showCauses.get() + " " + parameters.testLogging.lifecycle.showCauses.get())
                println("info lazy: " + parameters.testLogging.info.events.get().sort())
                println("debug lazy: " + parameters.testLogging.debug.minGranularity.get())
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("filter eager: [*LazyTest] false")
        outputContains("testLogging eager: false FULL false")
        outputContains("info eager: [STARTED, SKIPPED, FAILED, STANDARD_OUT, STANDARD_ERROR]")
        outputContains("filter lazy: [*LazyTest, *EagerTest]")
        outputContains("testLogging lazy: false false")
        outputContains("info lazy: [STARTED, PASSED, SKIPPED, FAILED, STANDARD_OUT, STANDARD_ERROR]")
        outputContains("debug lazy: 3")
    }

    def "reports in parameters are the reports of the task"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('test', Test) {
                parameters.configure {
                    reports {
                        html.required = false
                    }
                }
                println("same reports: " + reports.is(parameters.reports))
                println("html required: " + reports.html.required.get())
            }
        """

        when:
        succeeds("test", "--dry-run")

        then:
        outputContains("same reports: true")
        outputContains("html required: false")
    }

    def "values set through parameters reach the test process"() {
        file("src/test/java/ParametersTest.java") << """
            import org.junit.Test;
            import java.lang.management.ManagementFactory;

            public class ParametersTest {
                @Test
                public void prints() {
                    System.out.println("property=" + System.getProperty("lazy.prop"));
                    System.out.println("env=" + System.getenv("LAZY_ENV"));
                    System.out.println("args=" + ManagementFactory.getRuntimeMXBean().getInputArguments().contains("-Xss2m"));
                    System.out.println("heap=" + ManagementFactory.getRuntimeMXBean().getInputArguments().contains("-Xmx300m"));
                    System.out.println("encoding=" + System.getProperty("file.encoding"));
                }

                @Test
                public void skipped() {
                    throw new RuntimeException("filtered out");
                }
            }
        """
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            dependencies { testImplementation 'junit:junit:4.13.2' }

            tasks.named('test', Test) {
                parameters.configure {
                    useJUnit()
                    systemProperties.put('lazy.prop', providers.provider { 'from-provider' })
                    environment.put('LAZY_ENV', 'lazy-env')
                    jvmArgs.add('-Xss2m')
                    maxHeapSize = '300m'
                    defaultCharacterEncoding = 'UTF-8'
                    filter { includePatterns.add('ParametersTest.prints') }
                    testLogging { events.add(org.gradle.api.tasks.testing.logging.TestLogEvent.STANDARD_OUT) }
                }
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("property=from-provider")
        outputContains("env=lazy-env")
        outputContains("args=true")
        outputContains("heap=true")
        outputContains("encoding=UTF-8")
    }

    def "providers set through parameters carry their task dependencies and are not resolved at configuration time"() {
        buildFile """
            plugins { id 'java' }

            abstract class Producer extends DefaultTask {
                @OutputFile
                abstract RegularFileProperty getOutputFile()

                @TaskAction
                void run() {
                    outputFile.get().asFile.text = '2'
                }
            }

            def forks = tasks.register('forks', Producer) { outputFile = layout.buildDirectory.file('forks.txt') }
            def arg = tasks.register('arg', Producer) { outputFile = layout.buildDirectory.file('arg.txt') }
            def extra = tasks.register('extra', Producer) { outputFile = layout.buildDirectory.file('extra.jar') }

            tasks.named('test', Test) {
                parameters.configure {
                    maxParallelForks = forks.flatMap { it.outputFile }.map {
                        println("resolving maxParallelForks")
                        it.asFile.text.toInteger()
                    }
                    jvmArgs.add(arg.flatMap { it.outputFile }.map {
                        println("resolving jvmArgs")
                        '-Dvalue=' + it.asFile.text
                    })
                    classpath.from(extra)
                }
            }
            gradle.taskGraph.whenReady {
                println("graph ready")
            }
        """

        file("src/test/java/SomeTest.java") << "public class SomeTest { @org.junit.Test public void ok() {} }"
        buildFile << """
            ${mavenCentralRepository()}
            dependencies { testImplementation 'junit:junit:4.13.2' }
        """

        when:
        succeeds("test")

        then:
        executedAndNotSkipped(":forks", ":arg", ":extra", ":test")
        def graphReady = output.indexOf("graph ready")
        graphReady >= 0
        output.indexOf("resolving maxParallelForks") > graphReady
        output.indexOf("resolving jvmArgs") > graphReady
    }

    def "outputs read through parameters carry the test task"() {
        buildFile """
            plugins { id 'java' }

            def test = tasks.named('test', Test) {
                parameters.options.testNG.outputDirectory = layout.buildDirectory.dir('testng-out')
            }
            tasks.register('binaryResultsConsumer') {
                inputs.dir(test.flatMap { it.parameters.binaryResultsDirectory })
                doLast { }
            }
            tasks.register('testNGConsumer') {
                inputs.dir(test.flatMap { it.parameters.options.testNG.outputDirectory })
                doLast { }
            }
        """

        when:
        succeeds("binaryResultsConsumer", "--dry-run")

        then:
        outputContains(":test SKIPPED")

        when:
        succeeds("testNGConsumer", "--dry-run")

        then:
        outputContains(":test SKIPPED")
    }

    def "default TestNG output directory read through parameters carries the test task"() {
        buildFile """
            plugins { id 'java' }

            def test = tasks.named('test', Test)
            tasks.register('testNGConsumer') {
                inputs.dir(test.flatMap { it.parameters.options.testNG.outputDirectory })
                doLast { }
            }
        """

        when:
        succeeds("testNGConsumer", "--dry-run")

        then:
        outputContains(":test SKIPPED")
    }

    def "input names of the test task are those of Gradle 9"() {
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

            tasks.register('junitPlatformTest', Test) { useJUnitPlatform() }
            tasks.register('testNGTest', Test) { useTestNG() }

            tasks.register('printNames') {
                def t = tasks.named('test').get()
                def p = tasks.named('junitPlatformTest').get()
                def n = tasks.named('testNGTest').get()
                doLast {
                    println("NAMES test: " + names(t).join(','))
                    println("NAMES junitPlatform: " + names(p).join(','))
                    println("NAMES testNG: " + names(n).join(','))
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES test: ${JUNIT_NAMES}")
        outputContains("NAMES junitPlatform: ${JUNIT_PLATFORM_NAMES}")
        outputContains("NAMES testNG: ${TESTNG_NAMES}")
    }

    static final String JUNIT_NAMES = "file:bootstrapClasspath,file:candidateClassFiles,file:stableClasspath,file:testDefinitionDirs,output:binaryResultsDirectory,output:reports.enabledReports.html.outputLocation,output:reports.enabledReports.junitXml.outputLocation,value:debug,value:debugOptions,value:debugOptions.enabled,value:debugOptions.host,value:debugOptions.port,value:debugOptions.server,value:debugOptions.suspend,value:defaultCharacterEncoding,value:dryRun,value:enableAssertions,value:failOnNoDiscoveredTests,value:filter,value:filter.commandLineIncludePatterns,value:filter.excludePatterns,value:filter.failOnNoMatchingTests,value:filter.includePatterns,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:javaVersion,value:jvmArgs,value:maxHeapSize,value:minHeapSize,value:modularity,value:modularity.inferModulePath,value:options,value:options.excludeCategories,value:options.includeCategories,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required,value:reports.enabledReports.junitXml,value:reports.enabledReports.junitXml.displayName,value:reports.enabledReports.junitXml.includeSystemErrLog,value:reports.enabledReports.junitXml.includeSystemOutLog,value:reports.enabledReports.junitXml.mergeReruns,value:reports.enabledReports.junitXml.name,value:reports.enabledReports.junitXml.outputPerTestCase,value:reports.enabledReports.junitXml.outputType,value:reports.enabledReports.junitXml.required,value:scanForTestClasses,value:systemProperties,value:testFrameworkProperty,value:testFrameworkProperty.options,value:testFrameworkProperty.options.excludeCategories,value:testFrameworkProperty.options.includeCategories,value:testLogging"
    static final String JUNIT_PLATFORM_NAMES = "file:bootstrapClasspath,file:candidateClassFiles,file:stableClasspath,file:testDefinitionDirs,output:binaryResultsDirectory,output:reports.enabledReports.html.outputLocation,output:reports.enabledReports.junitXml.outputLocation,value:debug,value:debugOptions,value:debugOptions.enabled,value:debugOptions.host,value:debugOptions.port,value:debugOptions.server,value:debugOptions.suspend,value:defaultCharacterEncoding,value:dryRun,value:enableAssertions,value:failOnNoDiscoveredTests,value:filter,value:filter.commandLineIncludePatterns,value:filter.excludePatterns,value:filter.failOnNoMatchingTests,value:filter.includePatterns,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:javaVersion,value:jvmArgs,value:maxHeapSize,value:minHeapSize,value:modularity,value:modularity.inferModulePath,value:options,value:options.excludeEngines,value:options.excludeTags,value:options.includeEngines,value:options.includeTags,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required,value:reports.enabledReports.junitXml,value:reports.enabledReports.junitXml.displayName,value:reports.enabledReports.junitXml.includeSystemErrLog,value:reports.enabledReports.junitXml.includeSystemOutLog,value:reports.enabledReports.junitXml.mergeReruns,value:reports.enabledReports.junitXml.name,value:reports.enabledReports.junitXml.outputPerTestCase,value:reports.enabledReports.junitXml.outputType,value:reports.enabledReports.junitXml.required,value:scanForTestClasses,value:systemProperties,value:testFrameworkProperty,value:testFrameworkProperty.options,value:testFrameworkProperty.options.excludeEngines,value:testFrameworkProperty.options.excludeTags,value:testFrameworkProperty.options.includeEngines,value:testFrameworkProperty.options.includeTags,value:testLogging"
    static final String TESTNG_NAMES = "file:bootstrapClasspath,file:candidateClassFiles,file:options.suiteXmlFiles,file:stableClasspath,file:testDefinitionDirs,file:testFrameworkProperty.options.suiteXmlFiles,output:binaryResultsDirectory,output:options.outputDirectory,output:reports.enabledReports.html.outputLocation,output:reports.enabledReports.junitXml.outputLocation,output:testFrameworkProperty.options.outputDirectory,value:debug,value:debugOptions,value:debugOptions.enabled,value:debugOptions.host,value:debugOptions.port,value:debugOptions.server,value:debugOptions.suspend,value:defaultCharacterEncoding,value:dryRun,value:enableAssertions,value:failOnNoDiscoveredTests,value:filter,value:filter.commandLineIncludePatterns,value:filter.excludePatterns,value:filter.failOnNoMatchingTests,value:filter.includePatterns,value:javaLauncher,value:javaLauncher.metadata,value:javaLauncher.metadata.languageVersion,value:javaLauncher.metadata.taskInputs,value:javaLauncher.metadata.taskInputs.implementation,value:javaLauncher.metadata.taskInputs.languageVersion,value:javaLauncher.metadata.taskInputs.vendor,value:javaVersion,value:jvmArgs,value:maxHeapSize,value:minHeapSize,value:modularity,value:modularity.inferModulePath,value:options,value:options.excludeGroups,value:options.includeGroups,value:options.suiteXml,value:reports,value:reports.enabledReports.html,value:reports.enabledReports.html.displayName,value:reports.enabledReports.html.name,value:reports.enabledReports.html.outputType,value:reports.enabledReports.html.required,value:reports.enabledReports.junitXml,value:reports.enabledReports.junitXml.displayName,value:reports.enabledReports.junitXml.includeSystemErrLog,value:reports.enabledReports.junitXml.includeSystemOutLog,value:reports.enabledReports.junitXml.mergeReruns,value:reports.enabledReports.junitXml.name,value:reports.enabledReports.junitXml.outputPerTestCase,value:reports.enabledReports.junitXml.outputType,value:reports.enabledReports.junitXml.required,value:scanForTestClasses,value:systemProperties,value:testFrameworkProperty,value:testFrameworkProperty.options,value:testFrameworkProperty.options.excludeGroups,value:testFrameworkProperty.options.includeGroups,value:testFrameworkProperty.options.suiteXml,value:testLogging"
}
