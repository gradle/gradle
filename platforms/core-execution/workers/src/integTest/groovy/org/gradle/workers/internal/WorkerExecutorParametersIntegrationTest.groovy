/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.workers.internal

import org.gradle.api.services.BuildServiceParameters
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.modes.ToBeFixedForConfigurationCache
import spock.lang.Issue

import java.util.concurrent.atomic.AtomicInteger

import static org.gradle.workers.fixtures.WorkerExecutorFixture.ISOLATION_MODES

class WorkerExecutorParametersIntegrationTest extends AbstractIntegrationSpec {
    def setup() {
        buildFile << """
            import org.gradle.workers.WorkerExecutor

            class ParameterTask extends DefaultTask {
                private final WorkerExecutor workerExecutor

                @Internal
                String isolationMode
                @Internal
                Closure paramConfig

                @Inject
                ParameterTask(WorkerExecutor workerExecutor) {
                    this.workerExecutor = workerExecutor
                }

                @TaskAction
                void doWork() {
                    def parameterAction = paramConfig != null ? paramConfig : {}
                    workerExecutor."\${isolationMode}"().submit(ParameterWorkAction.class, parameterAction)
                }

                void parameters(Closure closure) {
                    paramConfig = closure
                }
            }
        """
    }

    def "can provide named parameters with isolation mode #isolationMode"() {
        buildFile << """
            interface Foo extends Named { }
            ext.testObject = objects.named(Foo.class, "bar")

            ${parameterWorkAction('Named', 'println parameters.testParam.name', true)}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                def namedParam = testObject
                parameters {
                    testParam = namedParam
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide property parameters with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('Property<String>', 'println parameters.testParam.get()')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam.set("bar")
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    @Issue("https://github.com/gradle/gradle/issues/34704")
    def "can set unset property parameters with isolation mode #isolationMode"() {
        buildFile """
            ${parameterWorkAction('Property<String>', 'parameters.testParam.set("bar"); println("testParam = " + parameters.testParam.get())')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("testParam = bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    @Issue("https://github.com/gradle/gradle/issues/34704")
    def "keeps declared types of unset property parameters with isolation mode #isolationMode"() {
        buildFile """
            interface Greeting {
                String getText()
            }

            import org.gradle.workers.WorkAction
            import org.gradle.workers.WorkParameters

            interface TestParameters extends WorkParameters {
                Property<Greeting> getGreeting()
                ListProperty<Greeting> getGreetings()
                MapProperty<String, Greeting> getGreetingsByName()
            }

            abstract class ParameterWorkAction implements WorkAction<TestParameters> {
                @Inject
                abstract ObjectFactory getObjects()

                void execute() {
                    Greeting hello = { "hello" } as Greeting
                    parameters.greeting.set(hello)
                    parameters.greetings.add(hello)
                    parameters.greetingsByName.put("en", hello)
                    // Typed properties reject providers with a less specific element type
                    def greeting = objects.property(Greeting).value(parameters.greeting)
                    def greetings = objects.listProperty(Greeting).value(parameters.greetings)
                    def greetingsByName = objects.mapProperty(String, Greeting).value(parameters.greetingsByName)
                    println("greeting = " + greeting.get().text)
                    println("greetings = " + greetings.get()*.text)
                    println("greetingsByName = " + greetingsByName.get().collectEntries { k, v -> [k, v.text] })
                }
            }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("greeting = hello")
        outputContains("greetings = [hello]")
        outputContains("greetingsByName = [en:hello]")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide #elementType array property parameters with isolation mode #isolationMode"() {
        buildFile """
            import org.gradle.workers.WorkAction
            import org.gradle.workers.WorkParameters

            interface TestParameters extends WorkParameters {
                Property<${elementType}[]> getValue()
                Property<${elementType}[]> getUnset()
                ListProperty<${elementType}[]> getList()
            }

            abstract class ParameterWorkAction implements WorkAction<TestParameters> {
                void execute() {
                    parameters.unset.set(parameters.value)
                    println("value = " + parameters.value.get().toList() + " of " + parameters.value.get().class.simpleName)
                    println("unset = " + parameters.unset.get().toList())
                    println("list = " + parameters.list.get()*.toList())
                }
            }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    value.set(${value})
                    list.add(${value})
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("value = [1, 2] of ${elementType}[]")
        outputContains("unset = [1, 2]")
        outputContains("list = [[1, 2]]")

        where:
        isolationMode << ISOLATION_MODES
        combined:
        elementType | value
        "String"    | "['1', '2'] as String[]"
        "int"       | "[1, 2] as int[]"
    }

    def "can provide file collection parameters with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('ConfigurableFileCollection', 'parameters.testParam.files.each { println it.name }')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam.from("bar")
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide array parameters with isolation mode #isolationMode"() {
        buildFile << """
            ext.testObject = ["foo", "bar"] as String[]

            ${parameterWorkAction('String[]', 'println "param = " + Arrays.asList(parameters.testParam)', true) }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                def arrayParam = testObject
                parameters {
                    testParam = arrayParam
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("param = [foo, bar]")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide zero-length array parameters with isolation mode #isolationMode"() {
        buildFile << """
            ext.testObject = [] as String[]

            ${parameterWorkAction('String[]', 'println "param = " + Arrays.asList(parameters.testParam)', true) }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                def arrayParam = testObject
                parameters {
                    testParam = arrayParam
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("param = []")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide list property parameters with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('ListProperty<String>', 'println parameters.testParam.get().join(",")') }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam.add("foo")
                    testParam.add("bar")
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("foo,bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide set property parameters with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('SetProperty<String>', 'println parameters.testParam.get().join(",")') }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam.add("foo")
                    testParam.add("bar")
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("foo,bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide map property parameters with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('MapProperty<String, String>', 'println parameters.testParam.get().collect { it.key + ":" + it.value }.join(",")') }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam.put("foo", "bar")
                    testParam.put("bar", "baz")
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("foo:bar,bar:baz")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide a Properties object with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('Properties', 'println parameters.testParam.collect { it.key + ":" + it.value }.join(",")', true) }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam = new Properties()
                    testParam.setProperty("foo", "bar")
                    testParam.setProperty("bar", "baz")
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("bar:baz,foo:bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide file property parameters with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('RegularFileProperty', 'println parameters.testParam.get().getAsFile().name')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam.set(new File("bar"))
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide directory property parameters with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('DirectoryProperty', 'println parameters.testParam.get().getAsFile().name')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam.set(new File("bar"))
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    @Issue("https://github.com/gradle/gradle/issues/34667")
    def "can provide object property with #valueType value with isolation mode #isolationMode"(def isolationMode, String valueType, String value, String expectedOutput) {
        buildFile """
            ${parameterWorkAction('Property<Object>', 'println parameters.testParam.get()')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                def value = $value
                parameters {
                    testParam.set(value)
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains(expectedOutput)

        where:
        [isolationMode, valueType, value, expectedOutput] << [ISOLATION_MODES, [
            ["String", "'some string'", "some string"],
            ["List", "['a'] as List<String>", "[a]"],
            ["Set", "['a'] as Set<String>", "[a]"],
            ["Map", "[a: 'b'] as Map<String, String>", "[a:b]"],
            ["Directory", "layout.projectDirectory.dir('foo')", File.separator + "foo"],
            ["RegularFile", "layout.projectDirectory.file('foo')", File.separator + "foo"],
        ]].combinations { mode, valueData ->
            [mode] + valueData
        }
    }

    @Issue("https://github.com/gradle/gradle/issues/34667")
    def "can provide file system location property with #valueType value with isolation mode #isolationMode"() {
        buildFile """
            ${parameterWorkAction('Property<FileSystemLocation>', 'println(parameters.testParam.get().asFile)')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                def value = $value
                parameters {
                    testParam.set(value)
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains(File.separator + "foo")

        where:
        isolationMode << ISOLATION_MODES

        combined:
        valueType     | value
        "Directory"   | "layout.projectDirectory.dir('foo')"
        "RegularFile" | "layout.projectDirectory.file('foo')"
    }

    @Issue("https://github.com/gradle/gradle/issues/34667")
    def "can provide managed object property with #valueType value with isolation mode #isolationMode"(def isolationMode, String valueType, String value, String expectedOutput) {
        buildFile """
            interface MyManagedObject {
                Property<Object> getValue()
            }

            ${parameterWorkAction('Property<MyManagedObject>', 'println parameters.testParam.get().value.get()')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                def value = objects.newInstance(MyManagedObject).tap { value = $value }
                parameters {
                    testParam.set(value)
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains(expectedOutput)

        where:
        [isolationMode, valueType, value, expectedOutput] << [ISOLATION_MODES, [
            ["String", "'some string'", "some string"],
            ["List", "['a'] as List<String>", "[a]"],
            ["Set", "['a'] as Set<String>", "[a]"],
            ["Map", "[a: 'b'] as Map<String, String>", "[a:b]"],
            ["Directory", "layout.projectDirectory.dir('foo')", File.separator + "foo"],
            ["RegularFile", "layout.projectDirectory.file('foo')", File.separator + "foo"],
        ]].combinations { mode, valueData ->
            [mode] + valueData
        }
    }

    def "can provide build service parameters with isolation mode #isolationMode"() {
        buildFile << """
            import ${BuildServiceParameters.name}
            import ${AtomicInteger.name}

            ${parameterWorkAction('Property<CountingService>', 'println "value = " + parameters.testParam.get().increment()')}

            abstract class CountingService implements BuildService<BuildServiceParameters.None> {
                private final value = new AtomicInteger()

                int increment() {
                    def value = value.incrementAndGet()
                    println("service: value is \${value}")
                    return value
                }
            }

            def countingService = gradle.sharedServices.registerIfAbsent("counting", CountingService) { }

            task runWork(type: ParameterTask) {
                isolationMode = '${isolationMode}'
                parameters {
                    testParam.set(countingService)
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("service: value is 1")
        outputContains("value = 1")

        where:
        // TODO - this should work with classloader isolation too
        isolationMode << ['noIsolation']
    }

    def "can provide managed object parameters with isolation mode #isolationMode"() {
        file('buildSrc/src/main/java').createDir()
        file('buildSrc/src/main/java/SomeExtension.java').text = """
            public interface SomeExtension {
                String getValue();
                void setValue(String value);
            }
        """

        buildFile << """
            import org.gradle.internal.instantiation.InstantiatorFactory

            ext.testObject = getServices().get(InstantiatorFactory.class).inject().newInstance(SomeExtension)
            ext.testObject.value = "bar"

            ${parameterWorkAction('SomeExtension', 'println parameters.testParam.value', true) }

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                def objectParam = testObject
                parameters {
                    testParam = objectParam
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("bar")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can provide a null parameter with isolation mode #isolationMode"() {
        buildFile << """
            ${parameterWorkAction('String', 'println "testParam is " + parameters.testParam', true)}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    testParam = null
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("testParam is null")

        where:
        isolationMode << ISOLATION_MODES
    }

    def "can use a work action with a None parameter and isolation mode #isolationMode"() {
        buildFile << """
            ${noneParameterWorkAction('println "there is no parameter"')}

            task runWork(type: ParameterTask) {
                isolationMode = ${isolationMode}
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("there is no parameter")

        where:
        isolationMode << ISOLATION_MODES
    }

    @Issue("https://github.com/gradle/gradle/issues/30182")
    def "can access None parameters in a work action with isolation mode #isolationMode"() {
        buildFile << """
            ${noneParameterWorkAction('println "parameters: " + getParameters()')}

            tasks.register("runWork", ParameterTask) {
                isolationMode = ${isolationMode}
                parameters {
                    println("Configure closure parameters: " + it)
                }
            }
        """

        when:
        succeeds("runWork")

        then:
        outputContains("Configure closure parameters: WorkParameters.None")
        outputContains("parameters: WorkParameters.None")

        where:
        isolationMode << ISOLATION_MODES
    }

    @Issue("https://github.com/gradle/gradle/issues/28667")
    @ToBeFixedForConfigurationCache(because = "finalizeValueOnRead is not preserved when a task property is restored from the configuration cache", issue = "https://github.com/gradle/gradle/issues/36710")
    def "submitting work finalizes upstream property marked finalizeValueOnRead with isolation mode #isolationMode"() {
        file("file1.txt").text = "one"
        file("file2.txt").text = "two"
        buildFile << """
            interface ReadFileParameters extends WorkParameters {
                RegularFileProperty getFile()
            }

            abstract class ReadFile implements WorkAction<ReadFileParameters> {
                void execute() {
                    println("read = " + parameters.file.get().asFile.text)
                }
            }

            abstract class ReadFileTask extends DefaultTask {
                @Internal
                abstract RegularFileProperty getSource()

                @Internal
                abstract RegularFileProperty getReplacement()

                @Inject
                abstract WorkerExecutor getWorkerExecutor()

                @TaskAction
                void run() {
                    def source = source
                    workerExecutor.${isolationMode}().submit(ReadFile) { it.file.set(source) }
                    workerExecutor.await()

                    source.set(replacement)
                    println("property changed to " + source.get().asFile.name)
                }
            }

            tasks.register("readFile", ReadFileTask) {
                source.convention(layout.projectDirectory.file("file1.txt"))
                source.finalizeValueOnRead()
                replacement.set(layout.projectDirectory.file("file2.txt"))
            }
        """

        when:
        fails("readFile")

        then:
        outputContains("read = one")
        failure.assertHasCause("The value for task ':readFile' property 'source' is final and cannot be changed any further.")

        where:
        isolationMode << ISOLATION_MODES
    }

    String parameterWorkAction(String type, String action, boolean requiresSetter = false) {
        return """
            import org.gradle.workers.WorkAction
            import org.gradle.workers.WorkParameters

            interface TestParameters extends WorkParameters {
                ${type} getTestParam();
                ${-> requiresSetter ? "void setTestParam(${type} testParam);" : ''}
            }

            abstract class ParameterWorkAction implements WorkAction<TestParameters> {
                void execute() {
                    ${action}
                }
            }
        """
    }

    String noneParameterWorkAction(String action) {
        return """
            import org.gradle.workers.WorkAction
            import org.gradle.workers.WorkParameters

            abstract class ParameterWorkAction implements WorkAction<WorkParameters.None> {
                void execute() {
                    ${action}
                }
            }
        """
    }
}

