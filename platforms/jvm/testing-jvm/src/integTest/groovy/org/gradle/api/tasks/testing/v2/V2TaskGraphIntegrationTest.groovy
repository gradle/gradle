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
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

/**
 * The task graph and the task listeners give out a task in the type it was registered with, while the v2 task runs.
 */
class V2TaskGraphIntegrationTest extends AbstractIntegrationSpec {

    private static final Map<String, String> REGISTER_V2_TYPE = [
        compileJava: "-Dorg.gradle.internal.java.compile.register-v2-type=true",
        test: "-Dorg.gradle.internal.test.register-v2-type=true"
    ]
    private static final Map<String, List<String>> TYPES = [
        compileJava: ["JavaCompile", "org.gradle.api.tasks.compile.v2.JavaCompile"],
        test: ["Test", "org.gradle.api.tasks.testing.v2.Test"]
    ]

    def operations = new BuildOperationsFixture(executer, testDirectoryProvider)

    def setup() {
        settingsFile "rootProject.name = 'test'"
        javaFile "src/main/java/Foo.java", "public class Foo {}"
        javaFile "src/test/java/FooTest.java", """
            public class FooTest {
                @org.junit.Test
                public void test() {}
            }
        """
    }

    private String taskName(String builtIn, String registration) {
        registration == "subclass" ? "custom" : builtIn
    }

    private List<String> args(String builtIn, String registration) {
        registration == "v2" ? [REGISTER_V2_TYPE[builtIn]] : []
    }

    private void taskBuild(String builtIn, String registration, String script) {
        def (oldType, v2Type) = TYPES[builtIn]
        def name = taskName(builtIn, registration)
        def subclass = registration != "subclass" ? "" : builtIn == "compileJava" ? """
            abstract class MyJavaCompile extends JavaCompile {}
            tasks.register('custom', MyJavaCompile) {
                source = sourceSets.main.java
                classpath = files()
                destinationDirectory = layout.buildDirectory.dir('custom')
            }
        """ : """
            abstract class MyTest extends Test {}
            tasks.register('custom', MyTest) {
                testClassesDirs = sourceSets.test.output.classesDirs
                classpath = sourceSets.test.runtimeClasspath
            }
        """
        buildFile """
            plugins { id 'java' }
            ${mavenCentralRepository()}
            dependencies { testImplementation "$testJunitCoordinates" }
            $subclass
            tasks.register('after') { dependsOn '$name' }
            def name = '$name'
            def oldType = $oldType
            def v2Type = $v2Type
            def typeOf = { it == null ? 'null' : it.getClass().name.replace('_Decorated', '') }
            $script
        """
    }

    def "the task graph gives out #builtIn registered as #registration in the registered type"() {
        taskBuild(builtIn, registration, """
            gradle.taskGraph.whenReady { graph ->
                def registered = tasks.getByName(name)
                def fromAllTasks = graph.allTasks.find { it.name == name }
                println("allTasks: " + typeOf(fromAllTasks) + " " + fromAllTasks.is(registered) + " " + graph.allTasks.find { it.name == name }.is(fromAllTasks))
                println("findTask: " + typeOf(graph.findTask(':' + name)) + " " + graph.findTask(':' + name).is(registered))
                println("hasTask: " + graph.hasTask(tasks.named(name, oldType).get()) + " " + graph.hasTask(tasks.named(name, v2Type).get()) + " " + graph.hasTask(':' + name))
                def dependency = graph.getDependencies(tasks.after).find { it.name == name }
                println("getDependencies: " + typeOf(dependency) + " " + dependency.is(registered))
            }
        """)

        when:
        run(["after"] + args(builtIn, registration))

        then:
        outputContains "allTasks: $expectedType true true"
        outputContains "findTask: $expectedType true"
        outputContains "hasTask: true true true"
        outputContains "getDependencies: $expectedType true"
        operations.first(ExecuteTaskBuildOperationType) { it.details.taskPath == ":${taskName(builtIn, registration)}" }.details.taskClass == runningType

        where:
        builtIn       | registration | expectedType                                  | runningType
        "compileJava" | "old"        | "org.gradle.api.tasks.compile.JavaCompile"    | "org.gradle.api.tasks.compile.v2.JavaCompile"
        "compileJava" | "v2"         | "org.gradle.api.tasks.compile.v2.JavaCompile" | "org.gradle.api.tasks.compile.v2.JavaCompile"
        "compileJava" | "subclass"   | "MyJavaCompile"                               | "MyJavaCompile"
        "test"        | "old"        | "org.gradle.api.tasks.testing.Test"           | "org.gradle.api.tasks.testing.v2.Test"
        "test"        | "v2"         | "org.gradle.api.tasks.testing.v2.Test"        | "org.gradle.api.tasks.testing.v2.Test"
        "test"        | "subclass"   | "MyTest"                                      | "MyTest"
    }

    @Requires(TestExecutionPreconditions.NotConfigCached)
    def "task listeners receive #builtIn registered as #registration in the registered type"() {
        taskBuild(builtIn, registration, """
            def registered = tasks.getByName(name)
            def report = { String kind, task -> if (task.name == name) println(kind + ": " + typeOf(task) + " " + task.is(registered)) }
            gradle.taskGraph.beforeTask { report('beforeTask', it) }
            gradle.taskGraph.afterTask { report('afterTask', it) }
            gradle.addListener([beforeExecute: { report('beforeExecute', it) }, afterExecute: { t, s -> report('afterExecute', t) }] as TaskExecutionListener)
            gradle.addListener([beforeActions: { report('beforeActions', it) }, afterActions: { report('afterActions', it) }] as TaskActionListener)
        """)

        when:
        executer.noDeprecationChecks()
        run(["after"] + args(builtIn, registration))

        then:
        ["beforeTask", "afterTask", "beforeExecute", "afterExecute", "beforeActions", "afterActions"].each {
            outputContains("$it: $expectedType true")
        }

        where:
        builtIn       | registration | expectedType
        "compileJava" | "old"        | "org.gradle.api.tasks.compile.JavaCompile"
        "compileJava" | "v2"         | "org.gradle.api.tasks.compile.v2.JavaCompile"
        "compileJava" | "subclass"   | "MyJavaCompile"
        "test"        | "old"        | "org.gradle.api.tasks.testing.Test"
        "test"        | "v2"         | "org.gradle.api.tasks.testing.v2.Test"
        "test"        | "subclass"   | "MyTest"
    }

    def "the task graph gives out #builtIn registered as #registration in the registered type when the configuration cache stores, and the v2 task runs on a hit"() {
        taskBuild(builtIn, registration, """
            gradle.taskGraph.whenReady { graph -> println("whenReady: " + typeOf(graph.findTask(':' + name)) + " " + graph.findTask(':' + name).is(tasks.getByName(name))) }
        """)
        def configurationCache = new ConfigurationCacheFixture(this)

        when:
        run(["after", "--configuration-cache"] + args(builtIn, registration))

        then:
        configurationCache.assertStateStored()
        outputContains "whenReady: $expectedType true"

        when:
        run(["after", "--configuration-cache", "--rerun-tasks"] + args(builtIn, registration))

        then:
        configurationCache.assertStateLoaded()
        outputDoesNotContain "whenReady"
        operations.first(ExecuteTaskBuildOperationType) { it.details.taskPath == ":${taskName(builtIn, registration)}" }.details.taskClass == runningType

        where:
        builtIn       | registration | expectedType                                  | runningType
        "compileJava" | "old"        | "org.gradle.api.tasks.compile.JavaCompile"    | "org.gradle.api.tasks.compile.v2.JavaCompile"
        "compileJava" | "v2"         | "org.gradle.api.tasks.compile.v2.JavaCompile" | "org.gradle.api.tasks.compile.v2.JavaCompile"
        "test"        | "old"        | "org.gradle.api.tasks.testing.Test"           | "org.gradle.api.tasks.testing.v2.Test"
        "test"        | "v2"         | "org.gradle.api.tasks.testing.v2.Test"        | "org.gradle.api.tasks.testing.v2.Test"
    }

    @Requires(TestExecutionPreconditions.NotConfigCached)
    def "a listener on the configuration cache store build receives #builtIn registered as #registration in the registered type"() {
        taskBuild(builtIn, registration, """
            gradle.taskGraph.beforeTask { if (it.name == name) println("beforeTask: " + typeOf(it)) }
            gradle.addListener([beforeExecute: { if (it.name == name) println("beforeExecute: " + typeOf(it)) }, afterExecute: { t, s -> }] as TaskExecutionListener)
            gradle.addListener([beforeActions: { if (it.name == name) println("beforeActions: " + typeOf(it)) }, afterActions: {}] as TaskActionListener)
        """)

        when:
        executer.noDeprecationChecks()
        run(["after", "--configuration-cache", "--configuration-cache-problems=warn"] + args(builtIn, registration))

        then:
        // The listeners of the task graph are not kept for the tasks that run from the configuration cache
        outputDoesNotContain "beforeTask:"
        outputContains "beforeExecute: $expectedType"
        outputContains "beforeActions: $expectedType"

        where:
        builtIn       | registration | expectedType
        "compileJava" | "old"        | "org.gradle.api.tasks.compile.JavaCompile"
        "compileJava" | "v2"         | "org.gradle.api.tasks.compile.v2.JavaCompile"
        "compileJava" | "subclass"   | "MyJavaCompile"
        "test"        | "old"        | "org.gradle.api.tasks.testing.Test"
        "test"        | "v2"         | "org.gradle.api.tasks.testing.v2.Test"
        "test"        | "subclass"   | "MyTest"
    }
}
