/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.api.provider

import org.gradle.api.problems.Severity
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.executer.ExpectedDeprecationWarning
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.fixtures.modes.UnsupportedWithConfigurationCache
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import spock.lang.Issue
import org.gradle.integtests.fixtures.modes.ToBeFixedForIsolatedProjects

class PropertyIntegrationTest extends AbstractIntegrationSpec {
    def "can use property as task input"() {
        given:
        taskTypeWritesPropertyValueToFile()
        buildFile """

task thing(type: SomeTask) {
    prop = providers.systemProperty('prop')
    outputFile = layout.buildDirectory.file("out.txt")
}

"""

        when:
        executer.withArgument("-Dprop=123")
        run("thing")

        then:
        executedAndNotSkipped(":thing")

        when:
        executer.withArgument("-Dprop=123")
        run("thing")

        then:
        skipped(":thing")

        when:
        executer.withArgument("-Dprop=abc")
        run("thing")

        then:
        executedAndNotSkipped(":thing")

        when:
        executer.withArgument("-Dprop=abc")
        run("thing")

        then:
        skipped(":thing")
    }

    def "can define task with abstract Property<#type> getter"() {
        given:
        buildFile """
            class Param<T> {
                T display
                String toString() { display.toString() }
            }

            abstract class MyTask extends DefaultTask {
                @Input
                abstract Property<$type> getProp()

                @TaskAction
                void go() {
                    println("prop = \${prop.get()}")
                }
            }

            tasks.create("thing", MyTask) {
                prop = $value
            }
        """

        when:
        succeeds("thing")

        then:
        outputContains("prop = $display")

        where:
        type            | value                               | display
        "String"        | "'abc'"                             | "abc"
        "Param<String>" | "new Param<String>(display: 'abc')" | "abc"
    }

    def "can define task with abstract nested property"() {
        given:
        buildFile """
            interface NestedType {
                @Input
                Property<String> getProp()
            }

            abstract class MyTask extends DefaultTask {
                @Nested
                abstract NestedType getNested()

                void nested(Action<NestedType> action) {
                    action.execute(nested)
                }

                @TaskAction
                void go() {
                    println("prop = \${nested.prop.get()}")
                }
            }

            tasks.create("thing", MyTask) {
                nested {
                    prop = "value"
                }
            }
        """

        when:
        succeeds("thing")

        then:
        outputContains("prop = value")
    }

    def "fails when property with no value is queried"() {
        given:
        buildFile """
            abstract class SomeTask extends DefaultTask {
                @Internal
                abstract Property<String> getProp()

                @TaskAction
                def go() {
                    prop.get()
                }
            }

            tasks.register('thing', SomeTask)
        """

        when:
        fails("thing")

        then:
        failure.assertHasDescription("Execution failed for task ':thing' (registered in build file 'build.gradle').")
        failure.assertHasCause("Cannot query the value of task ':thing' property 'prop' because it has no value available.")
    }

    @Issue("https://github.com/gradle/gradle/issues/36637")
    def "fails when property with no value because source property has no value is queried #queried (source: #origin)"() {
        given:
        buildFile """
            interface SomeExtension {
                Property<String> getSource()
            }

            abstract class SomeTask extends DefaultTask {
                @Internal
                abstract Property<String> getProp()

                @TaskAction
                def go() {
                    prop.get()
                }
            }

            def custom1 = extensions.create('custom1', SomeExtension)

            def custom2 = extensions.create('custom2', SomeExtension)
            custom2.source = custom1.source

            custom1.source = $source
            $query

            tasks.register('thing', SomeTask) {
                prop = custom2.source
            }
        """

        when:
        fails("thing")

        then:
        failure.assertHasDescription("Execution failed for task ':thing' (registered in build file 'build.gradle').")
        failure.assertHasCause("""Cannot query the value of task ':thing' property 'prop' because it has no value available.
The value of this property is derived from:
  - extension 'custom2' property 'source'
  - extension 'custom1' property 'source'
  - $origin""")

        where:
        queried                        | query                                             | source                                 | origin
        "at execution"                 | ""                                                | "providers.gradleProperty('ABC')"      | "Gradle property 'ABC'"
        "already during configuration" | "println('ABC is ' + custom2.source.getOrNull())" | "providers.gradleProperty('ABC')"      | "Gradle property 'ABC'"
        "at execution"                 | ""                                                | "providers.environmentVariable('ABC')" | "environment variable 'ABC'"
        "already during configuration" | "println('ABC is ' + custom2.source.getOrNull())" | "providers.environmentVariable('ABC')" | "environment variable 'ABC'"
    }

    @Issue("https://github.com/gradle/gradle/issues/36637")
    def "fails when #type with no value because source property has no value is queried (source: #source)"() {
        given:
        buildFile """
            interface SomeExtension {
                $type getSource()
            }

            abstract class SomeTask extends DefaultTask {
                @Internal
                abstract $type getProp()

                @TaskAction
                def go() {
                    prop.get()
                }
            }

            def custom1 = extensions.create('custom1', SomeExtension)

            def custom2 = extensions.create('custom2', SomeExtension)
            custom2.source = custom1.source

            $setup

            tasks.register('thing', SomeTask) {
                prop = custom2.source
            }
        """

        when:
        fails("thing")

        then:
        failure.assertHasDescription("Execution failed for task ':thing' (registered in build file 'build.gradle').")
        failure.assertHasCause("""Cannot query the value of task ':thing' property 'prop' because it has no value available.
The value of this property is derived from:
  - extension 'custom2' property 'source'
  - extension 'custom1' property 'source'$origin""")

        where:
        type                          | source            | setup                                                                  | origin
        "ListProperty<String>"        | "no value"        | "custom1.source.set(null as Iterable)"                                 | ""
        "SetProperty<String>"         | "no value"        | "custom1.source.set(null as Iterable)"                                 | ""
        "MapProperty<String, String>" | "no value"        | "custom1.source.set(null as Map)"                                      | ""
        "ListProperty<String>"        | "Gradle property" | "custom1.source = providers.gradleProperty('ABC').map { [it] }"        | "\n  - Gradle property 'ABC'"
        "SetProperty<String>"         | "Gradle property" | "custom1.source = providers.gradleProperty('ABC').map { [it] as Set }" | "\n  - Gradle property 'ABC'"
        "MapProperty<String, String>" | "Gradle property" | "custom1.source = providers.gradleProperty('ABC').map { [key: it] }"   | "\n  - Gradle property 'ABC'"
    }

    @Issue("https://github.com/gradle/gradle/issues/36637")
    def "#type with no value captured by a task action is reported by its own name"() {
        given:
        buildFile """
            interface SomeExtension {
                $type getSource()
            }

            def custom = extensions.create('custom', SomeExtension)
            $setup
            def source = custom.source

            tasks.register('thing') {
                doLast {
                    source.get()
                }
            }
        """

        when:
        fails("thing")

        then:
        failure.assertHasCause("Cannot query the value of extension 'custom' property 'source' because it has no value available.")

        where:
        type                          | setup
        "Property<String>"            | ""
        "ListProperty<String>"        | "custom.source.set(null as Iterable)"
        "SetProperty<String>"         | "custom.source.set(null as Iterable)"
        "MapProperty<String, String>" | "custom.source.set(null as Map)"
        "DirectoryProperty"           | ""
        "RegularFileProperty"         | ""
    }

    def "can use property with no value as optional ad hoc task input property"() {
        given:
        buildFile """

def prop = project.objects.property(String)

task thing {
    inputs.property("prop", prop).optional(true)
    doLast {
        println "prop = " + prop.getOrNull()
    }
}
"""

        when:
        run("thing")

        then:
        output.contains("prop = null")
    }

    def "reports failure due to broken @Input task property"() {
        taskTypeWritesPropertyValueToFile()
        buildFile """
            task thing(type: SomeTask) {
                prop = providers.provider { throw new RuntimeException("broken") }
                outputFile = layout.buildDirectory.file("out.txt")
            }
        """

        when:
        fails("thing")

        then:
        if (GradleContextualExecuter.isConfigCache()) {
            failure.assertHasDescription("Configuration cache state could not be cached: field `prop` of task `:thing` of type `SomeTask`: error writing value of type 'org.gradle.api.internal.provider.DefaultProperty'")
        } else {
            failure.assertHasDescription("Execution failed for task ':thing' (registered in build file 'build.gradle').")
            failure.assertHasCause("Failed to calculate the value of task ':thing' property 'prop'.")
        }
        failure.assertHasCause("broken")
    }

    def "task @Input property calculation is called once only when task executes"() {
        taskTypeWritesPropertyValueToFile()
        buildFile """
            task thing(type: SomeTask) {
                prop = providers.provider {
                    println("calculating value")
                    return "value"
                }
                outputFile = layout.buildDirectory.file("out.txt")
            }
        """

        when:
        run("thing")

        then:
        output.count("calculating value") == 1

        when:
        run("thing")

        then:
        result.assertTaskSkipped(":thing")
        def expectedCount = GradleContextualExecuter.isConfigCache() ? 0 : 1
        output.count("calculating value") == expectedCount

        when:
        run("help")

        then:
        output.count("calculating value") == 0
    }

    @UnsupportedWithConfigurationCache(because = "https://github.com/gradle/configuration-cache/issues/46")
    def "does not calculate task @Input property value when task is skipped due to @SkipWhenEmpty on another property"() {
        buildFile """

class SomeTask extends DefaultTask {
    @Input
    final Property<String> prop = project.objects.property(String)

    @InputFiles @SkipWhenEmpty
    final SetProperty<RegularFile> outputFile = project.objects.setProperty(RegularFile)

    @TaskAction
    void go() {
    }
}

task thing(type: SomeTask) {
    prop = providers.provider {
        throw new RuntimeException("should not be called")
    }
}

        """

        when:
        run("thing")

        then:
        result.assertTaskSkipped(":thing")
    }

    def "can set property value from DSL using a value or a provider"() {
        given:
        buildFile """
class SomeExtension {
    final Property<String> prop

    @javax.inject.Inject
    SomeExtension(ObjectFactory objects) {
        prop = objects.property(String)
    }
}

class SomeTask extends DefaultTask {
    final Property<String> prop = project.objects.property(String)
}

extensions.create('custom', SomeExtension)
custom.prop = "value"
assert custom.prop.get() == "value"

custom.prop = providers.provider { "new value" }
assert custom.prop.get() == "new value"

tasks.create('t', SomeTask)
tasks.t.prop = custom.prop
assert tasks.t.prop.get() == "new value"

custom.prop = "changed"
assert custom.prop.get() == "changed"
assert tasks.t.prop.get() == "changed"

"""

        expect:
        succeeds()
    }

    def "can set String property value using a GString"() {
        given:
        buildFile """
class SomeExtension {
    final Property<String> prop

    @javax.inject.Inject
    SomeExtension(ObjectFactory objects) {
        prop = objects.property(String)
    }
}

extensions.create('custom', SomeExtension)
custom.prop = "\${'some value 1'.substring(5)}"
assert custom.prop.get() == "value 1"

custom.prop = providers.provider { "\${'some value 2'.substring(5)}" }
assert custom.prop.get() == "value 2"

custom.prop = null
custom.prop.convention("\${'some value 3'.substring(5)}")
assert custom.prop.get() == "value 3"

custom.prop.convention(providers.provider { "\${'some value 4'.substring(5)}" })
assert custom.prop.get() == "value 4"
"""

        expect:
        succeeds()
    }

    def "can set Long property value using an Integer"() {
        given:
        buildFile """
            interface SomeExtension {
                Property<Long> getProp()
            }

            extensions.create('custom', SomeExtension)
            custom.prop = 1
            assert custom.prop.get() == 1L

            custom.prop = providers.provider { 2 }
            assert custom.prop.get() == 2L

            custom.prop = null
            custom.prop.convention(3)
            assert custom.prop.get() == 3L

            custom.prop.convention(providers.provider { 4 })
            assert custom.prop.get() == 4L
        """

        expect:
        succeeds()
    }

    def "can set String property value using a number"() {
        given:
        buildFile """
            interface SomeExtension {
                Property<String> getProp()
            }

            extensions.create('custom', SomeExtension)
            custom.prop = 1
            assert custom.prop.get() == "1"

            custom.prop = 2L
            assert custom.prop.get() == "2"

            custom.prop = providers.provider { 3 }
            assert custom.prop.get() == "3"

            custom.prop = providers.provider { 4L }
            assert custom.prop.get() == "4"

            custom.prop = null
            custom.prop.convention(5)
            assert custom.prop.get() == "5"

            custom.prop.convention(providers.provider { 6L })
            assert custom.prop.get() == "6"
        """

        expect:
        succeeds()
    }

    def "can set String property value using a File"() {
        given:
        buildFile """
            interface SomeExtension {
                Property<String> getProp()
            }

            extensions.create('custom', SomeExtension)
            custom.prop = file('a.txt')
            assert custom.prop.get() == file('a.txt').toString()

            custom.prop = providers.provider { file('b.txt') }
            assert custom.prop.get() == file('b.txt').toString()

            custom.prop = null
            custom.prop.convention(file('c.txt'))
            assert custom.prop.get() == file('c.txt').toString()

            custom.prop.convention(providers.provider { file('d.txt') })
            assert custom.prop.get() == file('d.txt').toString()

            custom.prop = file('e.txt').absoluteFile
            assert custom.prop.get() == file('e.txt').absoluteFile.toString()
        """

        expect:
        succeeds()
    }

    def "can set Enum property value using an string"() {
        given:
        buildFile """
            enum MyEnumOptions {
                FIRST, SECOND, THIRD, FORTH
            }

            interface SomeExtension {
                Property<MyEnumOptions> getProp()
            }

            extensions.create('custom', SomeExtension)
            custom.prop = "first"
            assert custom.prop.get() == MyEnumOptions.FIRST
            custom.prop = null
            assert !custom.prop.isPresent()
            custom.prop = "FIRST"
            assert custom.prop.get() == MyEnumOptions.FIRST

            custom.prop = providers.provider { "second" }
            assert custom.prop.get() == MyEnumOptions.SECOND

            custom.prop = null
            custom.prop.convention("third")
            assert custom.prop.get() == MyEnumOptions.THIRD

            custom.prop.convention(providers.provider { "forth" })
            assert custom.prop.get() == MyEnumOptions.FORTH
        """

        expect:
        ["first", "FIRST", "second", "third", "forth"].each {
            executer.expectDocumentedDeprecationWarning("Assigning String value '$it' to property of enum type 'MyEnumOptions'. This behavior has been deprecated. This will fail with an error in Gradle 10. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecated_string_to_enum_coercion_for_rich_properties")
        }
        succeeds()
    }

    def "reports failure to set property value using incompatible type (#errorType)"() {
        given:
        buildFile """
            abstract class StringPropTask extends DefaultTask {
              @Internal
              abstract Property<String> getProp()

              @Inject
              abstract ObjectFactory getObjectFactory()

              @Inject
              abstract ProviderFactory getProviderFactory()
            }

            tasks.register("someTask", StringPropTask) {
                doLast {
                    ${setter}
                }
            }
        """

        when:
        fails("someTask")

        then:
        failure.assertHasDescription("Execution failed for task ':someTask' (registered in build file 'build.gradle').")
        def expectedCause = "Cannot ${setter.contains(".get()") ? "get" : "set"} the value of task ':someTask' property 'prop' of type java.lang.String ${typeDescription}"
        failure.assertHasCause(expectedCause)

        where:
        errorType                             | setter                                                           | typeDescription
        "wrong type, dsl"                     | "prop = true"                                                    | "using an instance of type java.lang.Boolean."
        "wrong type, api"                     | "prop.set(true)"                                                 | "using an instance of type java.lang.Boolean."
        "wrong Property type, dsl"            | "prop = objectFactory.property(Integer)"                         | "using a provider of type java.lang.Integer."
        "wrong Property type, api"            | "prop.set(objectFactory.property(Integer))"                      | "using a provider of type java.lang.Integer."
        "wrong runtime type"                  | "prop = providerFactory.provider { true }; prop.get()"           | "as the provider associated with this property returned a value of type java.lang.Boolean."
        "wrong convention value type"         | "prop.convention(true)"                                          | "using an instance of type java.lang.Boolean."
        "wrong convention Property type"      | "prop.convention(objectFactory.property(Integer))"               | "using a provider of type java.lang.Integer."
        "wrong convention runtime value type" | "prop.convention(providerFactory.provider { true }); prop.get()" | "as the provider associated with this property returned a value of type java.lang.Boolean."
    }

    def "fails when specialized factory method is not used"() {
        buildFile """
            objects.property($declaration)
        """

        when:
        fails()

        then:
        failure.assertHasCause("Creating a property of type 'Property<$baseType>' is unsupported. Use '$properType' instead.")

        where:
        declaration   | baseType      | properType
        'List'        | 'List<..>'    | 'ListProperty<..>'
        'Set'         | 'Set<..>'     | 'SetProperty<..>'
        'Map'         | 'Map<..>'     | 'MapProperty<..>'
        'Directory'   | 'Directory'   | 'DirectoryProperty'
        'RegularFile' | 'RegularFile' | 'RegularFileProperty'
    }

    def "fails when instantiating managed type without specialized property types"() {
        buildFile """
            interface SomeType {
                Property<$declaration> getProp()
            }

            project.objects.newInstance(SomeType).prop
        """

        when:
        fails()

        then:
        failure.assertHasCause("Creating a property of type 'Property<$baseType>' is unsupported. Use '$properType' instead.")

        where:
        declaration           | baseType      | properType
        'List<String>'        | 'List<..>'    | 'ListProperty<..>'
        'Set<String>'         | 'Set<..>'     | 'SetProperty<..>'
        'Map<String, String>' | 'Map<..>'     | 'MapProperty<..>'
        'Directory'           | 'Directory'   | 'DirectoryProperty'
        'RegularFile'         | 'RegularFile' | 'RegularFileProperty'
    }

    @Requires(
        value = TestExecutionPreconditions.NotParallelExecutor,
        reason = "--parallel is specified explicitly, no need to run with multiple executor types"
    )
    @Issue("https://github.com/gradle/gradle/issues/12811")
    @ToBeFixedForIsolatedProjects(because = "cross-project property access")
    def "multiple tasks can have property values calculated from a shared finalize on read property instance with value derived from dependency resolution"() {
        createDirs("producer", "consumer")
        settingsFile << """
            include 'producer'
            include 'consumer'
        """
        taskTypeWritesPropertyValueToFile()
        buildFile """
            project(':producer') {
                def t = task producer(type: SomeTask) {
                    prop = "producer"
                    outputFile = layout.buildDirectory.file("producer.txt")
                }
                def c = configurations.create("default")
                c.outgoing.artifact(t.outputFile)

                // Start another task that blocks dependency resolution from the other project
                task slow {
                    dependsOn t
                    doLast {
                        sleep(200)
                    }
                }
            }

            interface Model {
                Property<String> getProp()
            }

            project(':consumer') {
                def m = extensions.create('model', Model)
                m.prop.finalizeValueOnRead()
                def c = configurations.create("incoming")
                dependencies.incoming(dependencies.project(":producer"))
                m.prop = c.elements.map { files -> files*.asFile*.text.join(",") }
                task consumer1(type: SomeTask) {
                    prop = m.prop
                    outputFile = layout.buildDirectory.file("consumer1.txt")
                }
                task consumer2(type: SomeTask) {
                    prop = m.prop
                    outputFile = layout.buildDirectory.file("consumer2.txt")
                }
            }
        """

        when:
        run("slow", "consumer1", "consumer2", "--parallel", "--max-workers=3")

        then:
        file("consumer/build/consumer1.txt").text == "producer"
        file("consumer/build/consumer2.txt").text == "producer"
    }

    @Requires(
        value = TestExecutionPreconditions.NotParallelExecutor,
        reason = "--parallel is specified explicitly, no need to run with multiple executor types"
    )
    @Issue("https://github.com/gradle/gradle/issues/12969")
    @ToBeFixedForIsolatedProjects(because = "cross-project property access")
    def "task can have property value derived from dependency resolution result when another task has input files derived from same result"() {
        createDirs("producer", "consumer")
        settingsFile << """
            include 'producer'
            include 'consumer'
        """
        taskTypeWritesPropertyValueToFile()
        buildFile """
            project(':producer') {
                def t = task producer(type: SomeTask) {
                    prop = "producer"
                    outputFile = layout.buildDirectory.file("producer.txt")
                }
                def c = configurations.create("default")
                c.outgoing.artifact(t.outputFile)

                // Start another task that blocks dependency resolution from the other project
                task slow {
                    dependsOn t
                    doLast {
                        sleep(200)
                    }
                }
            }

            interface Model {
                Property<String> getProp()
            }

            project(':consumer') {
                def m = extensions.create('model', Model)
                m.prop.finalizeValueOnRead()
                def c = configurations.create("incoming")
                dependencies.incoming(dependencies.project(":producer"))
                m.prop = c.elements.map { files -> files*.asFile*.text.join(",") }
                task consumer1 {
                    inputs.files(c)
                    doLast {
                        println inputs.files
                    }
                }
                task consumer2(type: SomeTask) {
                    prop = m.prop
                    outputFile = layout.buildDirectory.file("consumer2.txt")
                }
            }
        """

        when:
        run("slow", "consumer1", "consumer2", "--parallel", "--max-workers=3")

        then:
        file("consumer/build/consumer2.txt").text == "producer"
    }

    def taskTypeWritesPropertyValueToFile() {
        buildFile """
            class SomeTask extends DefaultTask {
                @Input
                final Property<String> prop = project.objects.property(String)

                @OutputFile
                final Property<RegularFile> outputFile = project.objects.fileProperty()

                @TaskAction
                void go() {
                    outputFile.get().asFile.text = prop.get()
                }
            }
        """
    }

    @Issue("https://github.com/gradle/gradle/issues/10248#issuecomment-592528234")
    def "can use findProperty from a closure passed to ConfigureUtil.configure via an extension"() {
        when:
        buildFile """
        class SomeExtension {
            def innerThing(Closure closure) {
                org.gradle.util.internal.ConfigureUtil.configure(closure, new InnerThing())
            }
            class InnerThing {}
        }
        extensions.create('someExtension', SomeExtension)
        someExtension {
            innerThing {
                findProperty('foo')
            }
        }
        """
        then:
        succeeds()
    }

    @Issue("https://github.com/gradle/gradle/issues/13932")
    def "does not resolve mapped property at configuration time"() {
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputFile
                abstract RegularFileProperty getOutput()

                @TaskAction
                def action() {
                    def outputFile = output.get().asFile
                    outputFile.write("some text")
                }
            }

            abstract class Consumer extends DefaultTask {
                @InputFiles
                abstract ListProperty<RegularFile> getInputFiles()
                @TaskAction
                def action() {
                    inputFiles.get().each {
                        println("action! on " + it)
                    }
                }
            }

            def producer = tasks.register("producer", Producer) {
                output = layout.projectDirectory.file("foo.txt")
            }
            tasks.register("consumer", Consumer) {
                def layout = layout
                def filtered = files(producer.map { it.output }).elements.map {
                    it.collect { it.asFile }
                        .findAll { it.isFile() }
                        .collect { layout.projectDirectory.file(it.absolutePath) }
                }
                inputFiles.set(filtered)
            }
        """

        when:
        run 'consumer'
        then:
        executedAndNotSkipped(":producer", ":consumer")
    }

    @Issue("https://github.com/gradle/gradle/issues/16775")
    def "orElse does not cause error when map-ing a task property"() {
        buildFile """
            abstract class Producer extends DefaultTask {
                @OutputDirectory
                abstract DirectoryProperty getOutput()

                @TaskAction
                def action() {
                    def outputFile = new File(output.get().asFile, "output.txt")
                    outputFile.write("some text")
                }
            }

            abstract class MyExt {
                abstract DirectoryProperty getArtifactDir()
            }

            abstract class Consumer extends DefaultTask {
                @InputFiles
                abstract ListProperty<String> getFileNames()

                @TaskAction
                def action() {
                    println("files: " + fileNames.get())
                }
            }

            def producer = tasks.register("producer", Producer) {
                output = layout.buildDirectory.dir("producer")
            }

            def myExt = extensions.create("myExt", MyExt)
            myExt.artifactDir = producer.flatMap { it.output }

            tasks.register("consumer", Consumer) {
               fileNames = myExt.artifactDir.map {
                  it.asFileTree.collect { it.absolutePath }
               }.orElse([ "else" ])
            }
        """

        when:
        run 'consumer'

        then:
        executedAndNotSkipped(":producer", ":consumer")
    }

    def "can use a mapped value provider"() {
        buildFile """
            abstract class MyTask extends DefaultTask {
                @Input
                abstract ListProperty<String> getStrings()

                @OutputFile
                abstract RegularFileProperty getOutput()

                @TaskAction
                def action() {
                    def outputFile = output.get().asFile
                    outputFile.write(strings.get().join(","))
                }
            }

            tasks.register("myTask", MyTask) {
                strings.add(providers.gradleProperty("my").map { it + "-prop"})
                output = layout.buildDirectory.file("myTask.txt")
            }
        """

        when:
        run 'myTask', "-Pmy=value1"
        then:
        executedAndNotSkipped(":myTask")
        file("build/myTask.txt").text == "value1-prop"

        when:
        run 'myTask', "-Pmy=value1"
        then:
        skipped(":myTask")
        file("build/myTask.txt").text == "value1-prop"
    }

    def "can depend on the output file collection containing an optional output file"() {
        buildFile """
            abstract class Producer extends DefaultTask {
                @Optional
                @OutputFile
                abstract RegularFileProperty getOutput()

                @TaskAction
                def action() {
                    if (output.present) {
                        def outputFile = output.get().asFile
                        outputFile.write("some text")
                    }
                }
            }

            abstract class Consumer extends DefaultTask {
                @InputFiles
                abstract ConfigurableFileCollection getInputFiles()
                @TaskAction
                def action() {
                    inputFiles.each {
                        println("action! on " + it)
                    }
                }
            }

            def producer = tasks.register("producer", Producer)
            tasks.register("consumer", Consumer) {
                inputFiles.from(producer)
            }
        """

        when:
        run "consumer"
        then:
        executedAndNotSkipped(":producer", ":consumer")
    }

    @Issue("https://github.com/gradle/gradle/issues/13623")
    def "setter for #fieldModifier property with different type doesn't cause drop of task dependency"() {
        buildFile """
            abstract class Producer extends DefaultTask {
                private $fieldModifier DirectoryProperty foo

                @Inject
                Producer(ObjectFactory objectFactory) {
                    foo = objectFactory.directoryProperty()
                }

                @OutputDirectory
                DirectoryProperty getFoo() { return foo }

                void setFoo(File foo) { throw RuntimeException("") }

                @TaskAction
                void produce() { print("Producer ran") }
            }

            abstract class Consumer extends DefaultTask {
                @InputDirectory
                abstract DirectoryProperty getFoo()

                @TaskAction
                void consume() { print("Consumer ran") }
            }

            def producer = tasks.register('producer', Producer) {
                foo.set(project.layout.buildDir.dir('fooDir'))
            }

            tasks.register('consumer', Consumer) {
                foo = producer.flatMap { it.foo }
            }
        """
        expect:
        succeeds("consumer")
        executedAndNotSkipped(":producer", ":consumer")

        where:
        fieldModifier << ["", "final"]
    }

    def "can use a filtered value provider"() {
        enableProblemsApiCheck()

        buildFile """
            abstract class MyTask extends DefaultTask {
                @Input
                abstract ListProperty<String> getStrings()

                @OutputFile
                abstract RegularFileProperty getOutput()

                @TaskAction
                def action() {
                    def outputFile = output.get().asFile
                    outputFile.write(strings.get().join(","))
                }
            }

            tasks.register("myTask", MyTask) {
                strings.add(providers.gradleProperty("my").filter { it.contains("value") })
                output = layout.buildDirectory.file("myTask.txt")
            }
        """

        when:
        run 'myTask', "-Pmy=value1"
        then:
        executedAndNotSkipped(":myTask")
        file("build/myTask.txt").text == "value1"

        when:
        run 'myTask', "-Pmy=value1"
        then:
        skipped(":myTask")
        file("build/myTask.txt").text == "value1"

        when:
        fails('myTask', "-Pmy=trash")
        then:
        failure.assertHasErrorOutput("Type 'MyTask' property 'strings' doesn't have a configured value")

        when:
        fails('myTask')
        then:
        failure.assertHasErrorOutput("Type 'MyTask' property 'strings' doesn't have a configured value")

        verifyAll(receivedProblem) {
            severity == Severity.ERROR
            fqid == 'Gradle:Build Definition:Value not set'
            definition.id.displayName == 'Value not set'
            contextualLabel == "Type 'MyTask' property 'strings' doesn't have a configured value"
            details == "This property isn't marked as optional and its value is derived from Gradle property 'my', which has no value"
            definition.documentationLink.url == "https://docs.gradle.org/${distribution.version.version}/userguide/validation_problems.html#value_not_set"
            solutions == [
                "Make sure Gradle property 'my' has a value",
                "Mark property 'strings' as optional",
            ]
            additionalData.asMap == [
                'typeName' : 'MyTask',
                'propertyName' : 'strings',
            ]
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/25716")
    def "missing input value is reported with its source #sourceExpression as #inputType"() {
        enableProblemsApiCheck()

        given:
        String versionInput
        if (inputType == "Property") {
            versionInput = """
                @Input
                abstract Property<String> getVersion()

                MyTask() {
                    version.set(project.$sourceExpression)
                }
            """
        } else {
            versionInput = """
                @Input
                final Provider<String> version = project.$sourceExpression
            """
        }
        buildFile """
            abstract class MyTask extends DefaultTask {
                $versionInput

                @TaskAction
                def action() {}
            }

            tasks.register("myTask", MyTask)
        """

        when:
        fails 'myTask'

        then:
        failure.assertHasErrorOutput("Type 'MyTask' property 'version' doesn't have a configured value")
        verifyAll(receivedProblem) {
            details == "This property isn't marked as optional and its value is derived from $expectedSource, which has no value"
            solutions == [
                "Make sure $expectedSource has a value",
                "Mark property 'version' as optional",
            ]
        }

        where:
        sourceExpression                                  | expectedSource
        "providers.environmentVariable('ABC')"            | "environment variable 'ABC'"
        "providers.environmentVariable('ABC').map { it }" | "environment variable 'ABC'"
        "providers.systemProperty('abc')"                 | "system property 'abc'"
        "providers.gradleProperty('abc')"                 | "Gradle property 'abc'"
        combined:
        inputType << ["Property", "Provider"]
    }

    @Issue("https://github.com/gradle/gradle/issues/25716")
    def "missing input value is reported with its source when derived through other properties"() {
        enableProblemsApiCheck()

        buildFile """
            interface SomeExtension {
                Property<String> getSource()
            }

            abstract class MyTask extends DefaultTask {
                @Input
                abstract Property<String> getVersion()

                @TaskAction
                def action() {}
            }

            def custom = extensions.create('custom', SomeExtension)
            custom.source = providers.environmentVariable('ABC')

            tasks.register("myTask", MyTask) {
                version = custom.source
            }
        """

        when:
        fails 'myTask'

        then:
        verifyAll(receivedProblem) {
            details == "This property isn't marked as optional and its value is derived from environment variable 'ABC' (via extension 'custom' property 'source'), which has no value"
            solutions == [
                "Make sure environment variable 'ABC' has a value",
                "Mark property 'version' as optional",
            ]
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/25716")
    def "missing input value is reported with its sources when combined with orElse: #versionExpression"() {
        enableProblemsApiCheck()

        buildFile """
            interface SomeExtension {
                Property<String> getA()
                Property<String> getB()
            }

            abstract class MyTask extends DefaultTask {
                @Input
                abstract Property<String> getVersion()

                @TaskAction
                def action() {}
            }

            def custom = extensions.create('custom', SomeExtension)
            def env = providers.environmentVariable('ENV')
            def gp = providers.gradleProperty('gp')
            def sp = providers.systemProperty('sp')
            $setup

            tasks.register("myTask", MyTask) {
                version = $versionExpression
            }
        """

        when:
        fails 'myTask'

        then:
        def expectedVia = via.isEmpty() ? "" : " (via $via)"
        verifyAll(receivedProblem) {
            details == "This property isn't marked as optional and its value is derived from $origin$expectedVia, which has no value"
            solutions == [
                "Make sure $origin has a value",
                "Mark property 'version' as optional",
            ]
        }

        where:
        versionExpression                         | setup                           | origin                                                                       | via
        "env.orElse(gp)"                          | ""                              | "environment variable 'ENV' or Gradle property 'gp'"                         | ""
        "env.orElse(gp).orElse(sp)"               | ""                              | "environment variable 'ENV' or Gradle property 'gp' or system property 'sp'" | ""
        "env.orElse(gp.orElse(sp))"               | ""                              | "environment variable 'ENV' or Gradle property 'gp' or system property 'sp'" | ""
        "env.map { it }.orElse(gp.map { it })"    | ""                              | "environment variable 'ENV' or Gradle property 'gp'"                         | ""
        "env.orElse(providers.provider { null })" | ""                              | "environment variable 'ENV'"                                                 | ""
        "providers.provider { null }.orElse(env)" | ""                              | "environment variable 'ENV'"                                                 | ""
        "custom.a.orElse(env)"                    | ""                              | "extension 'custom' property 'a' or environment variable 'ENV'"              | ""
        "custom.a.orElse(gp)"                     | "custom.a = env"                | "environment variable 'ENV' or Gradle property 'gp'"                         | ""
        "custom.a"                                | "custom.a = env.orElse(gp)"     | "environment variable 'ENV' or Gradle property 'gp'"                         | "extension 'custom' property 'a'"
        "custom.a.orElse(custom.b)"               | "custom.a = env; custom.b = gp" | "environment variable 'ENV' or Gradle property 'gp'"                         | ""
        "custom.a.orElse(custom.b)"               | ""                              | "extension 'custom' property 'a' or extension 'custom' property 'b'"         | ""
        "env.orElse(custom.a)"                    | ""                              | "environment variable 'ENV' or extension 'custom' property 'a'"              | ""
    }

    def "filter is evaluated lazily"() {
        buildKotlinFile << """
            tasks.register("printer") {
                val someValue = objects.property<String>().convention("some value")
                doLast {
                    val filtered = someValue.filter { it.contains("value") }
                    someValue.set("trash")
                    println("filter: ${'$'}{filtered.getOrNull()}")
                }
            }
        """

        when:
        run 'printer'
        then:
        outputContains("filter: null")
    }

    def "circular evaluation of task property is detected"() {
        buildFile """
            abstract class MyTask extends DefaultTask {
                @Input
                abstract Property<String> getStringInput()

                @TaskAction
                def action() {
                    println("stringInput = \${stringInput.get()}")
                }
            }

            tasks.register("myTask", MyTask) {
                stringInput.convention("defaultValue")
                stringInput = $selfReference
            }
        """

        when:
        fails "myTask"

        then:
        failureCauseContains("Circular evaluation detected")

        where:
        selfReference                                 || _
        "stringInput"                                 || _
        "stringInput.map { it.capitalize() }"         || _
        "provider { stringInput.get().capitalize() }" || _
    }

    def "circular evaluation of standalone property is detected"() {
        buildFile """
            def prop = objects.property(String)
            prop.set(prop.map { "newValue" })

            println("prop = \${prop.get()}")

            tasks.register("myTask") {}
        """

        when:
        fails "myTask"

        then:
        failureCauseContains("Circular evaluation detected")
    }

    def "property follows Groovy truth when used as a boolean (#description)"() {
        given:
        buildFile """
            def prop = $factory
            $setup
            assert (prop ? 'truthy' : 'falsy') == '${expected ? 'truthy' : 'falsy'}'
            assert prop.asBoolean() == $expected
        """
        expectProviderTruthyDeprecation("property", 2)

        expect:
        succeeds()

        where:
        description        | factory                                | setup              | expected
        "no value"         | "objects.property(Boolean)"            | ""                 | false
        "Boolean true"     | "objects.property(Boolean)"            | "prop.set(true)"   | true
        "Boolean false"    | "objects.property(Boolean)"            | "prop.set(false)"  | false
        "empty String"     | "objects.property(String)"             | "prop.set('')"     | false
        "non-empty String" | "objects.property(String)"             | "prop.set('x')"    | true
        "zero Integer"     | "objects.property(Integer)"            | "prop.set(0)"      | false
        "non-zero Integer" | "objects.property(Integer)"            | "prop.set(1)"      | true
        "empty List"       | "objects.listProperty(Integer)"        | "prop.set([])"     | false
        "non-empty List"   | "objects.listProperty(Integer)"        | "prop.set([1])"    | true
        "empty Map"        | "objects.mapProperty(String, Integer)" | "prop.set([:])"    | false
        "non-empty Map"    | "objects.mapProperty(String, Integer)" | "prop.set([a: 1])" | true
    }

    def "property follows custom Groovy truth even from a @CompileStatic caller (#description)"() {
        given:
        buildFile """
            import groovy.transform.CompileStatic

            @CompileStatic
            class StaticTruth {
                static boolean coerce(Provider<?> prop) {
                    return prop ? true : false
                }
            }

            def prop = $factory
            $setup
            assert StaticTruth.coerce(prop) == $expected
        """
        expectProviderTruthyDeprecation("property")

        expect:
        succeeds()

        where:
        description        | factory                                | setup              | expected
        "no value"         | "objects.property(Boolean)"            | ""                 | false
        "Boolean true"     | "objects.property(Boolean)"            | "prop.set(true)"   | true
        "Boolean false"    | "objects.property(Boolean)"            | "prop.set(false)"  | false
        "empty String"     | "objects.property(String)"             | "prop.set('')"     | false
        "non-empty String" | "objects.property(String)"             | "prop.set('x')"    | true
        "empty List"       | "objects.listProperty(Integer)"        | "prop.set([])"     | false
        "non-empty List"   | "objects.listProperty(Integer)"        | "prop.set([1])"    | true
    }

    def "logs deprecation message when #providerOrProperty used as boolean"() {
        given:
        buildFile """
            assert $expression : ${expression}.getOrNull()
        """
        expectProviderTruthyDeprecation(providerOrProperty)

        expect:
        succeeds()

        where:
        providerOrProperty  | expression
        "provider"          | "providers.provider { true }"
        "property"          | "objects.property(Boolean).value(true)"
    }

    private void expectProviderTruthyDeprecation(String providerOrProperty, int times = 1) {
        def message = "Using a `${providerOrProperty.capitalize()}` where a `boolean` is expected should be avoided. " +
            "This behavior has been deprecated. " +
            "This will fail with an error in Gradle 11. " +
            "If evaluating this $providerOrProperty is intentional, do so explicitly via `get()` or `getOrNull()`."
        times.times {
            executer.expectDeprecationWarning(ExpectedDeprecationWarning.withMessage(message))
        }
    }
}
