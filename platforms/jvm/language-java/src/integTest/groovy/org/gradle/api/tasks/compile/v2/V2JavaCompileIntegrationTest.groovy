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

package org.gradle.api.tasks.compile.v2

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.BuildOperationsFixture
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

class V2JavaCompileIntegrationTest extends AbstractIntegrationSpec {

    private static final String V2_IMPORT = "import org.gradle.api.tasks.compile.v2.JavaCompile as V2JavaCompile"
    // Spike only: JavaBasePlugin registers compileJava with the v2 type instead of the old type
    private static final String REGISTER_V2_TYPE = "-Dorg.gradle.internal.java.compile.register-v2-type=true"

    def setup() {
        settingsFile "rootProject.name = 'test'"
        javaFile "src/main/java/Foo.java", "public class Foo {}"
    }

    private void javaBuild(String script) {
        buildFile """
            $V2_IMPORT
            plugins { id 'java' }
            def eager = tasks.named('compileJava', JavaCompile).get()
            def lazy = tasks.named('compileJava', V2JavaCompile).get()
            $script
        """
    }

    // A. Task identity

    def "runs the actions that were added through both types, each with the type it was added to"() {
        javaBuild """
            eager.doFirst { println("eager doFirst: " + (it instanceof JavaCompile)) }
            eager.doLast { println("eager doLast: " + (it instanceof JavaCompile) + " " + sourceCompatibility.class.simpleName) }
            lazy.doFirst { println("lazy doFirst: " + (it instanceof V2JavaCompile)) }
            lazy.doLast { println("lazy doLast: " + (it instanceof V2JavaCompile)) }
            class PrintTaskType implements Action<Task> {
                void execute(Task task) { println("eager action: " + (task instanceof JavaCompile)) }
            }
            eager.doLast(new PrintTaskType())
        """

        when:
        run "compileJava"

        then:
        outputContains """lazy doFirst: true
eager doFirst: true
eager doLast: true String
lazy doLast: true
eager action: true"""
    }

    def "resolves the old type to the same task in #relation"() {
        javaBuild """
            tasks.register('other') { doLast { } }
            $script
        """

        when:
        run(*requested)

        then:
        result.assertTaskOrder(*order)

        where:
        relation                 | script                                             | requested                | order
        "dependsOn(eager)"       | "tasks.other.dependsOn(eager)"                     | ["other"]                | [":compileJava", ":other"]
        "mustRunAfter(eager)"    | "tasks.other.mustRunAfter(eager)"                  | ["other", "compileJava"] | [":compileJava", ":other"]
        "finalizedBy(eager)"     | "tasks.other.finalizedBy(eager)"                   | ["other"]                | [":other", ":compileJava"]
        "eager.dependsOn()"      | "eager.dependsOn(tasks.other)"                     | ["compileJava"]          | [":other", ":compileJava"]
        "eager.mustRunAfter()"   | "eager.mustRunAfter(tasks.other)"                  | ["compileJava", "other"] | [":other", ":compileJava"]
        "eager.finalizedBy()"    | "eager.finalizedBy(tasks.other)"                   | ["compileJava"]          | [":compileJava", ":other"]
        "an input of the output" | "tasks.other.inputs.files(eager.destinationDirectory)" | ["other"]            | [":compileJava", ":other"]
        "inputs.files(eager)"    | "tasks.other.inputs.files(eager)"                  | ["other"]                | [":compileJava", ":other"]
        "a provider"             | "tasks.other.dependsOn(tasks.named('compileJava', JavaCompile))" | ["other"]  | [":compileJava", ":other"]
    }

    def "skips the task when #condition is set through the old type"() {
        javaBuild script

        when:
        run "compileJava"

        then:
        skipped(":compileJava")

        where:
        condition      | script
        "enabled"      | "eager.enabled = false"
        "onlyIf"       | "eager.onlyIf { println('spec gets old type: ' + (it instanceof JavaCompile)); false }"
        "setOnlyIf"    | "eager.setOnlyIf { !(it instanceof JavaCompile) }"
    }

    def "shares description, group, extensions and extra properties"() {
        javaBuild """
            eager.description = "from eager"
            lazy.group = "from lazy"
            eager.ext.extra = "extra from eager"
            lazy.extensions.add("custom", "extension from lazy")
            println("description: " + lazy.description)
            println("group: " + eager.group)
            println("extra: " + lazy.extra)
            println("extension: " + eager.extensions.getByName("custom"))
            println("inputs: " + eager.inputs.is(lazy.inputs) + ", outputs: " + eager.outputs.is(lazy.outputs))
        """

        when:
        run "help"

        then:
        outputContains """description: from eager
group: from lazy
extra: extra from eager
extension: extension from lazy
inputs: true, outputs: true"""
    }

    def "tracks inputs and outputs that were registered through the old type"() {
        javaBuild """
            eager.inputs.property("extra", providers.gradleProperty("extra"))
            eager.outputs.upToDateWhen { println("up-to-date spec gets: " + (it instanceof V2JavaCompile ? "v2" : "old")); true }
        """

        when:
        run "compileJava", "-Pextra=1"
        run "compileJava", "-Pextra=1"
        then:
        skipped(":compileJava")
        outputContains("up-to-date spec gets: v2")

        when:
        run "compileJava", "-Pextra=2"
        then:
        executedAndNotSkipped(":compileJava")
    }

    def "both objects are equal but not identical"() {
        javaBuild """
            println("equals: " + eager.equals(lazy) + " " + lazy.equals(eager))
            println("==: " + (eager == lazy))
            println("identical: " + eager.is(lazy))
            println("hashCode: " + (eager.hashCode() == lazy.hashCode()))
            def map = new HashMap()
            map.put(eager, "value")
            println("map: " + map.get(lazy))
            def identityMap = new IdentityHashMap()
            identityMap.put(eager, "value")
            println("identity map: " + identityMap.get(lazy))
            println("same adapter: " + eager.is(tasks.withType(JavaCompile).getByName('compileJava')))
            println("size: " + (tasks.withType(JavaCompile) + tasks.withType(V2JavaCompile)).size())
        """

        when:
        run "help"

        then:
        outputContains """equals: true true
==: true
identical: false
hashCode: true
map: value
identity map: null
same adapter: true"""
    }

    def "the task graph gives out the old type when compileJava is registered with the old type"() {
        javaBuild """
            gradle.taskGraph.whenReady { graph ->
                println("hasTask: " + graph.hasTask(eager))
                println("allTasks contains: " + graph.allTasks.contains(eager))
                println("instanceof old: " + graph.allTasks.any { it instanceof JavaCompile })
                println("instanceof v2: " + graph.allTasks.any { it instanceof V2JavaCompile })
                println("findTask instanceof old: " + (graph.findTask(':compileJava') instanceof JavaCompile))
                println("dependencies of classes: " + graph.getDependencies(tasks.classes).collect { it.getClass().name }.sort())
            }
        """

        when:
        run "classes"

        then:
        outputContains """hasTask: true
allTasks contains: true
instanceof old: true
instanceof v2: false
findTask instanceof old: true
dependencies of classes: [org.gradle.api.tasks.compile.JavaCompile_Decorated, org.gradle.language.jvm.tasks.ProcessResources_Decorated]"""
    }

    @Requires(TestExecutionPreconditions.NotConfigCached)
    def "a task execution listener receives the old type"() {
        buildFile """
            plugins { id 'java' }
            gradle.taskGraph.beforeTask { if (it.name == 'compileJava') println("beforeTask instanceof old: " + (it instanceof JavaCompile)) }
            gradle.taskGraph.afterTask { if (it.name == 'compileJava') println("afterTask instanceof old: " + (it instanceof JavaCompile)) }
        """

        when:
        executer.noDeprecationChecks()
        run "compileJava"

        then:
        outputContains("beforeTask instanceof old: true")
        outputContains("afterTask instanceof old: true")
    }

    def "an action added through the untyped accessor receives the old type, also from the configuration cache"() {
        buildFile """
            $V2_IMPORT
            plugins { id 'java' }
            tasks.compileJava.outputs.upToDateWhen { false }
            tasks.compileJava.doLast { println("doLast it: " + (it instanceof JavaCompile) + " " + (it instanceof V2JavaCompile)) }
            tasks.compileJava { doLast { t -> println("nested doLast: " + (t instanceof JavaCompile) + " " + "\$t.sourceCompatibility".length()) } }
            compileJava.doFirst { println("doFirst delegate: " + (delegate instanceof JavaCompile)) }
        """

        when:
        run "compileJava"
        run "compileJava"

        then:
        outputContains("doLast it: true false")
        outputContains("nested doLast: true")
        outputContains("doFirst delegate: true")
    }

    // B. Untyped references

    def "untyped lookups return the old type"() {
        javaBuild """
            println("getByName: " + (tasks.getByName('compileJava') instanceof JavaCompile))
            println("findByName: " + (tasks.findByName('compileJava') instanceof JavaCompile))
            println("property: " + (tasks.compileJava instanceof JavaCompile))
            println("named: " + (tasks.named('compileJava').get() instanceof JavaCompile))
            tasks.all { if (name == 'compileJava') println("all: " + (it instanceof JavaCompile)) }
            println("matching: " + tasks.matching { it instanceof JavaCompile }.names)
            println("withType: " + tasks.withType(JavaCompile).names)
            println("withType v2: " + tasks.withType(V2JavaCompile).names)
            println("named v2: " + (tasks.named('compileJava', V2JavaCompile).get() instanceof V2JavaCompile))
            println("cast: " + (tasks.getByName('compileJava') as JavaCompile).sourceCompatibility)
        """

        when:
        run "help"

        then:
        outputContains """getByName: true
findByName: true
property: true
named: true
all: true
matching: [compileJava, compileTestJava]
withType: [compileJava, compileTestJava]
withType v2: [compileJava, compileTestJava]
named v2: true
cast: """
    }

    def "with v2 registration, untyped lookups return the v2 task and instanceof is silently false"() {
        javaBuild """
            println("getByName: " + (tasks.getByName('compileJava') instanceof JavaCompile))
            println("findByName: " + (tasks.findByName('compileJava') instanceof JavaCompile))
            println("property: " + (tasks.compileJava instanceof JavaCompile))
            tasks.all { if (name == 'compileJava') println("all: " + (it instanceof JavaCompile)) }
            println("matching: " + tasks.matching { it instanceof JavaCompile }.names)
            println("withType: " + tasks.withType(JavaCompile).names)
        """

        when:
        run "help", REGISTER_V2_TYPE

        then:
        outputContains """getByName: false
findByName: false
property: false
all: false
matching: []
withType: [compileJava, compileTestJava]"""
    }

    def "with v2 registration, a cast of an untyped lookup fails"() {
        javaBuild """
            println((tasks.getByName('compileJava') as JavaCompile).sourceCompatibility)
        """

        when:
        fails "help", REGISTER_V2_TYPE

        then:
        failure.assertHasCause("Cannot cast object 'task ':compileJava'' with class 'org.gradle.api.tasks.compile.v2.JavaCompile_Decorated' to class 'org.gradle.api.tasks.compile.JavaCompile'")
    }

    // C. Build scripts

    def "Groovy DSL: #script"() {
        buildFile """
            plugins { id 'java' }
            $script
            def task = tasks.named('compileJava', JavaCompile)
            tasks.register('show') {
                def current = provider { ${value}.toString() }
                doLast { println("value: " + current.get()) }
            }
        """

        when:
        run "show"

        then:
        outputContains("value: $expected")

        where:
        script                                                                              | value                                           | expected
        "tasks.compileJava { sourceCompatibility = '17' }"                                  | "task.get().sourceCompatibility"                | "17"
        "tasks.compileJava { options.encoding = 'UTF-8' }"                                  | "task.get().options.encoding"                   | "UTF-8"
        "tasks.compileJava { options.forkOptions.memoryMaximumSize = '1g' }"                | "task.get().options.forkOptions.memoryMaximumSize" | "1g"
        "tasks.compileJava { options.compilerArgs = ['-parameters'] }"                      | "task.get().options.compilerArgs"               | "[-parameters]"
        "tasks.compileJava { options.compilerArgs.add('-parameters') }"                     | "task.get().options.compilerArgs"               | "[-parameters]"
        "tasks.compileJava { exclude 'a' }"                                                 | "task.get().excludes"                           | "[a]"
        "tasks.compileJava { options.fork = true }"                                         | "task.get().options.fork"                       | "true"
        "tasks.withType(JavaCompile).configureEach { options.compilerArgs.add('-parameters') }" | "task.get().options.compilerArgs"           | "[-parameters]"
        "tasks.withType(JavaCompile) { options.encoding = 'UTF-8' }"                        | "task.get().options.encoding"                   | "UTF-8"
        "tasks.named('compileJava', JavaCompile) { sourceCompatibility = '17' }"            | "task.get().sourceCompatibility"                | "17"
        "tasks.compileJava { setSourceCompatibility('17') }"                                | "task.get().sourceCompatibility"                | "17"
        "tasks.compileJava { source = source.filter { true } }"                             | "task.get().source.files*.name"                 | "[Foo.java]"
        "tasks.named('compileJava', JavaCompile) { source = source.matching { include '*.java' } }" | "task.get().source.files*.name"         | "[Foo.java]"
        "tasks.named('compileJava', JavaCompile) { source 'other' }"                        | "task.get().source.files*.name"                 | "[Foo.java]"
        "compileJava.options.encoding = 'UTF-8'"                                            | "task.get().options.encoding"                   | "UTF-8"
    }

    def "Groovy DSL: the untyped accessor works: #script"() {
        file("other/Bar.java") << "public class Bar {}"
        buildFile """
            plugins { id 'java' }
            compileJava { $script }
            tasks.compileJava { $script }
            println("configured")
        """

        when:
        run "compileJava"

        then:
        outputContains("configured")

        where:
        script << [
            "sourceCompatibility = JavaVersion.VERSION_17",
            "options.compilerArgs += ['-parameters']",
            "options.compilerArgs << '-parameters'",
            "classpath += files('lib')",
            "source('other')",
            "options.isFork()",
        ]
    }

    def "Groovy DSL: with v2 registration, works with the old type and fails with the untyped accessor: #script"() {
        buildFile """
            plugins { id 'java' }
            tasks.named('compileJava', JavaCompile) { $script }
            println("configured the old type")
            compileJava { $script }
        """

        when:
        fails "help", REGISTER_V2_TYPE

        then:
        outputContains("configured the old type")
        failure.assertThatCause(org.hamcrest.CoreMatchers.containsString(error))

        where:
        script                                         | error
        "sourceCompatibility = JavaVersion.VERSION_17" | "Cannot set the value of task ':compileJava' property 'sourceCompatibility' of type java.lang.String using an instance of type org.gradle.api.JavaVersion."
        "options.compilerArgs += ['-parameters']"      | "DefaultListProperty.plus() is applicable"
        "options.compilerArgs << '-parameters'"        | "DefaultListProperty.leftShift() is applicable"
        "classpath += files('lib')"                    | "Self-referencing ConfigurableFileCollections are not supported."
        "source('other')"                              | "Could not find method source()"
        "options.isFork()"                             | "Could not find method isFork()"
    }

    def "Groovy DSL: comparing a value gives #result for #lookup #registration"() {
        buildFile """
            plugins { id 'java' }
            java.sourceCompatibility = '17'
            println("result: " + (${lookup}.sourceCompatibility == '17'))
        """

        when:
        run(["help"] + args)

        then:
        outputContains("result: $result")

        where:
        lookup                                          | args               | result
        "tasks.named('compileJava', JavaCompile).get()" | []                 | true
        "compileJava"                                   | []                 | true
        "tasks.named('compileJava', JavaCompile).get()" | [REGISTER_V2_TYPE] | true
        "compileJava"                                   | [REGISTER_V2_TYPE] | false
        registration = args ? "with v2 registration" : "by default"
    }

    def "Groovy DSL: a boolean of the untyped accessor works in a condition"() {
        buildFile """
            plugins { id 'java' }
            println("default: " + (compileJava.options.fork ? "fork" : "no fork"))
            compileJava.options.fork = true
            println("changed: " + (compileJava.options.fork ? "fork" : "no fork"))
        """

        when:
        run "help"

        then:
        outputContains("default: no fork")
        outputContains("changed: fork")
    }

    def "Groovy DSL: with v2 registration, a boolean of the untyped accessor works in a condition with a deprecation warning"() {
        buildFile """
            plugins { id 'java' }
            println("default: " + (compileJava.options.fork ? "fork" : "no fork"))
            compileJava.options.fork = true
            println("changed: " + (compileJava.options.fork ? "fork" : "no fork"))
        """

        when:
        executer.noDeprecationChecks()
        run "help", REGISTER_V2_TYPE

        then:
        outputContains("default: no fork")
        outputContains("changed: fork")
        outputContains("Using a `Property` where a `boolean` is expected should be avoided.")
    }

    def "Groovy DSL: reading through #lookup #registration returns a #type"() {
        buildFile """
            plugins { id 'java' }
            java.sourceCompatibility = '17'
            println("type: " + (${lookup}.sourceCompatibility instanceof Property ? "Property" : "String"))
        """

        when:
        run(["help"] + args)

        then:
        outputContains("type: $type")

        where:
        lookup                                          | args               | type
        "tasks.compileJava"                             | []                 | "String"
        "compileJava"                                   | []                 | "String"
        "tasks.named('compileJava', JavaCompile).get()" | []                 | "String"
        "tasks.compileJava"                             | [REGISTER_V2_TYPE] | "Property"
        "compileJava"                                   | [REGISTER_V2_TYPE] | "Property"
        "tasks.named('compileJava', JavaCompile).get()" | [REGISTER_V2_TYPE] | "String"
        registration = args ? "with v2 registration" : "by default"
    }

    def "Kotlin DSL: #script"() {
        buildKotlinFile """
            plugins { java }
            $script
            val task = tasks.named<JavaCompile>("compileJava")
            println("value: " + $value)
        """

        when:
        executer.noDeprecationChecks()
        run "help"

        then:
        outputContains("value: $expected")

        where:
        script                                                                                  | value                                                  | expected
        'tasks.compileJava { sourceCompatibility = "17" }'                                      | "task.get().sourceCompatibility"                       | "17"
        'tasks.compileJava { options.encoding = "UTF-8" }'                                      | "task.get().options.encoding"                          | "UTF-8"
        'tasks.compileJava { options.forkOptions.memoryMaximumSize = "1g" }'                    | "task.get().options.forkOptions.memoryMaximumSize"     | "1g"
        'tasks.compileJava { options.compilerArgs.add("-parameters") }'                         | "task.get().options.compilerArgs"                      | "[-parameters]"
        'tasks.withType<JavaCompile>().configureEach { options.compilerArgs.add("-parameters") }' | "task.get().options.compilerArgs"                    | "[-parameters]"
        'tasks.withType<JavaCompile> { options.encoding = "UTF-8" }'                            | "task.get().options.encoding"                          | "UTF-8"
        'tasks.named<JavaCompile>("compileJava") { sourceCompatibility = "17" }'                | "task.get().sourceCompatibility"                       | "17"
        'tasks.named<JavaCompile>("compileJava") { options.isFork = true }'                     | "task.get().options.isFork"                            | "true"
        'tasks.getByName<JavaCompile>("compileJava") { options.encoding = "UTF-8" }'            | "task.get().options.encoding"                          | "UTF-8"
        'tasks { compileJava { options.encoding = "UTF-8" } }'                                  | "task.get().options.encoding"                          | "UTF-8"
        'val compileJava by tasks.getting(JavaCompile::class) { sourceCompatibility = "17" }'   | "task.get().sourceCompatibility"                       | "17"
        'tasks.named<org.gradle.api.tasks.compile.v2.JavaCompile>("compileJava") { sourceCompatibility.set("17") }' | "task.get().sourceCompatibility"       | "17"
    }

    def "Kotlin DSL: the accessor has the old type: #script"() {
        buildKotlinFile """
            plugins { java }
            $script
        """

        when:
        run "help"

        then:
        noExceptionThrown()

        where:
        script << [
            'val v: String = tasks.compileJava.get().sourceCompatibility',
            'tasks.compileJava { options.isFork = true }',
            'tasks.compileJava { options.compilerArgs = mutableListOf("-a") }',
            'tasks.compileJava { setSource("src/other") }',
            'fun configure(task: TaskProvider<JavaCompile>) {}; configure(tasks.compileJava)',
        ]
    }

    def "Kotlin DSL: the old-type accessor does not compile a script written against v2: #script"() {
        buildKotlinFile """
            plugins { java }
            $script
        """

        when:
        fails "help"

        then:
        failure.assertHasDescription("Script compilation error")

        where:
        script << [
            'tasks.compileJava { sourceCompatibility.set("17") }',
            'tasks.compileJava { options.encoding.set("UTF-8") }',
        ]
    }

    def "Kotlin DSL: with v2 registration, does not compile: #script"() {
        buildKotlinFile """
            plugins { java }
            $script
        """

        when:
        fails "help", REGISTER_V2_TYPE

        then:
        failure.assertHasDescription("Script compilation error")
        failure.assertThatDescription(org.hamcrest.CoreMatchers.containsString(error))

        where:
        script                                                              | error
        'val v: String = tasks.compileJava.get().sourceCompatibility'       | "Property<String"
        'tasks.compileJava { options.isFork = true }'                       | "isFork"
        'tasks.compileJava { options.compilerArgs = mutableListOf("-a").also { it.add(options.encoding) } }' | "Property<String"
        'tasks.compileJava { setSource("src/other") }'                      | "setSource"
        'fun configure(task: TaskProvider<JavaCompile>) {}; configure(tasks.compileJava)' | "org.gradle.api.tasks.compile.v2.JavaCompile"
    }

    def "Kotlin accessors have the old type"() {
        buildKotlinFile """
            plugins { java }
            val typed: TaskProvider<org.gradle.api.tasks.compile.JavaCompile> = tasks.compileJava
            val typedTest: TaskProvider<org.gradle.api.tasks.compile.JavaCompile> = tasks.compileTestJava
            println("typed: " + typed.name)
        """

        when:
        run "help"

        then:
        outputContains("typed: compileJava")
    }

    def "Kotlin accessors with v2 registration have the v2 type"() {
        buildKotlinFile """
            plugins { java }
            val typed: TaskProvider<org.gradle.api.tasks.compile.v2.JavaCompile> = tasks.compileJava
            println("typed: " + typed.name)
        """

        when:
        run "help", REGISTER_V2_TYPE

        then:
        outputContains("typed: compileJava")
    }

    // D. Default imports

    def "#dsl DSL: an unqualified name resolves to the old type"() {
        file(fileName) << """
            println("task: " + $task)
            println("options: " + $options)
        """

        when:
        run "help"

        then:
        outputContains """task: org.gradle.api.tasks.compile.JavaCompile
options: org.gradle.api.tasks.compile.CompileOptions"""

        where:
        dsl      | fileName           | task                                | options
        "Groovy" | "build.gradle"     | "JavaCompile.name"                  | "CompileOptions.name"
        "Kotlin" | "build.gradle.kts" | "JavaCompile::class.qualifiedName"  | "CompileOptions::class.qualifiedName"
    }

    def "#dsl DSL: an explicit import switches an unqualified name to v2"() {
        file(fileName) << """
            import org.gradle.api.tasks.compile.v2.JavaCompile
            println("task: " + $task)
        """

        when:
        run "help"

        then:
        outputContains("task: org.gradle.api.tasks.compile.v2.JavaCompile")

        where:
        dsl      | fileName           | task
        "Groovy" | "build.gradle"     | "JavaCompile.name"
        "Kotlin" | "build.gradle.kts" | "JavaCompile::class.qualifiedName"
    }

    // E. Subclasses

    def "a subclass of the old type registers, configures and runs"() {
        javaFile "buildSrc/src/main/java/MyCompile.java", """
            import org.gradle.api.provider.Property;
            import org.gradle.api.tasks.Input;
            import org.gradle.api.tasks.compile.JavaCompile;
            import org.gradle.work.InputChanges;

            public abstract class MyCompile extends JavaCompile {
                @Input
                public abstract Property<String> getMessage();

                @Override
                protected void compile(InputChanges inputs) {
                    System.out.println("message: " + getMessage().get() + ", encoding: " + getOptions().getEncoding());
                    super.compile(inputs);
                }
            }
        """
        javaBuild """
            tasks.register('myCompile', MyCompile) {
                message = 'hello'
                source = sourceSets.main.java
                classpath = files()
                destinationDirectory = layout.buildDirectory.dir('my')
                options.encoding = 'UTF-8'
                doLast { println("action type: " + (it instanceof MyCompile)) }
            }
            tasks.withType(V2JavaCompile).configureEach { options.compilerArgs.add('-parameters') }
            println("old: " + tasks.withType(JavaCompile).names)
            println("v2: " + tasks.withType(V2JavaCompile).names)
            println("args: " + tasks.myCompile.options.compilerArgs)
            println("v2 view: " + tasks.named('myCompile', V2JavaCompile).get().options.encoding.get())
        """

        when:
        run "myCompile"

        then:
        outputContains """old: [compileJava, compileTestJava, myCompile]
v2: [compileJava, compileTestJava, myCompile]
args: [-parameters]
v2 view: UTF-8"""
        outputContains "message: hello, encoding: UTF-8"
        outputContains "action type: true"
        file("build/my/Foo.class").exists()

        when:
        run "myCompile"
        then:
        skipped(":myCompile")

        when:
        javaFile "src/main/java/Bar.java", "public class Bar {}"
        run "myCompile"
        then:
        executedAndNotSkipped(":myCompile")
        file("build/my/Bar.class").exists()
    }

    def "registering the old type stores the old type and runs a v2 task"() {
        javaBuild """
            def provider = tasks.register('custom', JavaCompile) {
                source = sourceSets.main.java
                classpath = files()
                destinationDirectory = layout.buildDirectory.dir('custom')
            }
            println("provider value: " + (provider.get() instanceof JavaCompile))
            println("getByName: " + (tasks.getByName('custom') instanceof JavaCompile))
            println("named: " + (tasks.named('custom').get() instanceof JavaCompile))
            println("v2 lookup: " + (tasks.named('custom', V2JavaCompile).get() instanceof V2JavaCompile))
            println("create: " + (tasks.create('created', JavaCompile) instanceof JavaCompile))
            println("created getByName: " + (tasks.getByName('created') instanceof JavaCompile))
            gradle.taskGraph.whenReady { graph -> println("graph: " + graph.allTasks.find { it.name == 'custom' }.getClass().name) }
        """
        def operations = new BuildOperationsFixture(executer, testDirectoryProvider)

        when:
        run "custom"

        then:
        outputContains """provider value: true
getByName: true
named: true
v2 lookup: true
create: true
created getByName: true"""
        outputContains("graph: org.gradle.api.tasks.compile.JavaCompile_Decorated")
        operations.only("Task :custom").details.taskClass == "org.gradle.api.tasks.compile.v2.JavaCompile"
        file("build/custom/Foo.class").exists()
    }

    def "Groovy DSL: untyped lookups of a task registered with the old type return the old type"() {
        javaBuild """
            tasks.register('custom', JavaCompile) {
                source = sourceSets.main.java
                classpath = files()
                destinationDirectory = layout.buildDirectory.dir('custom')
            }
            println("property: " + (tasks.custom instanceof JavaCompile))
            println("getByName: " + (tasks.getByName('custom') instanceof JavaCompile))
            println("findByName: " + (tasks.findByName('custom') instanceof JavaCompile))
            tasks.all { if (name == 'custom') println("all: " + (it instanceof JavaCompile)) }
            println("matching: " + tasks.matching { it instanceof JavaCompile }.names)
            println("withType v2: " + tasks.withType(V2JavaCompile).names)
            tasks.custom { options.compilerArgs += ['-parameters'] }
            tasks.custom.doLast { t -> println("args: " + t.options.compilerArgs + " action type: " + (t instanceof JavaCompile)) }
        """

        when:
        run "custom"

        then:
        outputContains """property: true
getByName: true
findByName: true
all: true
matching: [compileJava, compileTestJava, custom]
withType v2: [compileJava, compileTestJava, custom]"""
        outputContains("args: [-parameters] action type: true")
        file("build/custom/Foo.class").exists()
    }

    def "Kotlin accessors of a task registered with the old type have the old type"() {
        file("buildSrc/build.gradle") << """
            plugins { id 'java-gradle-plugin' }
            gradlePlugin { plugins { custom { id = 'custom'; implementationClass = 'CustomPlugin' } } }
        """
        javaFile "buildSrc/src/main/java/CustomPlugin.java", """
            import org.gradle.api.Plugin;
            import org.gradle.api.Project;
            import org.gradle.api.tasks.compile.JavaCompile;

            public class CustomPlugin implements Plugin<Project> {
                public void apply(Project project) {
                    project.getPluginManager().apply("java");
                    project.getTasks().register("custom", JavaCompile.class, task -> {
                        task.setSource(project.file("src/main/java"));
                        task.setClasspath(project.files());
                        task.getDestinationDirectory().set(project.getLayout().getBuildDirectory().dir("custom"));
                    });
                }
            }
        """
        buildKotlinFile """
            plugins { id("custom") }
            val typed: TaskProvider<org.gradle.api.tasks.compile.JavaCompile> = tasks.custom
            tasks.custom { sourceCompatibility = "17"; options.isFork = false; options.compilerArgs.add("-parameters") }
            val v: String = tasks.custom.get().sourceCompatibility
            println("accessor: " + v + " " + tasks.custom.get().options.compilerArgs)
            println("v2 lookup: " + tasks.named<org.gradle.api.tasks.compile.v2.JavaCompile>("custom").get().options.compilerArgs.get())
        """

        when:
        run "custom"

        then:
        outputContains """accessor: 17 [-parameters]
v2 lookup: [-parameters]"""
        file("build/custom/Foo.class").exists()
    }

    def "Groovy DSL: compileJava is registered with the old type"() {
        buildFile """
            $V2_IMPORT
            plugins { id 'java' }
            java.sourceCompatibility = '17'
            println("property: " + (tasks.compileJava instanceof JavaCompile))
            println("getByName: " + (tasks.getByName('compileJava') instanceof JavaCompile))
            tasks.all { if (it.name.startsWith('compile')) println("all: " + it.name + " " + (it instanceof JavaCompile)) }
            println("v2 lookup: " + (tasks.named('compileJava', V2JavaCompile).get() instanceof V2JavaCompile))
            tasks.compileJava { options.compilerArgs += ['-parameters'] }
            compileJava.doLast { t -> println("args: " + t.options.compilerArgs + " source: " + "\$t.sourceCompatibility") }
            gradle.taskGraph.whenReady { graph -> println("graph: " + graph.allTasks.find { it.name == 'compileJava' }.getClass().name) }
        """
        def operations = new BuildOperationsFixture(executer, testDirectoryProvider)

        when:
        run "compileJava"

        then:
        outputContains """property: true
getByName: true
all: compileJava true
all: compileTestJava true
v2 lookup: true"""
        outputContains("args: [-parameters] source: 17")
        outputContains("graph: org.gradle.api.tasks.compile.JavaCompile_Decorated")
        operations.only("Task :compileJava").details.taskClass == "org.gradle.api.tasks.compile.v2.JavaCompile"
    }

    def "Kotlin DSL: compileJava is registered with the old type"() {
        buildKotlinFile """
            plugins { java }
            java { sourceCompatibility = JavaVersion.VERSION_17 }
            val typed: TaskProvider<org.gradle.api.tasks.compile.JavaCompile> = tasks.compileJava
            println("getByName: " + (tasks.getByName("compileJava") is org.gradle.api.tasks.compile.JavaCompile))
            tasks.compileJava { options.isFork = false; options.compilerArgs.add("-parameters") }
            val v: String = tasks.compileJava.get().sourceCompatibility
            println("source: " + v + " " + tasks.compileJava.get().options.compilerArgs)
            println("v2 lookup: " + tasks.named<org.gradle.api.tasks.compile.v2.JavaCompile>("compileJava").get().options.compilerArgs.get())
        """

        when:
        run "compileJava"

        then:
        outputContains """getByName: true
source: 17 [-parameters]
v2 lookup: [-parameters]"""
    }

    def "does not realize tasks when configuring by the old type"() {
        buildFile """
            plugins { id 'java' }
            tasks.named('compileJava') { println("compileJava realized") }
            tasks.withType(JavaCompile).configureEach { println("configured " + name) }
            tasks.named('compileJava', JavaCompile).configure { println("named " + name) }
        """

        when:
        run "help"

        then:
        outputDoesNotContain("realized")
        outputDoesNotContain("configured compileJava")
        outputDoesNotContain("named compileJava")
    }

    // F. Two views, one state

    def "a #kind set through one type is visible through the other"() {
        javaBuild """
            $setOld
            println("v2 sees: " + $getV2)
            $setV2
            println("old sees: " + $getOld)
        """

        when:
        run "help"

        then:
        outputContains("v2 sees: $expectedV2")
        outputContains("old sees: $expectedOld")

        where:
        kind                     | setOld                                        | getV2                                      | expectedV2 | setV2                                              | getOld                                    | expectedOld
        "scalar"                 | "eager.sourceCompatibility = '11'"            | "lazy.sourceCompatibility.get()"           | "11"       | "lazy.sourceCompatibility = '17'"                  | "eager.sourceCompatibility"               | "17"
        "list"                   | "eager.options.compilerArgs.add('-a')"        | "lazy.options.compilerArgs.get()"          | "[-a]"     | "lazy.options.compilerArgs.add('-b')"              | "eager.options.compilerArgs"              | "[-a, -b]"
        "file collection"        | "eager.classpath = files('a')"                | "lazy.classpath.files*.name"               | "[a]"      | "lazy.classpath.from('b')"                         | "eager.classpath.files*.name"             | "[a, b]"
        "nested scalar"          | "eager.options.encoding = 'a'"                | "lazy.options.encoding.get()"              | "a"        | "lazy.options.encoding = 'b'"                      | "eager.options.encoding"                  | "b"
        "boolean"                | "eager.options.fork = true"                   | "lazy.options.fork.get()"                  | "true"     | "lazy.options.fork = false"                        | "eager.options.fork"                      | "false"
        "second level list"      | "eager.options.forkOptions.jvmArgs = ['-a']"  | "lazy.options.forkOptions.jvmArgs.get()"   | "[-a]"     | "lazy.options.forkOptions.jvmArgs.add('-b')"       | "eager.options.forkOptions.jvmArgs"       | "[-a, -b]"
        "second level debug"     | "eager.options.debugOptions.debugLevel = 'a'" | "lazy.options.debugOptions.debugLevel.get()" | "a"      | "lazy.options.debugOptions.debugLevel = 'b'"       | "eager.options.debugOptions.debugLevel"   | "b"
        "null"                   | "lazy.options.encoding.convention('c'); eager.options.encoding = null" | "lazy.options.encoding.present" | "false" | "lazy.options.encoding.unset()"           | "eager.options.encoding"                  | "c"
    }

    def "a provider on the v2 side stays lazy when the old side is used"() {
        javaBuild """
            def args = objects.listProperty(String)
            def encoding = objects.property(String)
            lazy.options.compilerArgs.addAll(args)
            lazy.options.encoding = encoding
            eager.options.compilerArgs.add('-last')
            eager.options.compilerArgs << '-very-last'
            args.add('-late')
            encoding.set('late')
            println("args: " + eager.options.compilerArgs)
            println("encoding: " + eager.options.encoding)
            eager.options.compilerArgs.remove('-last')
            args.add('-too-late')
            println("args after remove: " + eager.options.compilerArgs)
        """

        when:
        run "help"

        then:
        outputContains """args: [-late, -last, -very-last]
encoding: late
args after remove: [-late, -very-last]"""
    }

    def "old nested objects are stable"() {
        javaBuild """
            println("options: " + eager.options.is(eager.options))
            println("fork options: " + eager.options.forkOptions.is(eager.options.forkOptions))
            println("debug options: " + eager.options.debugOptions.is(eager.options.debugOptions))
            println("from lookup: " + eager.options.is(tasks.withType(JavaCompile).getByName('compileJava').options))
        """

        when:
        run "help"

        then:
        outputContains """options: true
fork options: true
debug options: true
from lookup: true"""
    }

    def "an action of the old type can change the inputs, with a deprecation warning"() {
        javaBuild """
            def empty = files()
            eager.doFirst {
                options.compilerArgs = ['-invalid']
                options.encoding = 'UTF-8'
                classpath = empty
            }
        """

        when:
        executer.noDeprecationChecks()
        fails "compileJava"

        then:
        failure.assertThatCause(org.hamcrest.CoreMatchers.containsString("invalid flag: -invalid"))
        outputContains("Changing property value of task ':compileJava' property 'options.compilerArgs' at execution time.")
        outputContains("Changing property value of task ':compileJava' property 'options.encoding' at execution time.")
        outputContains("Changing property value of task ':compileJava' property 'classpath' at execution time.")
    }

    def "an action of the v2 type cannot change the inputs"() {
        javaBuild """
            lazy.doFirst { options.compilerArgs.add('-parameters') }
        """

        when:
        fails "compileJava"

        then:
        failure.assertHasCause("The value for task ':compileJava' property 'options.compilerArgs' is final and cannot be changed any further.")
    }

    // G. Inputs

    def "has the same input and output properties as the old type"() {
        def operations = new BuildOperationsFixture(executer, testDirectoryProvider)
        buildFile "plugins { id 'java' }"

        when:
        run "compileJava"

        then:
        def snapshot = operations.only("Snapshot task inputs for :compileJava").result
        (snapshot.inputValueHashes.keySet() as List).sort() == INPUT_VALUES
        (snapshot.inputFileProperties.keySet() as List).sort() == INPUT_FILES
        snapshot.outputPropertyNames.sort() == OUTPUTS
    }

    private static final List<String> INPUT_VALUES = [
        'javaCompiler',
        'javaCompiler.metadata',
        'javaCompiler.metadata.languageVersion',
        'javaCompiler.metadata.taskInputs',
        'javaCompiler.metadata.taskInputs.implementation',
        'javaCompiler.metadata.taskInputs.languageVersion',
        'javaCompiler.metadata.taskInputs.vendor',
        'javaVersion',
        'modularity',
        'modularity.inferModulePath',
        'options',
        'options.compilerArgs',
        'options.debug',
        'options.debugOptions',
        'options.debugOptions.debugLevel',
        'options.encoding',
        'options.extensionDirs',
        'options.failOnError',
        'options.fork',
        'options.forkOptions',
        'options.forkOptions.executable',
        'options.forkOptions.jvmArgs',
        'options.incrementalAfterFailure',
        'options.javaModuleMainClass',
        'options.javaModuleVersion',
        'options.release',
        'sourceCompatibility',
        'targetCompatibility',
    ]
    private static final List<String> INPUT_FILES = [
        'classpath',
        'options.annotationProcessorPath',
        'options.bootstrapClasspath',
        'options.sourcepath',
        'stableSources',
    ]
    private static final List<String> OUTPUTS = [
        'destinationDirectory',
        'options.generatedSourceOutputDirectory',
        'options.headerOutputDirectory',
        'previousCompilationData',
    ]
}
