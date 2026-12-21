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

package org.gradle.api.tasks.testing.v2

import org.gradle.api.internal.tasks.execution.ExecuteTaskBuildOperationType
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.BuildOperationsFixture
import org.gradle.integtests.fixtures.DefaultTestExecutionResult
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class V2TestTaskIntegrationTest extends AbstractIntegrationSpec {

    private static final String V2_IMPORT = "import org.gradle.api.tasks.testing.v2.Test as V2Test"
    // Spike only: the test suite registers its test task with the v2 type instead of the old type
    private static final String REGISTER_V2_TYPE = "-Dorg.gradle.internal.test.register-v2-type=true"

    def setup() {
        settingsFile "rootProject.name = 'test'"
        javaFile "src/test/java/FooTest.java", """
            public class FooTest {
                @org.junit.Test
                public void test() {
                    System.out.println("property a=" + System.getProperty("a") + " env V=" + System.getenv("V"));
                }
            }
        """
    }

    private void testBuild(String script) {
        buildFile """
            $V2_IMPORT
            plugins { id 'java' }
            ${mavenCentralRepository()}
            dependencies { testImplementation "$testJunitCoordinates" }
            def eager = tasks.named('test', Test).get()
            def lazy = tasks.named('test', V2Test).get()
            $script
        """
    }

    // Actions and identity

    def "runs the actions that were added through both types, each with the type it was added to"() {
        testBuild """
            eager.doFirst { println("eager doFirst: " + (it instanceof Test)) }
            lazy.doLast { println("lazy doLast: " + (it instanceof V2Test)) }
            gradle.taskGraph.whenReady { graph -> println("graph holds: " + graph.allTasks.find { it.name == 'test' }.class.name) }
        """
        def operations = new BuildOperationsFixture(executer, testDirectoryProvider)

        when:
        run "test"

        then:
        outputContains "graph holds: org.gradle.api.tasks.testing.Test"
        operations.first(ExecuteTaskBuildOperationType) { it.details.taskPath == ":test" }.details.taskClass == "org.gradle.api.tasks.testing.v2.Test"
        outputContains "eager doFirst: true"
        outputContains "lazy doLast: true"
        new DefaultTestExecutionResult(testDirectory).assertTestClassesExecuted("FooTest")
    }

    def "both objects are equal but not identical"() {
        testBuild """
            println("equal: " + (eager == lazy) + " " + (lazy == eager) + ", identical: " + eager.is(lazy))
        """

        when:
        run "help"

        then:
        outputContains "equal: true true, identical: false"
    }

    // Lookups

    def "untyped lookups return the old type"() {
        testBuild """
            println("accessor: " + (tasks.test instanceof Test))
            println("getByName: " + (tasks.getByName('test') instanceof Test))
            println("named: " + (tasks.named('test').get() instanceof Test))
        """

        when:
        run "help"

        then:
        outputContains "accessor: true"
        outputContains "getByName: true"
        outputContains "named: true"
    }

    def "finds the task by #type, with #expected"() {
        testBuild """
            println("found: " + tasks.withType($type).toList().findAll { it.name == 'test' }.collect { it.name + ' ' + it.class.name.replace('_Decorated', '') })
        """

        when:
        run "help"

        then:
        outputContains "found: [test $expected]"

        where:
        type                                    | expected
        "Test"                                  | "org.gradle.api.tasks.testing.Test"
        "V2Test"                                | "org.gradle.api.tasks.testing.v2.Test"
        "AbstractTestTask"                      | "org.gradle.api.tasks.testing.Test"
        "JavaForkOptions"                       | "org.gradle.api.tasks.testing.Test"
        "org.gradle.api.tasks.util.PatternFilterable" | "org.gradle.api.tasks.testing.Test"
        "VerificationTask"                      | "org.gradle.api.tasks.testing.Test"
        "Reporting"                             | "org.gradle.api.tasks.testing.Test"
    }

    // DSLs

    def "Groovy DSL: configures the old type"() {
        testBuild """
            tasks.test {
                useJUnitPlatform()
                maxParallelForks = 2
                systemProperty("a", "b")
                jvmArgs("-Xmx128m")
                filter { includeTestsMatching("X") }
            }
            tasks.withType(Test).configureEach { forkEvery = 3 }
            $PRINT_LAZY
        """

        when:
        run "help"

        then:
        outputContains LAZY_VALUES
    }

    def "Kotlin DSL: configures the old type"() {
        buildKotlinFile """
            plugins { java }
            tasks.test {
                useJUnitPlatform()
                maxParallelForks = 2
                systemProperty("a", "b")
                jvmArgs("-Xmx128m")
                filter { includeTestsMatching("X") }
            }
            tasks.withType<Test>().configureEach { forkEvery = 3 }
            val lazy = tasks.named("test", org.gradle.api.tasks.testing.v2.Test::class.java).get()
            println("framework: " + lazy.testFramework.get().javaClass.simpleName.removeSuffix("_Decorated"))
            println("maxParallelForks: " + lazy.maxParallelForks.get() + ", forkEvery: " + lazy.forkEvery.get())
            println("systemProperty a: " + lazy.systemProperties.get().get("a"))
            println("maxHeapSize: " + lazy.maxHeapSize.get() + ", jvmArgs: " + lazy.jvmArgs.get())
            println("includePatterns: " + lazy.filter.includePatterns.get())
        """

        when:
        run "help"

        then:
        outputContains LAZY_VALUES
    }

    def "test suites configure the test task"() {
        testBuild """
            testing {
                suites {
                    test {
                        useJUnit()
                        targets.all {
                            testTask.configure {
                                maxParallelForks = 2
                                systemProperty("a", "from suite")
                            }
                        }
                    }
                }
            }
            println("suite task type: " + testing.suites.test.targets.test.testTask.get().class.name.replace('_Decorated', ''))
            println("lazy: " + lazy.maxParallelForks.get() + " " + lazy.systemProperties.get())
        """

        when:
        run "test"

        then:
        outputContains "suite task type: org.gradle.api.tasks.testing.Test"
        outputContains "lazy: 2 [a:from suite]"
        file("build/test-results/test/TEST-FooTest.xml").text.contains("property a=from suite")
    }

    // Subclasses

    def "a subclass of the old type registers, configures and runs"() {
        testBuild """
            abstract class MyTest extends Test {
                @Override
                protected List<String> getNoMatchingTestErrorReasons() { ['custom'] }
            }
            tasks.register('myTest', MyTest) {
                testClassesDirs = sourceSets.test.output.classesDirs
                classpath = sourceSets.test.runtimeClasspath
                systemProperty("a", "from subclass")
                environment("V", "v")
                doFirst { println("action gets: " + it.class.name.replace('_Decorated', '')) }
            }
            def lazyMyTest = tasks.named('myTest', V2Test).get()
            println("v2 view of subclass: " + lazyMyTest.systemProperties.get() + " " + lazyMyTest.environment.get().V)
            gradle.taskGraph.whenReady { graph -> println("graph holds: " + graph.allTasks.find { it.name == 'myTest' }.class.name.replace('_Decorated', '')) }
        """

        when:
        run "myTest"

        then:
        outputContains "v2 view of subclass: [a:from subclass] v"
        outputContains "graph holds: MyTest"
        outputContains "action gets: MyTest"
        file("build/test-results/myTest/TEST-FooTest.xml").text.contains("property a=from subclass env V=v")
    }

    // Shared state

    def "a #kind set through one type is visible through the other"() {
        testBuild script

        when:
        run "help"

        then:
        outputContains expected

        where:
        kind              | script                                                                                                                       | expected
        "scalar"          | "eager.maxParallelForks = 3; lazy.ignoreFailures = true; println('values: ' + lazy.maxParallelForks.get() + ' ' + eager.ignoreFailures)" | "values: 3 true"
        "list"            | "eager.jvmArgs('-Dx=1', '-Xms10m', '-ea', '-XX:+UseG1GC'); lazy.jvmArgs.add('-Dfoo'); println('values: ' + lazy.jvmArgs.get() + ' ' + lazy.systemProperties.get() + ' ' + lazy.minHeapSize.get() + ' ' + eager.jvmArgs)" | "values: [-XX:+UseG1GC, -Dfoo] [x:1] 10m [-XX:+UseG1GC, -Dfoo]"
        "map"             | "eager.systemProperties['a'] = 1; eager.systemProperties.put('b', 2); lazy.systemProperties.put('c', 3); eager.systemProperties.remove('b'); println('values: ' + lazy.systemProperties.get() + ' ' + eager.systemProperties)" | "values: [a:1, c:3] [a:1, c:3]"
        "environment"     | "eager.environment.put('V', 'v'); eager.environment('W', 'w'); eager.environment.remove('PATH'); def env = lazy.environment.get(); println('values: ' + env.V + ' ' + env.W + ' ' + env.containsKey('PATH') + ' ' + (env.size() > 2))" | "values: v w false true"
        "file collection" | "eager.classpath = files('a.jar'); println('values: ' + lazy.classpath.files*.name + ' ' + eager.classpath.files*.name)"        | "values: [a.jar] [a.jar]"
        "nested filter"   | "eager.filter.includeTestsMatching('A'); lazy.filter.excludePatterns.add('B'); eager.filter.failOnNoMatchingTests = false; println('values: ' + lazy.filter.includePatterns.get() + ' ' + eager.filter.excludePatterns + ' ' + lazy.filter.failOnNoMatchingTests.get())" | "values: [A] [B] false"
        "working dir"     | "eager.workingDir('sub'); println('values: ' + lazy.workingDirectory.get().asFile.name + ' ' + eager.workingDir.name)"  | "values: sub sub"
        "executable"      | "eager.executable(new File('/some/java')); println('values: ' + lazy.executable.get() + ' ' + eager.executable)"          | "values: /some/java /some/java"
        "patterns"        | "eager.include('**/*Foo*'); lazy.excludes.add('**/Bar*'); println('values: ' + lazy.includes.get() + ' ' + eager.excludes)" | "values: [**/*Foo*] [**/Bar*]"
        "debug"           | "eager.debug = true; println('values: ' + lazy.debugOptions.enabled.get() + ' ' + eager.maxParallelForks)"                  | "values: true 1"
    }

    def "allJvmArgs and copyTo of the old type see the values set through the v2 type"() {
        testBuild """
            lazy.systemProperties.put('a', 'b')
            lazy.maxHeapSize = '64m'
            lazy.jvmArgs.add('-XX:+UseG1GC')
            lazy.jvmArgumentProviders.add({ ['-Dfrom.provider=1'] } as CommandLineArgumentProvider)
            println("allJvmArgs: " + eager.allJvmArgs.findAll { !it.startsWith('-Dfile.encoding') && !it.startsWith('-Duser.') })
            def target = project.services.get(org.gradle.process.internal.JavaForkOptionsFactory).newJavaForkOptions()
            eager.copyTo(target)
            println("copy: " + target.systemProperties + " " + target.maxHeapSize + " " + target.jvmArgs)
        """

        when:
        run "help"

        then:
        outputContains "allJvmArgs: [-Da=b, -Dfrom.provider=1, -XX:+UseG1GC, -Xmx64m, -ea]"
        outputContains "copy: [a:b, from.provider:1] 64m [-XX:+UseG1GC]"
    }

    def "setAllJvmArgs of the old type resets the v2 properties"() {
        testBuild """
            lazy.systemProperties.put('old', 'x')
            lazy.minHeapSize = '1m'
            eager.setAllJvmArgs(['-Dnew=y', '-Xmx2m', '-XX:+UseG1GC'])
            println("values: " + lazy.systemProperties.get() + " " + lazy.minHeapSize.getOrNull() + " " + lazy.maxHeapSize.get() + " " + lazy.jvmArgs.get() + " " + lazy.enableAssertions.get())
        """

        when:
        executer.expectDocumentedDeprecationWarning("The DefaultJavaForkOptions.setAllJvmArgs method has been deprecated. This is scheduled to be removed in Gradle 10. Use `jvmArgs()`, `setJvmArgs()`, or `getJvmArgumentProviders()` instead to set JVM arguments. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#set-all-jvm-args")
        run "help"

        then:
        outputContains "values: [new:y] null 2m [-XX:+UseG1GC] false"
    }

    def "system properties and environment set through both types reach the test process"() {
        testBuild """
            lazy.systemProperties.put('a', 'from lazy')
            eager.environment.put('V', 'from eager')
        """

        when:
        run "test"

        then:
        file("build/test-results/test/TEST-FooTest.xml").text.contains("property a=from lazy env V=from eager")
    }

    def "a put on the v2 environment replaces the inherited environment, a put on the old environment keeps it"() {
        testBuild """
            lazy.environment.put('V', 'v')
            println("after v2 put: " + lazy.environment.get().keySet())
            lazy.environment.unset()
            eager.environment.put('V', 'v')
            println("after old put: " + lazy.environment.get().containsKey('PATH'))
        """

        when:
        run "help"

        then:
        outputContains "after v2 put: [V]"
        outputContains "after old put: true"
    }

    def "a provider on the v2 side stays lazy when the old side is used"() {
        testBuild """
            lazy.systemProperties.put('p', provider { println('evaluated p'); 'v' })
            lazy.jvmArgs.add(provider { println('evaluated jvmArg'); '-XX:+UseG1GC' })
            eager.systemProperties['a'] = 1
            eager.jvmArgs('-XX:+UseSerialGC')
            println('configured')
        """

        when:
        run "help"

        then:
        outputContains "configured"
        outputDoesNotContain "evaluated"
    }

    def "a convention mapping of the old type becomes a convention of the v2 property"() {
        testBuild """
            eager.conventionMapping.map('maxHeapSize') { '99m' }
            eager.conventionMapping.map('classpath') { files('mapped.jar') }
            println("values: " + lazy.maxHeapSize.get() + " " + lazy.classpath.files*.name + " " + eager.maxHeapSize)
        """

        when:
        run "help"

        then:
        outputContains "values: 99m [mapped.jar] 99m"
    }

    def "listeners added through the old type are used by the v2 task"() {
        testBuild """
            class PrintingListener implements TestListener {
                void beforeSuite(TestDescriptor suite) {}
                void afterSuite(TestDescriptor suite, TestResult result) {}
                void beforeTest(TestDescriptor test) {}
                void afterTest(TestDescriptor test, TestResult result) { println("listener: " + test.name + " " + result.resultType) }
            }
            eager.addTestListener(new PrintingListener())
        """

        when:
        run "test"

        then:
        outputContains "listener: test SUCCESS"
    }

    // Execution

    def "has the same input and output properties as a task of the old type"() {
        def operations = new BuildOperationsFixture(executer, testDirectoryProvider)
        testBuild """
            abstract class OldTest extends Test {}
            tasks.register('oldTest', OldTest) {
                testClassesDirs = sourceSets.test.output.classesDirs
                classpath = sourceSets.test.runtimeClasspath
            }
        """

        when:
        run "test", "oldTest"

        then:
        def v2 = operations.only("Snapshot task inputs for :test").result
        def old = operations.only("Snapshot task inputs for :oldTest").result
        def v2Values = (v2.inputValueHashes.keySet() as List).sort()
        def oldValues = (old.inputValueHashes.keySet() as List).sort()
        println("only v2 values: " + (v2Values - oldValues) + ", only old values: " + (oldValues - v2Values))
        def v2Files = (v2.inputFileProperties.keySet() as List).sort()
        def oldFiles = (old.inputFileProperties.keySet() as List).sort()
        println("only v2 files: " + (v2Files - oldFiles) + ", only old files: " + (oldFiles - v2Files))
        v2Values - oldValues == ONLY_V2_VALUES
        oldValues - v2Values == ONLY_OLD_VALUES
        v2Files == oldFiles
        v2.outputPropertyNames.sort() == old.outputPropertyNames.sort()
    }

    // v2 follows the shape of the lazy Test of the Provider API migration, which renames testFrameworkProperty
    private static final List<String> ONLY_V2_VALUES = ['testFramework', 'testFramework.options', 'testFramework.options.excludeCategories', 'testFramework.options.includeCategories']
    private static final List<String> ONLY_OLD_VALUES = ['testFrameworkProperty', 'testFrameworkProperty.options', 'testFrameworkProperty.options.excludeCategories', 'testFrameworkProperty.options.includeCategories']

    def "the build operation of the test task reports the v2 class"() {
        def operations = new BuildOperationsFixture(executer, testDirectoryProvider)
        testBuild ""

        when:
        run "test"

        then:
        operations.first(ExecuteTaskBuildOperationType) { it.details.taskPath == ":test" }.details.taskClass == "org.gradle.api.tasks.testing.v2.Test"
    }

    def "runs from the configuration cache with values set through both types"() {
        testBuild """
            lazy.systemProperties.put('a', 'cc')
            eager.environment('V', 'cc')
            class PrintingListener implements TestListener {
                void beforeSuite(TestDescriptor suite) {}
                void afterSuite(TestDescriptor suite, TestResult result) {}
                void beforeTest(TestDescriptor test) {}
                void afterTest(TestDescriptor test, TestResult result) { println("listener: " + result.resultType) }
            }
            eager.addTestListener(new PrintingListener())
        """

        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        run "test", "--configuration-cache"
        file("build/test-results").deleteDir()
        run "test", "--configuration-cache"

        then:
        configurationCache.assertStateLoaded()
        outputContains "listener: SUCCESS"
        file("build/test-results/test/TEST-FooTest.xml").text.contains("property a=cc env V=cc")
    }

    def "--tests filters a v2 task"() {
        javaFile "src/test/java/BarTest.java", """
            public class BarTest {
                @org.junit.Test
                public void test() {}
            }
        """
        testBuild ""

        when:
        run "test", "--tests", "BarTest"

        then:
        new DefaultTestExecutionResult(testDirectory).assertTestClassesExecuted("BarTest")
    }

    def "JaCoCo instruments the v2 task through the old type"() {
        testBuild """
            apply plugin: 'jacoco'
        """

        when:
        run "test"

        then:
        file("build/jacoco/test.exec").assertExists()
    }

    // v2 registration

    def "with v2 registration, the suite's test task runs and getTestTask returns the old type"() {
        testBuild """
            println("suite task type: " + testing.suites.test.targets.test.testTask.get().class.name.replace('_Decorated', ''))
            println("accessor: " + tasks.test.class.name.replace('_Decorated', ''))
        """

        when:
        run "test", REGISTER_V2_TYPE

        then:
        outputContains "suite task type: org.gradle.api.tasks.testing.Test"
        outputContains "accessor: org.gradle.api.tasks.testing.v2.Test"
        new DefaultTestExecutionResult(testDirectory).assertTestClassesExecuted("FooTest")
    }

    def "with v2 registration, a closure given to testTask.configure of a suite delegates to the task"() {
        testBuild """
            testing.suites.test.targets.all {
                testTask.configure {
                    maxParallelForks = 2
                    systemProperty("a", "from suite")
                }
            }
            println("lazy: " + lazy.maxParallelForks.get() + " " + lazy.systemProperties.get())
        """

        when:
        run "help", REGISTER_V2_TYPE

        then:
        outputContains "lazy: 2 [a:from suite]"
    }

    def "Groovy DSL: with v2 registration, #script fails"() {
        testBuild """
            tasks.test { $script }
        """

        when:
        fails "help", REGISTER_V2_TYPE

        then:
        failure.assertHasCause(cause)

        where:
        script                               | cause
        "systemProperty('a', 'b')"           | "Could not find method systemProperty() for arguments [a, b] on task ':test' of type org.gradle.api.tasks.testing.v2.Test."
        "jvmArgs('-Xmx1g')"                  | "Could not find method jvmArgs() for arguments [-Xmx1g] on task ':test' of type org.gradle.api.tasks.testing.v2.Test."
        "workingDir('sub')"                  | "Could not find method workingDir() for arguments [sub] on task ':test' of type org.gradle.api.tasks.testing.v2.Test."
    }

    def "Groovy DSL: with v2 registration, #script works"() {
        testBuild """
            tasks.test { $script }
            println("values: " + lazy.maxParallelForks.get() + " " + lazy.ignoreFailures.get())
        """

        when:
        run "help", REGISTER_V2_TYPE

        then:
        outputContains "values: 2 true"

        where:
        script << [
            "maxParallelForks = 2; ignoreFailures = true",
            "maxParallelForks.set(2); ignoreFailures.set(true)",
        ]
    }

    def "Kotlin DSL: with v2 registration, the old style does not compile"() {
        buildKotlinFile """
            plugins { java }
            tasks.test {
                maxParallelForks = 2
                systemProperty("a", "b")
            }
        """

        when:
        fails "help", REGISTER_V2_TYPE

        then:
        failure.assertHasErrorOutput("Unresolved reference 'systemProperty'")
    }

    def "with v2 registration, instanceof Test of an untyped lookup is false"() {
        testBuild """
            println("instanceof: " + (tasks.test instanceof Test) + " " + (tasks.getByName('test') instanceof AbstractTestTask))
        """

        when:
        run "help", REGISTER_V2_TYPE

        then:
        outputContains "instanceof: false false"
    }

    private static final String PRINT_LAZY = """
        println("framework: " + lazy.testFramework.get().class.simpleName.replace('_Decorated', ''))
        println("maxParallelForks: " + lazy.maxParallelForks.get() + ", forkEvery: " + lazy.forkEvery.get())
        println("systemProperty a: " + lazy.systemProperties.get().get("a"))
        println("maxHeapSize: " + lazy.maxHeapSize.get() + ", jvmArgs: " + lazy.jvmArgs.get())
        println("includePatterns: " + lazy.filter.includePatterns.get())
    """

    private static final String LAZY_VALUES = """framework: JUnitPlatformTestFramework
maxParallelForks: 2, forkEvery: 3
systemProperty a: b
maxHeapSize: 128m, jvmArgs: []
includePatterns: [X]"""
}
