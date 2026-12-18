/*
 * Copyright 2023 the original author or authors.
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

import spock.lang.Issue

import static org.gradle.integtests.fixtures.executer.GradleContextualExecuter.configCache

class GroovyPropertyAssignmentIntegrationTest extends AbstractProviderOperatorIntegrationTest {
    def "eager object properties assignment for #description"() {
        def inputDeclaration = "$inputType input"
        groovyBuildFile(inputDeclaration, inputValue, "=")

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        //  Note that cases here (and, often, the expectations) should match the lazy alternatives in the test below
        description                                     | inputType  | inputValue                               | expectedResult
        "T = null"                                      | "MyObject" | 'null'                                   | "null"
        "T = T"                                         | "MyObject" | 'new MyObject("hello")'                  | "hello"
        "T = Provider<T>"                               | "MyObject" | 'provider { new MyObject("hello") }'     | unsupportedWithCause("Cannot cast object")
        "String = Object"                               | "String"   | 'new MyObject("hello")'                  | "hello"
        "Enum = String"                                 | "MyEnum"   | '"YES"'                                  | "YES"
        "File = T extends FileSystemLocation"           | "File"     | 'layout.buildDirectory.dir("out").get()' | unsupportedWithCause("Cannot cast object")
        "File = Provider<T extends FileSystemLocation>" | "File"     | 'layout.buildDirectory.dir("out")'       | unsupportedWithCause("Cannot cast object")
        "File = File"                                   | "File"     | 'file("out")'                            | "out"
        "File = Provider<File>"                         | "File"     | 'provider { file("out") }'               | unsupportedWithCause("Cannot cast object")
        "File = Object"                                 | "File"     | 'new MyObject("out")'                    | unsupportedWithCause("Cannot cast object")
        "File = String"                                 | "File"     | '"out.txt"'                              | unsupportedWithCause("Cannot cast object")
    }

    def "lazy object properties assignment for #description"() {
        def inputDeclaration = "abstract $inputType getInput()"

        when: "works when using ="
        groovyBuildFile(inputDeclaration, inputValue, "=")

        then:
        runAndAssert("myTask", expectedResult)

        when: "works using set()"
        groovyBuildFile(inputDeclaration, inputValue, ".set")

        then:
        runAndAssert("myTask", expectedResult)

        where:
        //  Note that cases here (and, often, the expectations) should match the eager alternatives in the test above
        description                                     | inputType             | inputValue                               | expectedResult
        "T = null"                                      | "Property<MyObject>"  | 'null'                                   | "undefined"
        "T = T"                                         | "Property<MyObject>"  | 'new MyObject("hello")'                  | "hello"
        "T = provider { null }"                         | "Property<MyObject>"  | 'provider { null }'                      | "undefined"
        "T = Provider<T>"                               | "Property<MyObject>"  | 'provider { new MyObject("hello") }'     | "hello"
        "String = Object"                               | "Property<String>"    | 'new MyObject("hello")'                  | unsupportedWithCause("Cannot set the value of task ':myTask' property 'input'")
        "File = T extends FileSystemLocation"           | "DirectoryProperty"   | 'layout.buildDirectory.dir("out").get()' | "out"
        "File = Provider<T extends FileSystemLocation>" | "DirectoryProperty"   | 'layout.buildDirectory.dir("out")'       | "out"
        "File = File"                                   | "DirectoryProperty"   | 'file("out")'                            | "out"
        "File = Provider<File>"                         | "DirectoryProperty"   | 'provider { file("out") }'               | unsupportedWithCause("Cannot get the value of task ':myTask' property 'input'")
        "File = Object"                                 | "DirectoryProperty"   | 'new MyObject("out")'                    | unsupportedWithCause("Cannot set the value of task ':myTask' property 'input'")
        "File = String"                                 | "RegularFileProperty" | '"out.txt"'                              | "out.txt"
    }

    def "lazy object properties assignment for deprecated string to enum coercion"() {
        def inputDeclaration = "abstract $inputType getInput()"
        groovyBuildFile(inputDeclaration, inputValue, "=")

        expect:
        deprecationValues.forEach {
            executer.expectDocumentedDeprecationWarning("Assigning String value '$it' to property of enum type 'MyEnum'. This behavior has been deprecated. This will fail with an error in Gradle 10. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecated_string_to_enum_coercion_for_rich_properties")
        }
        runAndAssert("myTask", expectedResult)

        where:
        description                 | inputType              | inputValue      | expectedResult | deprecationValues
        "Enum = String"             | "Property<MyEnum>"     | '"yes"'         | "YES"          | ["yes"]
        "List<Enum> = List<String>" | "ListProperty<MyEnum>" | '["yes", "NO"]' | "[YES, NO]"    | ["yes", "NO"]
    }

    def "lazy enum property with a typed setter is assigned from a String without deprecation"() {
        def inputDeclaration = """
            abstract Property<MyEnum> getInput()

            void setInput(MyEnum value) {
                input.set(value)
            }
        """
        groovyBuildFile(inputDeclaration, '"yes"', "=")

        expect:
        runAndAssert("myTask", "YES")
    }

    def "eager collection properties assignment for #description"() {
        def initValue = inputType.contains("Map<") ? "[:]" : "[]"
        def inputDeclaration = "$inputType input = $initValue"
        groovyBuildFile(inputDeclaration, inputValue, operation)

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                              | operation | inputType               | inputValue                                               | expectedResult
        "Collection<T> = T[]"                    | "="       | "List<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | '[a]'
        "Collection<T> = Iterable<T>"            | "="       | "List<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | '[a]'
        "Collection<T> = Provider<Iterable<T>>"  | "="       | "List<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | unsupportedWithCause("Cannot cast object")
        "Collection<T> += T"                     | "+="      | "List<MyObject>"        | 'new MyObject("a")'                                      | '[a]'
        "Collection<T> << T"                     | "<<"      | "List<MyObject>"        | 'new MyObject("a")'                                      | '[a]'
        "Collection<T> += Provider<T>"           | "+="      | "List<MyObject>"        | 'provider { new MyObject("a") }'                         | ('[fixed(class MyObject, a)]'.find { configCache } ?: '[provider(?)]')
        "Collection<T> << Provider<T>"           | "<<"      | "List<MyObject>"        | 'provider { new MyObject("a") }'                         | ('[fixed(class MyObject, a)]'.find { configCache } ?: '[provider(?)]')
        "Collection<T> += T[]"                   | "+="      | "List<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | '[[a]]'
        "Collection<T> << T[]"                   | "<<"      | "List<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | unsupportedWithCause("Cannot cast object")
        "Collection<T> += Iterable<T>"           | "+="      | "List<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | '[a]'
        "Collection<T> << Iterable<T>"           | "<<"      | "List<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | '[[a]]'
        "Collection<T> += Provider<Iterable<T>>" | "+="      | "List<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | ('[fixed(class java.util.ArrayList, [a])]'.find { configCache } ?: '[provider(?)]')
        "Collection<T> << Provider<Iterable<T>>" | "<<"      | "List<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | ('[fixed(class java.util.ArrayList, [a])]'.find { configCache } ?: '[provider(?)]')
        "Map<K, V> = Map<K, V>"                  | "="       | "Map<String, MyObject>" | '["a": new MyObject("b")]'                               | '[a:b]'
        "Map<K, V> = Provider<Map<K, V>>"        | "="       | "Map<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | unsupportedWithCause("Cannot cast object")
        "Map<K, V> += Map<K, V>"                 | "+="      | "Map<String, MyObject>" | '["a": new MyObject("b")]'                               | '[a:b]'
        "Map<K, V> << Map<K, V>"                 | "<<"      | "Map<String, MyObject>" | '["a": new MyObject("b")]'                               | '[a:b]'
        "Map<K, V> += Provider<Map<K, V>>"       | "+="      | "Map<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | unsupportedWithCause("No signature of method")
        "Map<K, V> << Provider<Map<K, V>>"       | "<<"      | "Map<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | unsupportedWithCause("No signature of method")
    }

    def "lazy collection properties assignment for #description"() {
        def inputDeclaration = "abstract $inputType getInput()"
        groovyBuildFile(inputDeclaration, inputValue, operation)

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                              | operation | inputType                       | inputValue                                               | expectedResult
        "Collection<T> = null"                   | "="       | "ListProperty<MyObject>"        | 'null'                                                   | 'undefined'
        "ListProperty<T> = T"                    | "="       | "ListProperty<MyObject>"        | 'new MyObject("a")'                                      | '[a]'
        "SetProperty<T> = T"                     | "="       | "SetProperty<MyObject>"         | 'new MyObject("a")'                                      | '[a]'
        "Collection<T> = T[]"                    | "="       | "ListProperty<MyObject>"        | '[new MyObject("a"), new MyObject("b")] as MyObject[]'   | '[a, b]'
        "SetProperty<T> = T[]"                   | "="       | "SetProperty<MyObject>"         | '[new MyObject("a"), new MyObject("b")] as MyObject[]'   | '[a, b]'
        "Collection<T> = Iterable<T>"            | "="       | "ListProperty<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | '[a]'
        "Collection<T> = provider { null }"      | "="       | "ListProperty<MyObject>"        | 'provider { null }'                                      | 'undefined'
        "Collection<T> = Provider<Iterable<T>>"  | "="       | "ListProperty<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | '[a]'
        "Collection<T> += T"                     | "+="      | "ListProperty<MyObject>"        | 'new MyObject("a")'                                      | '[a]'
        "Collection<T> << T"                     | "<<"      | "ListProperty<MyObject>"        | 'new MyObject("a")'                                      | '[a]'
        "Collection<T> += Provider<T>"           | "+="      | "ListProperty<MyObject>"        | 'provider { new MyObject("a") }'                         | '[a]'
        "Collection<T> << Provider<T>"           | "<<"      | "ListProperty<MyObject>"        | 'provider { new MyObject("a") }'                         | '[a]'
        "Collection<T> += T[]"                   | "+="      | "ListProperty<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | '[a]'
        "Collection<T> << T[]"                   | "<<"      | "ListProperty<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | unsupportedWithCause("Cannot cast object")
        "Collection<T> += Iterable<T>"           | "+="      | "ListProperty<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | '[a]'
        "Collection<T> << Iterable<T>"           | "<<"      | "ListProperty<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | unsupportedWithCause("Cannot get the value of a property of type java.util.List with element type MyObject as the source value contains an element of type java.util.ArrayList")
        "Collection<T> += Provider<Iterable<T>>" | "+="      | "ListProperty<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | '[a]'
        "Collection<T> << Provider<Iterable<T>>" | "<<"      | "ListProperty<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | unsupportedWithCause("Cannot get the value of a property of type java.util.List with element type MyObject as the source value contains an element of type java.util.ArrayList")
        "Map<K, V> = null"                       | "="       | "MapProperty<String, MyObject>" | 'null'                                                   | 'undefined'
        "Map<K, V> = Map<K, V>"                  | "="       | "MapProperty<String, MyObject>" | '["a": new MyObject("b")]'                               | '{a=b}'
        "Map<K, V> = provider { null }"          | "="       | "MapProperty<String, MyObject>" | 'provider { null }'                                      | 'undefined'
        "Map<K, V> = Provider<Map<K, V>>"        | "="       | "MapProperty<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | '{a=b}'
        "Map<K, V> += Map<K, V>"                 | "+="      | "MapProperty<String, MyObject>" | '["a": new MyObject("b")]'                               | '{a=b}'
        "Map<K, V> << Map<K, V>"                 | "<<"      | "MapProperty<String, MyObject>" | '["a": new MyObject("b")]'                               | '{a=b}'
        "Map<K, V> += Provider<Map<K, V>>"       | "+="      | "MapProperty<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | '{a=b}'
        "Map<K, V> << Provider<Map<K, V>>"       | "<<"      | "MapProperty<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | '{a=b}'
    }

    def "lazy collection variables assignment for #description"() {
        def inputInitializer = inputType.startsWith("ListProperty<") ? "objects.listProperty(MyObject)" : "objects.mapProperty(String, MyObject)"
        groovyBuildFileWithVariable(inputInitializer, inputValue, operation)

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                              | operation | inputType                       | inputValue                                               | expectedResult
        "Collection<T> = null"                   | "="       | "ListProperty<MyObject>"        | 'null'                                                   | 'null'
        "Collection<T> = T[]"                    | "="       | "ListProperty<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | '[a]'
        "Collection<T> = Iterable<T>"            | "="       | "ListProperty<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | '[a]'
        "Collection<T> = provider { null }"      | "="       | "ListProperty<MyObject>"        | 'provider { null }'                                      | 'undefined'
        "Collection<T> = Provider<Iterable<T>>"  | "="       | "ListProperty<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | '[a]'
        "Collection<T> += T"                     | "+="      | "ListProperty<MyObject>"        | 'new MyObject("a")'                                      | '[a]'
        "Collection<T> << T"                     | "<<"      | "ListProperty<MyObject>"        | 'new MyObject("a")'                                      | '[a]'
        "Collection<T> += Provider<T>"           | "+="      | "ListProperty<MyObject>"        | 'provider { new MyObject("a") }'                         | '[a]'
        "Collection<T> << Provider<T>"           | "<<"      | "ListProperty<MyObject>"        | 'provider { new MyObject("a") }'                         | '[a]'
        "Collection<T> += T[]"                   | "+="      | "ListProperty<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | '[a]'
        "Collection<T> << T[]"                   | "<<"      | "ListProperty<MyObject>"        | '[new MyObject("a")] as MyObject[]'                      | unsupportedWithCause("Cannot cast object")
        "Collection<T> += Iterable<T>"           | "+="      | "ListProperty<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | '[a]'
        "Collection<T> << Iterable<T>"           | "<<"      | "ListProperty<MyObject>"        | '[new MyObject("a")] as Iterable<MyObject>'              | unsupportedWithCause("Cannot get the value of a property of type java.util.List with element type MyObject as the source value contains an element of type java.util.ArrayList")
        "Collection<T> += Provider<Iterable<T>>" | "+="      | "ListProperty<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | '[a]'
        "Collection<T> << Provider<Iterable<T>>" | "<<"      | "ListProperty<MyObject>"        | 'provider { [new MyObject("a")] as Iterable<MyObject> }' | unsupportedWithCause("Cannot get the value of a property of type java.util.List with element type MyObject as the source value contains an element of type java.util.ArrayList")
        "Map<K, V> = null"                       | "="       | "MapProperty<String, MyObject>" | 'null'                                                   | 'null'
        "Map<K, V> = Map<K, V>"                  | "="       | "MapProperty<String, MyObject>" | '["a": new MyObject("b")]'                               | '[a:b]'
        "Map<K, V> = provider { null }"          | "="       | "MapProperty<String, MyObject>" | 'provider { null }'                                      | 'undefined'
        "Map<K, V> = Provider<Map<K, V>>"        | "="       | "MapProperty<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | '[a:b]'
        "Map<K, V> += Map<K, V>"                 | "+="      | "MapProperty<String, MyObject>" | '["a": new MyObject("b")]'                               | '[a:b]'
        "Map<K, V> << Map<K, V>"                 | "<<"      | "MapProperty<String, MyObject>" | '["a": new MyObject("b")]'                               | '{a=b}'
        "Map<K, V> += Provider<Map<K, V>>"       | "+="      | "MapProperty<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | '[a:b]'
        "Map<K, V> << Provider<Map<K, V>>"       | "<<"      | "MapProperty<String, MyObject>" | 'provider { ["a": new MyObject("b")] }'                  | '{a=b}'
    }

    def "eager FileCollection properties assignment for #description"() {
        def inputDeclaration = "$inputType input = project.files()"
        groovyBuildFile(inputDeclaration, inputValue, operation)

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                        | operation | inputType        | inputValue        | expectedResult
        "FileCollection = FileCollection"  | "="       | "FileCollection" | 'files("a.txt")'  | '[a.txt]'
        "FileCollection = Object"          | "="       | "FileCollection" | '"a.txt"'         | unsupportedWithCause("Cannot cast object")
        "FileCollection = File"            | "="       | "FileCollection" | 'file("a.txt")'   | unsupportedWithCause("Cannot cast object")
        "FileCollection = Iterable<File>"  | "="       | "FileCollection" | '[file("a.txt")]' | unsupportedWithCause("Cannot cast object")
        "FileCollection += FileCollection" | "+="      | "FileCollection" | 'files("a.txt")'  | '[a.txt]'
        "FileCollection << FileCollection" | "<<"      | "FileCollection" | 'files("a.txt")'  | unsupportedWithCause("No signature of method")
        "FileCollection += Object"         | "+="      | "FileCollection" | '"a.txt"'         | unsupportedWithCause("Cannot cast object")
        "FileCollection += File"           | "+="      | "FileCollection" | 'file("a.txt")'   | unsupportedWithCause("Cannot cast object")
        "FileCollection += Iterable<?>"    | "+="      | "FileCollection" | '["a.txt"]'       | unsupportedWithCause("Cannot cast object")
        "FileCollection += Iterable<File>" | "+="      | "FileCollection" | '[file("a.txt")]' | unsupportedWithCause("Cannot cast object")
    }

    def "lazy FileCollection properties assignment for #description"() {
        def inputDeclaration = "abstract $inputType getInput()"
        groovyBuildFile(inputDeclaration, inputValue, operation)

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                        | operation | inputType                    | inputValue              | expectedResult
        "FileCollection = FileCollection"  | "="       | "ConfigurableFileCollection" | 'files("a.txt")'        | '[a.txt]'
        "FileCollection = String"          | "="       | "ConfigurableFileCollection" | '"a.txt"'               | unsupportedWithCause("Failed to cast object")
        "FileCollection = Object"          | "="       | "ConfigurableFileCollection" | 'new MyObject("a.txt")' | unsupportedWithCause("Failed to cast object")
        "FileCollection = File"            | "="       | "ConfigurableFileCollection" | 'file("a.txt")'         | unsupportedWithCause("Failed to cast object")
        "FileCollection = Iterable<File>"  | "="       | "ConfigurableFileCollection" | '[file("a.txt")]'       | unsupportedWithCause("Failed to cast object")
        "FileCollection += FileCollection" | "+="      | "ConfigurableFileCollection" | 'files("a.txt")'        | unsupportedWithCause("Self-referencing ConfigurableFileCollections are not supported. Use the from() method to add to a ConfigurableFileCollection.")
        "FileCollection << FileCollection" | "<<"      | "ConfigurableFileCollection" | 'files("a.txt")'        | unsupportedWithCause("No signature of method")
        "FileCollection += String"         | "+="      | "ConfigurableFileCollection" | '"a.txt"'               | unsupportedWithCause("Failed to cast object")
        "FileCollection += Object"         | "+="      | "ConfigurableFileCollection" | 'new MyObject("a.txt")' | unsupportedWithCause("Failed to cast object")
        "FileCollection += File"           | "+="      | "ConfigurableFileCollection" | 'file("a.txt")'         | unsupportedWithCause("Failed to cast object")
        "FileCollection += Iterable<?>"    | "+="      | "ConfigurableFileCollection" | '["a.txt"]'             | unsupportedWithCause("Failed to cast object")
        "FileCollection += Iterable<File>" | "+="      | "ConfigurableFileCollection" | '[file("a.txt")]'       | unsupportedWithCause("Failed to cast object")
    }

    def "lazy FileCollection variables assignment for #description"() {
        def inputInitializer = "files()"
        groovyBuildFileWithVariable(inputInitializer, inputValue, operation, expectedType)

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                        | operation | inputType                    | inputValue              | expectedType                 | expectedResult
        "FileCollection = FileCollection"  | "="       | "ConfigurableFileCollection" | 'files("a.txt")'        | "ConfigurableFileCollection" | '[a.txt]'
        "FileCollection = String"          | "="       | "ConfigurableFileCollection" | '"a.txt"'               | "String"                     | "a.txt"
        "FileCollection = Object"          | "="       | "ConfigurableFileCollection" | 'new MyObject("a.txt")' | "MyObject"                   | "a.txt"
        "FileCollection = File"            | "="       | "ConfigurableFileCollection" | 'file("a.txt")'         | "File"                       | "a.txt"
        "FileCollection = Iterable<File>"  | "="       | "ConfigurableFileCollection" | '[file("a.txt")]'       | "List"                       | "[a.txt]"
        "FileCollection += FileCollection" | "+="      | "ConfigurableFileCollection" | 'files("a.txt")'        | "FileCollection"             | "[a.txt]"
        "FileCollection << FileCollection" | "<<"      | "ConfigurableFileCollection" | 'files("a.txt")'        | ""                           | unsupportedWithCause("No signature of method")
        "FileCollection += String"         | "+="      | "ConfigurableFileCollection" | '"a.txt"'               | "List"                       | "[a.txt]"
        "FileCollection += Object"         | "+="      | "ConfigurableFileCollection" | 'new MyObject("a.txt")' | "List"                       | "[a.txt]"
        "FileCollection += File"           | "+="      | "ConfigurableFileCollection" | 'file("a.txt")'         | "List"                       | "[a.txt]"
        "FileCollection += Iterable<?>"    | "+="      | "ConfigurableFileCollection" | '["a.txt"]'             | "List"                       | "[a.txt]"
        "FileCollection += Iterable<File>" | "+="      | "ConfigurableFileCollection" | '[file("a.txt")]'       | "List"                       | "[a.txt]"
    }

    def "variable can be used as task input after #description"() {
        buildFile """
            import static ${org.gradle.api.internal.provider.Providers.name}.changing

            abstract class MyTask extends DefaultTask {
                @Input
                abstract $inputType getInput()

                @TaskAction
                def action() {
                    println("$RESULT_PREFIX" + input.get())
                }
            }

            tasks.register("myTask", MyTask) {
                def property = $factory
                property += $value
                input = property
            }
        """

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                                  | inputType                     | factory     | value                    | expectedResult
        "ListProperty<T> += T"                       | "ListProperty<String>"        | listFactory | '"a"'                    | "[a]"
        "ListProperty<T> += Collection<T>"           | "ListProperty<String>"        | listFactory | '["a"]'                  | "[a]"
        "ListProperty<T> += Provider<T>"             | "ListProperty<String>"        | listFactory | 'provider { "a" }'       | "[a]"
        "ListProperty<T> += Provider<Collection<T>>" | "ListProperty<String>"        | listFactory | 'provider { ["a"] }'     | "[a]"
        "SetProperty<T> += T"                        | "SetProperty<String>"         | setFactory  | '"a"'                    | "[a]"
        "SetProperty<T> += Collection<T>"            | "SetProperty<String>"         | setFactory  | '["a"]'                  | "[a]"
        "MapProperty<K,V> += Map<K,V>"               | "MapProperty<String, String>" | mapFactory  | '["a":"b"]'              | "[a:b]"
        "MapProperty<K,V> += Provider<Map<K,V>>"     | "MapProperty<String, String>" | mapFactory  | 'provider { ["a":"b"] }' | "[a:b]"
    }

    // Changing values make configuration cache serialize the intermediate providers created by +=
    private static String getListFactory() { "objects.listProperty(String).value(changing {[]})" }

    private static String getSetFactory() { "objects.setProperty(String).value(changing {[]})" }

    private static String getMapFactory() { "objects.mapProperty(String, String).value(changing {[:]})" }

    def "#operation keeps the convention of #inputType"() {
        buildFile """
            abstract class MyTask extends DefaultTask {
                @Input
                abstract $inputType getInput()

                @TaskAction
                def action() {
                    println("$RESULT_PREFIX" + input.get())
                }
            }

            tasks.register("myTask", MyTask) {
                input.convention($convention)
                input $operation $value
            }
        """

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        inputType                     | operation | convention  | value     | expectedResult
        "ListProperty<String>"        | "+="      | '["a"]'     | '["b"]'   | "[a, b]"
        "ListProperty<String>"        | "<<"      | '["a"]'     | '"b"'     | "[a, b]"
        "SetProperty<String>"         | "+="      | '["a"]'     | '["b"]'   | "[a, b]"
        "SetProperty<String>"         | "<<"      | '["a"]'     | '"b"'     | "[a, b]"
        "MapProperty<String, String>" | "+="      | '[a: "1"]'  | '[b: "2"]' | "[a:1, b:2]"
        "MapProperty<String, String>" | "<<"      | '[a: "1"]'  | '[b: "2"]' | "[a:1, b:2]"
    }

    def "compound assignment preserves dependencies"() {
        given:
        buildFile """
            abstract class MyTask extends DefaultTask {
                @OutputFile abstract RegularFileProperty getOutputFile()

                MyTask() {
                    outputFile.convention(project.layout.buildDirectory.file(name + ".txt"))
                }

                @TaskAction
                def action() {
                    outputFile.get().asFile.text = name
                }
            }

            def t1 = tasks.register("t1", MyTask)
            def t2 = tasks.register("t2", MyTask)
            def t3 = tasks.register("t3", MyTask)
            def t4 = tasks.register("t4", MyTask)

            tasks.register("echo") {
                Closure<Provider<String>> outputAsText = { t -> t.flatMap { it.outputFile }.map { it.asFile.text.trim() }}

                def lines = objects.listProperty(String)
                lines.add(outputAsText(t1))
                lines += outputAsText(t2)

                def mapLines = objects.mapProperty(String, String)
                mapLines.put("k3", outputAsText(t3))
                mapLines += outputAsText(t4).map { [k4: it] }

                inputs.property("lines", lines)
                inputs.property("mapLines", mapLines)

                doLast {
                    lines.get().forEach {
                        println("line: \$it")
                    }
                    mapLines.get().forEach { k, v ->
                        println("mapLine: \$k=\$v")
                    }
                }
            }
        """

        when:
        succeeds("echo")

        then:
        result.assertTasksExecuted(":t1", ":t2", ":t3", ":t4", ":echo")
        outputContains("line: t1")
        outputContains("line: t2")
        outputContains("mapLine: k3=t3")
        outputContains("mapLine: k4=t4")
    }

    def "Groovy assignment for ConfigurableFileCollection doesn't resolve a Configuration"() {
        buildFile """
            configurations {
                resolvable("customCompileClasspath")
            }

            abstract class MyTask extends DefaultTask {
                @InputFiles
                abstract ConfigurableFileCollection getMyConfiguration()
            }

            tasks.register("myTask", MyTask) {
                myConfiguration = configurations.customCompileClasspath
                assert configurations.customCompileClasspath.state.toString() == "UNRESOLVED"
            }
        """

        expect:
        run("myTask")
    }

    def "lazy property assignment with NamedDomainObjectContainer"() {
        buildFile """
            abstract class PluginDeclaration {
                final String name
                final Property<String> id
                abstract Property<String> getDescription()
                abstract ListProperty<String> getTags()
                abstract ConfigurableFileCollection getMyFiles()

                PluginDeclaration(String name, ObjectFactory objectFactory) {
                    this.id = objectFactory.property(String.class)
                    this.name = name
                }
            }

            project.extensions.add('pluginDeclarations', project.objects.domainObjectContainer(PluginDeclaration))

            pluginDeclarations {
                myPlugin {
                    id = "my-id"
                    description = "hello"
                    tags = ["tag1", "tag2"]
                    myFiles = files("a/b/c")
                }
            }

            pluginDeclarations.all {
                assert it.id.get() == "my-id"
                assert it.description.get() == "hello"
                assert it.tags.get() == ["tag1", "tag2"]
                assert it.myFiles.files == files("a/b/c").files
            }
        """

        expect:
        run("help")
    }

    @Issue("https://github.com/gradle/gradle/issues/24719")
    def "lazy extension assignment for #description"() {
        groovyBuildFileWithExtension(inputFactory, inputValue, operation)

        expect:
        runAndAssert("myTask", expectedResult)

        where:
        description                           | operation | inputFactory                            | inputValue                               | expectedResult
        "T = null"                            | "="       | "objects.property(MyObject)"            | 'null'                                   | "undefined"
        "T = T"                               | "="       | "objects.property(MyObject)"            | 'new MyObject("hello")'                  | "hello"
        "T = Provider<T>"                     | "="       | "objects.property(MyObject)"            | 'provider { new MyObject("hello") }'     | "hello"
        "String = Object"                     | "="       | "objects.property(String)"              | 'new MyObject("hello")'                  | unsupportedWithCause("Cannot set the value of")
        "File = T extends FileSystemLocation" | "="       | "objects.directoryProperty()"           | 'layout.buildDirectory.dir("out").get()' | "out"
        "File = File"                         | "="       | "objects.directoryProperty()"           | 'file("out")'                            | "out"
        "File = String"                       | "="       | "objects.fileProperty()"                | '"out.txt"'                              | "out.txt"
        "Collection<T> = List<T>"             | "="       | "objects.listProperty(MyObject)"        | '[new MyObject("a")]'                    | "[a]"
        "Collection<T> = Provider<List<T>>"   | "="       | "objects.listProperty(MyObject)"        | 'provider { [new MyObject("a")] }'       | "[a]"
        "SetProperty<T> = T"                  | "="       | "objects.setProperty(MyObject)"         | 'new MyObject("a")'                      | "[a]"
        "Collection<T> += T"                  | "+="      | "objects.listProperty(MyObject)"        | 'new MyObject("a")'                      | "[a]"
        "Map<K, V> = Map<K, V>"               | "="       | "objects.mapProperty(String, MyObject)" | '["a": new MyObject("b")]'               | "{a=b}"
        "FileCollection = FileCollection"     | "="       | "objects.fileCollection()"              | 'files("a.txt")'                         | "[a.txt]"
        "FileCollection = String"             | "="       | "objects.fileCollection()"              | '"a.txt"'                                | unsupportedWithCause("Failed to cast object")
    }

    @Issue("https://github.com/gradle/gradle/issues/24719")
    def "lazy extension assignment for deprecated string to enum coercion"() {
        groovyBuildFileWithExtension("objects.property(MyEnum)", '"yes"', "=")

        expect:
        executer.expectDocumentedDeprecationWarning("Assigning String value 'yes' to property of enum type 'MyEnum'. This behavior has been deprecated. This will fail with an error in Gradle 10. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecated_string_to_enum_coercion_for_rich_properties")
        runAndAssert("myTask", "YES")
    }

    @Issue("https://github.com/gradle/gradle/issues/24719")
    def "lazy extension registered on project can be assigned at the top level of the build script"() {
        buildFile """
            extensions.add("myProp", objects.property(String))

            myProp = "hello"

            tasks.register("myTask") {
                def input = myProp
                doLast {
                    println("$RESULT_PREFIX" + input.get())
                }
            }
        """

        expect:
        runAndAssert("myTask", "hello")
    }

    @Issue("https://github.com/gradle/gradle/issues/24719")
    def "lazy extension with explicit public type registered by a plugin can be assigned"() {
        file("buildSrc/src/main/groovy/MyPlugin.groovy") << """
            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.api.plugins.ExtensionAware
            import org.gradle.api.provider.Property
            import org.gradle.api.reflect.TypeOf

            interface MyExtension {}

            class MyPlugin implements Plugin<Project> {
                void apply(Project project) {
                    def ext = project.extensions.create("myExt", MyExtension) as ExtensionAware
                    ext.extensions.add(new TypeOf<Property<String>>() {}, "fooVersion", project.objects.property(String))
                }
            }
        """
        buildFile """
            apply plugin: MyPlugin

            myExt {
                fooVersion = "40"
            }

            tasks.register("myTask") {
                def input = myExt.fooVersion
                doLast {
                    println("$RESULT_PREFIX" + input.get())
                }
            }
        """

        expect:
        runAndAssert("myTask", "40")
    }

    def "lazy extension with read-only public type #publicType registered by a plugin cannot be assigned"() {
        file("buildSrc/src/main/groovy/MyPlugin.groovy") << """
            import org.gradle.api.Plugin
            import org.gradle.api.Project
            import org.gradle.api.file.FileCollection
            import org.gradle.api.plugins.ExtensionAware
            import org.gradle.api.provider.Provider
            import org.gradle.api.reflect.TypeOf

            interface MyExtension {}

            class MyPlugin implements Plugin<Project> {
                void apply(Project project) {
                    def ext = project.extensions.create("myExt", MyExtension) as ExtensionAware
                    ext.extensions.add(new TypeOf<$publicType>() {}, "input", project.objects.$inputFactory)
                }
            }
        """
        buildFile """
            apply plugin: MyPlugin

            myExt {
                input = $inputValue
            }
        """

        expect:
        runAndAssert("help", unsupportedWithCause("There's an extension registered with name 'input'. You should not reassign it via a property setter."))

        where:
        publicType         | inputFactory       | inputValue
        "Provider<String>" | "property(String)" | '"a"'
        "FileCollection"   | "fileCollection()" | 'files("a.txt")'
    }

    def "non-lazy extension cannot be reassigned"() {
        buildFile """
            ${groovyTypesDefinition()}

            extensions.add("myObject", new MyObject("a"))

            myObject = new MyObject("b")
        """

        expect:
        runAndAssert("help", unsupportedWithCause("There's an extension registered with name 'myObject'. You should not reassign it via a property setter."))
    }

    private void groovyBuildFile(String inputDeclaration, String inputValue, String operation) {
        buildFile.text = """
            ${groovyTypesDefinition()}

            abstract class MyTask extends DefaultTask {
                @Internal
                $inputDeclaration

                @TaskAction
                void run() {
                    ${groovyInputPrintRoutine()}
                }
            }

            tasks.register("myTask", MyTask) {
                input $operation $inputValue
            }
        """
    }

    private void groovyBuildFileWithExtension(String inputFactory, String inputValue, String operation) {
        buildFile.text = """
            ${groovyTypesDefinition()}

            interface MyExtension {}

            extensions.create("myExt", MyExtension)
            myExt.extensions.add("input", $inputFactory)

            myExt {
                input $operation $inputValue
            }

            tasks.register("myTask") {
                def input = myExt.input
                doLast {
                    ${groovyInputPrintRoutine()}
                }
            }
        """
    }

    private void groovyBuildFileWithVariable(String inputInitializer, String inputValue, String operation, String expectedType = null) {
        buildFile.text = """
            ${groovyTypesDefinition()}

            tasks.register("myTask") {
                def input = $inputInitializer
                input $operation $inputValue
                ${expectedType ? "assert input instanceof $expectedType" : ""}
                doLast {
                    ${groovyInputPrintRoutine()}
                }
            }
        """
    }

    private String groovyTypesDefinition() {
        """
            enum MyEnum {
                YES, NO
            }

            class MyObject {
                private String value
                public MyObject(String value) {
                    this.value = value
                }
                public String toString() {
                    return value
                }
            }
        """
    }

    private String groovyInputPrintRoutine() {
        """
            if (input instanceof FileSystemLocationProperty) {
                println("$RESULT_PREFIX" + input.map { it.asFile.name }.getOrElse("undefined"))
            } else if (input instanceof File) {
               println("$RESULT_PREFIX" + input.name)
            } else if (input instanceof Provider) {
                println("$RESULT_PREFIX" + input.map { it.toString() }.getOrElse("undefined"))
            } else if (input instanceof FileCollection) {
                println("$RESULT_PREFIX" + input.files.collect { it.name })
            } else if (input instanceof Iterable) {
                println("$RESULT_PREFIX" + input.collect { it instanceof File ? it.name : it })
            } else {
                println("$RESULT_PREFIX" + input.toString())
            }
        """
    }
}
