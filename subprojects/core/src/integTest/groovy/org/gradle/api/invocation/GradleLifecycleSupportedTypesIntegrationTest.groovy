/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.api.invocation

import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.model.ObjectFactory
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.internal.event.ListenerManager
import org.gradle.process.ExecOperations
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import org.gradle.tooling.provider.model.ToolingModelBuilderRegistry
import org.slf4j.Logger
import spock.lang.Issue

import javax.inject.Inject
import java.nio.charset.Charset
import java.util.logging.Level

class GradleLifecycleSupportedTypesIntegrationTest extends AbstractIntegrationSpec {

    def "lifecycle action can carry instances of #type"() {
        given:
        settingsFile << """
            import java.util.concurrent.*

            class SomeBean {
                ${type} value
            }

            enum SomeEnum {
                One, Two
            }

            def configureGradleLifecycle() {
                SomeBean bean = new SomeBean()
                ${type} value = ${reference}
                bean.value = ${reference}
                gradle.lifecycle.beforeProject {
                    println "this.value = " + value
                    println "bean.value = " + bean.value
                }
            }

            configureGradleLifecycle()
        """
        def expected = output instanceof Closure ? output.call(testDirectory) : output

        when:
        succeeds 'help'

        then:
        outputContains("this.value = ${expected}")
        outputContains("bean.value = ${expected}")

        where:
        type                                 | reference                                 | output
        String.name                          | "'value'"                                 | "value"
        String.name                          | "null"                                    | "null"
        Boolean.name                         | "true"                                    | "true"
        boolean.name                         | "true"                                    | "true"
        Character.name                       | "'a'"                                     | "a"
        char.name                            | "'a'"                                     | "a"
        Byte.name                            | "12"                                      | "12"
        byte.name                            | "12"                                      | "12"
        Short.name                           | "12"                                      | "12"
        short.name                           | "12"                                      | "12"
        Integer.name                         | "12"                                      | "12"
        int.name                             | "12"                                      | "12"
        Long.name                            | "12"                                      | "12"
        long.name                            | "12"                                      | "12"
        Float.name                           | "12.1"                                    | "12.1"
        float.name                           | "12.1"                                    | "12.1"
        Double.name                          | "12.1"                                    | "12.1"
        double.name                          | "12.1"                                    | "12.1"
        Class.name                           | "SomeBean"                                | "class SomeBean"
        URL.name                             | "new URL('https://gradle.org/')"          | "https://gradle.org/"
        URI.name                             | "URI.create('https://gradle.org/')"       | "https://gradle.org/"
        Level.name                           | "${Level.name}.INFO"                      | "INFO"
        Charset.name                         | "${Charset.name}.forName('UTF-8')"        | "UTF-8"
        "SomeEnum"                           | "SomeEnum.Two"                            | "Two"
        "SomeEnum[]"                         | "[SomeEnum.Two] as SomeEnum[]"            | "[Two]"
        "List<String>"                       | "['a', 'b', 'c']"                         | "[a, b, c]"
        "ArrayList<String>"                  | "['a', 'b', 'c'] as ArrayList"            | "[a, b, c]"
        "LinkedList<String>"                 | "['a', 'b', 'c'] as LinkedList"           | "[a, b, c]"
        "CopyOnWriteArrayList<String>"       | "['a', 'b', 'c'] as CopyOnWriteArrayList" | "[a, b, c]"
        "Set<String>"                        | "['a', 'b', 'c'] as Set"                  | "[a, b, c]"
        "HashSet<String>"                    | "['a', 'b', 'c'] as HashSet"              | "[a, b, c]"
        "LinkedHashSet<String>"              | "['a', 'b', 'c'] as LinkedHashSet"        | "[a, b, c]"
        "CopyOnWriteArraySet<String>"        | "['a', 'b', 'c'] as CopyOnWriteArraySet"  | "[a, b, c]"
        "TreeSet<String>"                    | "['a', 'b', 'c'] as TreeSet"              | "[a, b, c]"
        "EnumSet<SomeEnum>"                  | "EnumSet.of(SomeEnum.Two)"                | "[Two]"
        "Map<String, Integer>"               | "[a: 1, b: 2]"                            | "[a:1, b:2]"
        "HashMap<String, Integer>"           | "new HashMap([a: 1, b: 2])"               | "[a:1, b:2]"
        "LinkedHashMap<String, Integer>"     | "new LinkedHashMap([a: 1, b: 2])"         | "[a:1, b:2]"
        "TreeMap<String, Integer>"           | "new TreeMap([a: 1, b: 2])"               | "[a:1, b:2]"
        "TreeMap<String, Integer>"           | treeMapWithComparator()                   | "[b:2, a:1]"
        "ConcurrentHashMap<String, Integer>" | "new ConcurrentHashMap([a: 1, b: 2])"     | "[a:1, b:2]"
        "EnumMap<SomeEnum, String>"          | enumMapToString()                         | "[One:one, Two:two]"
        "ArrayDeque<String>"                 | "['a', 'b', 'c'] as ArrayDeque"           | "[a, b, c]"
        "byte[]"                             | "[Byte.MIN_VALUE, Byte.MAX_VALUE]"        | "[-128, 127]"
        "short[]"                            | "[Short.MIN_VALUE, Short.MAX_VALUE]"      | "[-32768, 32767]"
        "int[]"                              | integerArray()                            | "[-2147483648, 2147483647]"
        "long[]"                             | "[Long.MIN_VALUE, Long.MAX_VALUE]"        | "[-9223372036854775808, 9223372036854775807]"
        "float[]"                            | floatArray()                              | "[1.4E-45, NaN, 3.4028235E38]"
        "double[]"                           | doubleArray()                             | "[4.9E-324, NaN, 1.7976931348623157E308]"
        "boolean[]"                          | "[true, false]"                           | "[true, false]"
        "char[]"                             | "['a', 'b', 'c']"                         | "abc"
        "Directory"                          | "layout.rootDirectory.dir('foo')"         | { it.file("foo") }
        "RegularFile"                        | "layout.rootDirectory.file('bar.txt')"    | { it.file("bar.txt") }
    }

    def "lifecycle action can carry service of type #type"() {
        settingsFile << """
            class SomeBean {
                ${type} value
            }

            def configureGradleLifecycle() {
                SomeBean bean = new SomeBean()
                ${type} value
                value = ${reference}
                bean.value = ${reference}
                gradle.lifecycle.beforeProject {
                    value.${invocation}
                    bean.value.${invocation}
                }
            }

            configureGradleLifecycle()
        """

        when:
        succeeds 'help'

        then:
        noExceptionThrown()

        where:
        type                             | reference                                           | invocation
        Logger.name                      | "logger"                                            | "info('hi')"
        ObjectFactory.name               | "services.get(${ObjectFactory.name})"               | "newInstance(SomeBean)"
        ToolingModelBuilderRegistry.name | "services.get(${ToolingModelBuilderRegistry.name})" | "toString()"
        FileSystemOperations.name        | "services.get(${FileSystemOperations.name})"        | "toString()"
        ArchiveOperations.name           | "services.get(${ArchiveOperations.name})"           | "toString()"
        ExecOperations.name              | "services.get(${ExecOperations.name})"              | "toString()"
        ListenerManager.name             | "services.get(${ListenerManager.name})"             | "toString()"
    }

    def "lifecycle action can carry provider of type #type"() {
        settingsFile << """
            import ${Inject.name}

            class SomeBean {
                ${type} value
            }

            def configureGradleLifecycle() {
                def objects = services.get(${ObjectFactory.name})
                SomeBean bean = objects.newInstance(SomeBean)

                ${type} value
                value = ${reference}
                bean.value = ${reference}

                gradle.lifecycle.beforeProject {
                    println "this.value = " + value.getOrNull()
                    println "bean.value = " + bean.value.getOrNull()
                }
            }

            configureGradleLifecycle()
        """

        when:
        succeeds 'help'

        then:
        outputContains("this.value = ${output}")
        outputContains("bean.value = ${output}")

        where:
        type               | reference                                 | output
        "Provider<String>" | "providers.provider { 'value' }"          | "value"
        "Provider<String>" | "providers.provider { null }"             | "null"
        "Provider<String>" | "objects.property(String).value('value')" | "value"
        "Provider<String>" | "objects.property(String)"                | "null"
    }

    def "lifecycle action can carry property of type #type"() {
        settingsFile << """
            import ${Inject.name}

            class SomeBean {
                @Internal
                final ${type} value

                @Inject
                SomeBean(ObjectFactory objects) {
                    value = ${factory}
                }
            }

            def configureGradleLifecycle() {
                def objects = services.get(${ObjectFactory.name})

                SomeBean bean = objects.newInstance(SomeBean)
                ${type} value = ${factory}
                value.set(${reference})
                bean.value = ${reference}

                gradle.lifecycle.beforeProject {
                    println "this.value = " + value.getOrNull()
                    println "bean.value = " + bean.value.getOrNull()
                }
            }

            configureGradleLifecycle()
        """

        when:
        succeeds 'help'

        then:
        def expected = output instanceof File ? file(output.path) : output
        outputContains("this.value = ${expected}")
        outputContains("bean.value = ${expected}")

        where:
        type                          | factory                               | reference            | output
        "Property<String>"            | "objects.property(String)"            | "'value'"            | "value"
        "Property<String>"            | "objects.property(String)"            | "(String) null"      | "null"
        "DirectoryProperty"           | "objects.directoryProperty()"         | "file('abc')"        | new File('abc')
        "DirectoryProperty"           | "objects.directoryProperty()"         | "(File) null"        | "null"
        "RegularFileProperty"         | "objects.fileProperty()"              | "file('abc')"        | new File('abc')
        "RegularFileProperty"         | "objects.fileProperty()"              | "(File) null"        | "null"
        "ListProperty<String>"        | "objects.listProperty(String)"        | "[]"                 | "[]"
        "ListProperty<String>"        | "objects.listProperty(String)"        | "['abc']"            | ['abc']
        "ListProperty<String>"        | "objects.listProperty(String)"        | "(Iterable) null"    | "null"
        "SetProperty<String>"         | "objects.setProperty(String)"         | "[]"                 | "[]"
        "SetProperty<String>"         | "objects.setProperty(String)"         | "['abc']"            | ['abc']
        "SetProperty<String>"         | "objects.setProperty(String)"         | "(Iterable) null"    | "null"
        "MapProperty<String, String>" | "objects.mapProperty(String, String)" | "[:]"                | [:]
        "MapProperty<String, String>" | "objects.mapProperty(String, String)" | "['abc': 'def']"     | ['abc': 'def']
        "MapProperty<String, String>" | "objects.mapProperty(String, String)" | "(Map) null"         | "null"
        "Property<$Level.name>"       | "objects.property($Level.name)"       | "${Level.name}.INFO" | "INFO"
    }

    @Issue("https://github.com/gradle/gradle/issues/36229")
    def "lifecycle action can carry property set from #description"() {
        given:
        createDirs("a", "b")
        setup(this)
        settingsFile """
            interface SomeExtension {
                Property<String> getValue()
            }

            def configureGradleLifecycle() {
                def extension = extensions.create("someExtension", SomeExtension)
                extension.value.set(${reference})
                gradle.lifecycle.beforeProject { project ->
                    println "\${project.path} value = " + extension.value.getOrNull()
                }
            }

            configureGradleLifecycle()

            include("a", "b")
        """

        when:
        succeeds "help"

        then:
        outputContains(": value = ${expectedOutput}")
        outputContains(":a value = ${expectedOutput}")
        outputContains(":b value = ${expectedOutput}")

        where:
        description                  | setup                                                                     | reference                                                               | expectedOutput
        "environment variable"       | { it.executer.withEnvironmentVars(SOME_VARIABLE: "from-env") }            | "providers.environmentVariable('SOME_VARIABLE')"                        | "from-env"
        "unset environment variable" | {}                                                                        | "providers.environmentVariable('UNSET_VARIABLE').orElse('fallback')"    | "fallback"
        "system property"            | { it.executer.withArgument("-Dsome.property=from-system-property") }      | "providers.systemProperty('some.property')"                             | "from-system-property"
        "mapped system property"     | { it.executer.withArgument("-Dsome.property=from-system-property") }      | "providers.systemProperty('some.property').map { it.toUpperCase() }"    | "FROM-SYSTEM-PROPERTY"
        "file contents"              | { it.file("value.txt").text = "from-file" }                               | "providers.fileContents(layout.rootDirectory.file('value.txt')).asText" | "from-file"
    }

    @Issue("https://github.com/gradle/gradle/issues/36229")
    def "value source carried by lifecycle action is obtained once for all projects"() {
        given:
        createDirs("a", "b")
        settingsFile """
            import org.gradle.api.provider.ValueSourceParameters

            abstract class SomeValueSource implements ValueSource<String, ValueSourceParameters.None> {
                String obtain() {
                    println "obtaining value"
                    "value"
                }
            }

            def configureGradleLifecycle() {
                def value = providers.of(SomeValueSource) {}
                gradle.lifecycle.beforeProject { project ->
                    println "\${project.path} value = " + value.get()
                }
            }

            configureGradleLifecycle()

            include("a", "b")
        """

        when:
        succeeds "help"

        then:
        outputContains(": value = value")
        outputContains(":a value = value")
        outputContains(":b value = value")
        output.count("obtaining value") == 1
    }

    @Issue("https://github.com/gradle/gradle/issues/36229")
    def "parameters of value source carried by lifecycle action are read once for all projects"() {
        given:
        createDirs("a", "b")
        settingsFile """
            import org.gradle.api.provider.ValueSourceParameters

            abstract class NameValueSource implements ValueSource<String, ValueSourceParameters.None> {
                String obtain() {
                    println "obtaining name"
                    System.getProperty("some.property")
                }
            }

            interface GreetingParameters extends ValueSourceParameters {
                Property<String> getName()
            }

            abstract class GreetingValueSource implements ValueSource<String, GreetingParameters> {
                String obtain() {
                    println "obtaining greeting"
                    "hello " + parameters.name.get()
                }
            }

            def configureGradleLifecycle() {
                def value = providers.of(GreetingValueSource) {
                    parameters.name = providers.of(NameValueSource) {}
                }
                gradle.lifecycle.beforeProject { project ->
                    println "\${project.path} value = " + value.get()
                }
            }

            configureGradleLifecycle()

            include("a", "b")
        """

        when:
        succeeds "help", "-Dsome.property=world"

        then:
        outputContains(": value = hello world")
        outputContains(":a value = hello world")
        outputContains(":b value = hello world")
        output.count("obtaining greeting") == 1
        output.count("obtaining name") == 1
    }

    @Issue("https://github.com/gradle/gradle/issues/36229")
    def "each project gets its own copy of the value obtained from a value source carried by lifecycle action"() {
        given:
        createDirs("a", "b")
        settingsFile """
            import org.gradle.api.provider.ValueSourceParameters

            abstract class ListValueSource implements ValueSource<List<String>, ValueSourceParameters.None> {
                List<String> obtain() {
                    println "obtaining value"
                    ["settings"]
                }
            }

            def configureGradleLifecycle() {
                def value = providers.of(ListValueSource) {}
                gradle.lifecycle.beforeProject { project ->
                    def list = value.get()
                    list.add(project.path)
                    println "\${project.path} value = " + list
                    println "\${project.path} same instance = " + value.get().is(list)
                }
            }

            configureGradleLifecycle()

            include("a", "b")
        """

        when:
        succeeds "help"

        then:
        outputContains(": value = [settings, :]")
        outputContains(":a value = [settings, :a]")
        outputContains(":b value = [settings, :b]")
        output.count("same instance = true") == 3
        output.count("obtaining value") == 1
    }

    @Issue("https://github.com/gradle/gradle/issues/36229")
    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "controls the configuration cache explicitly")
    def "tasks of each project get their own copy of the value carried by lifecycle action with #cacheFlag"() {
        given:
        createDirs("a", "b")
        settingsFile """
            import org.gradle.api.provider.ValueSourceParameters

            abstract class ListValueSource implements ValueSource<List<String>, ValueSourceParameters.None> {
                List<String> obtain() { ["settings"] }
            }

            def configureGradleLifecycle() {
                def value = providers.of(ListValueSource) {}
                gradle.lifecycle.beforeProject { project ->
                    project.tasks.register("mutate") {
                        doLast {
                            value.get().add(path)
                            println "\${path} value = " + value.get()
                        }
                    }
                }
            }

            configureGradleLifecycle()

            include("a", "b")
        """

        when:
        succeeds "mutate", cacheFlag, "--max-workers=1"

        then:
        outputContains(":mutate value = [settings, :mutate]")
        outputContains(":a:mutate value = [settings, :a:mutate]")
        outputContains(":b:mutate value = [settings, :b:mutate]")

        where:
        cacheFlag << ["--configuration-cache", "--no-configuration-cache"]
    }

    @Issue("https://github.com/gradle/gradle/issues/36229")
    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "controls the configuration cache explicitly")
    def "value source carried by lifecycle action to a task is not a configuration input"() {
        given:
        def configurationCache = new ConfigurationCacheFixture(this)
        createDirs("a", "b")
        settingsFile """
            def configureGradleLifecycle() {
                def value = providers.systemProperty('some.property')
                gradle.lifecycle.beforeProject { project ->
                    project.tasks.register("printValue") {
                        doLast {
                            println "\${path} value = " + value.get()
                        }
                    }
                }
            }

            configureGradleLifecycle()

            include("a", "b")
        """

        when:
        succeeds "printValue", "--configuration-cache", "-Dsome.property=one"

        then:
        configurationCache.assertStateStored()
        outputContains(":printValue value = one")
        outputContains(":a:printValue value = one")
        outputContains(":b:printValue value = one")

        when:
        succeeds "printValue", "--configuration-cache", "-Dsome.property=two"

        then:
        configurationCache.assertStateLoaded()
        outputContains(":printValue value = two")
        outputContains(":a:printValue value = two")
        outputContains(":b:printValue value = two")
    }

    @Issue("https://github.com/gradle/gradle/issues/36229")
    @Requires(value = TestExecutionPreconditions.NotConfigCached, reason = "controls the configuration cache explicitly")
    def "value source carried by lifecycle action is a configuration input when read at configuration time"() {
        given:
        def configurationCache = new ConfigurationCacheFixture(this)
        createDirs("a", "b")
        settingsFile """
            def configureGradleLifecycle() {
                def value = providers.systemProperty('some.property')
                gradle.lifecycle.beforeProject { project ->
                    println "\${project.path} configured with " + value.get()
                    project.tasks.register("printValue") {
                        doLast {
                            println "\${path} value = " + value.get()
                        }
                    }
                }
            }

            configureGradleLifecycle()

            include("a", "b")
        """

        when:
        succeeds "printValue", "--configuration-cache", "-Dsome.property=one"

        then:
        configurationCache.assertStateStored()
        outputContains(":a configured with one")
        outputContains(":a:printValue value = one")

        when:
        succeeds "printValue", "--configuration-cache", "-Dsome.property=one"

        then:
        configurationCache.assertStateLoaded()
        outputContains(":a:printValue value = one")

        when:
        succeeds "printValue", "--configuration-cache", "-Dsome.property=two"

        then:
        configurationCache.assertStateRecreated {
            systemPropertyChanged("some.property")
        }
        outputContains(":a configured with two")
        outputContains(":a:printValue value = two")
    }

    private String integerArray() {
        "[Integer.MIN_VALUE, Integer.MAX_VALUE]"
    }

    private String floatArray() {
        "[Float.MIN_VALUE, Float.NaN, Float.MAX_VALUE]"
    }

    private String doubleArray() {
        "[Double.MIN_VALUE, Double.NaN, Double.MAX_VALUE]"
    }

    private String enumMapToString() {
        "new EnumMap([(SomeEnum.One): 'one', (SomeEnum.Two): 'two'])"
    }

    private String treeMapWithComparator() {
        "new TreeMap({ x, y -> y.compareTo(x) }).tap { putAll([a: 1, b: 2]) }"
    }
}
