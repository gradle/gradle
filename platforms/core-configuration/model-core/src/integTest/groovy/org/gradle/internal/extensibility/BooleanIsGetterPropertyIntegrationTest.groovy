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

package org.gradle.internal.extensibility

import org.gradle.api.problems.Severity
import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class BooleanIsGetterPropertyIntegrationTest extends AbstractIntegrationSpec {
    def "decorated class can expose a Boolean property like a field"() {
        buildFile """
            abstract class MyExtension {
                Boolean property = Boolean.TRUE
            }
            def myext = extensions.create("myext", MyExtension)
            task printProperty {
                def value = myext.property
                doLast {
                    println("property = " + value)
                }
            }
        """

        when:
        succeeds("printProperty")

        then:
        outputContains("property = true")
    }

    def "decorated class can expose a #returnType #prefix-getter as a property"() {
        buildFile """
            abstract class MyExtension {
                $returnType ${prefix}Property() { return Boolean.TRUE }
            }
            def myext = extensions.create("myext", MyExtension)
            task printProperty {
                def value = myext.property
                doLast {
                    println("property = " + value)
                }
            }
        """

        when:
        succeeds("printProperty")

        then:
        outputContains("property = true")

        where:
        returnType | prefix
        "Boolean"  | "get"
        "boolean"  | "get"
        "boolean"  | "is"
    }

    def "decorated class does not expose a Boolean is-getter as a property"() {
        buildFile """
            abstract class MyExtension {
                Boolean isProperty() { return Boolean.TRUE }
            }
            def myext = extensions.create("myext", MyExtension)
            myext.property
        """

        when:
        fails("help")

        then:
        failure.assertHasCause("Could not get unknown property 'property' for extension 'myext' of type MyExtension.")
    }

    def "decorated class with a Boolean is-getter and a setter exposes a write-only property"() {
        buildFile """
            abstract class MyExtension {
                private Boolean value = Boolean.TRUE
                Boolean isProperty() { return value }
                void setProperty(Boolean value) { this.value = value }
            }
            def myext = extensions.create("myext", MyExtension)
            myext.property
        """

        when:
        fails("help")

        then:
        failure.assertHasCause("Cannot get the value of write-only property 'property' for extension 'myext' of type MyExtension.")
    }

    def "decorated class can expose both a Boolean is-getter and get-getter"() {
        buildFile """
            abstract class MyExtension {
                Boolean isProperty() { return Boolean.TRUE }
                Boolean getProperty() { return Boolean.TRUE }
            }
            def myext = extensions.create("myext", MyExtension)
            task printProperty {
                def value = myext.property
                doLast {
                    println("property = " + value)
                }
            }
        """

        when:
        succeeds("printProperty")

        then:
        outputContains("property = true")
    }

    def "task input bean can expose a Groovy Boolean field as an input"() {
        buildFile """
            class MyValue {
                @Input
                Boolean property = Boolean.TRUE
            }
            abstract class MyTask extends DefaultTask {
                @Nested
                MyValue value = new MyValue()

                @TaskAction
                void run() {}
            }
            tasks.register("run", MyTask)
        """

        expect:
        succeeds("run")
    }

    def "task input bean fails validation when a Boolean is-getter has an input annotation"() {
        enableProblemsApiCheck()
        buildFile """
            class MyValue {
                @Input
                Boolean isProperty() { return Boolean.TRUE }
            }
            abstract class MyTask extends DefaultTask {
                @Nested
                MyValue value = new MyValue()

                @TaskAction
                void run() {}
            }
            tasks.register("run", MyTask)
        """

        when:
        fails("run")

        then:
        failure.assertHasDescription("A problem was found with the configuration of task ':run' (type 'MyTask').")
        verifyAll(receivedProblem) {
            severity == Severity.ERROR
            fqid == 'Gradle:Plugin Validation:Ignored annotations on method'
            contextualLabel == "Type 'MyValue' function 'isProperty()' should not be annotated with: @Input"
        }
    }

    def "task input bean emits a deprecation warning when a Boolean is-getter has only @#annotation"() {
        buildFile """
            class MyValue {
                @$annotation$annotationArguments
                Boolean isProperty() { return Boolean.TRUE }

                @Input
                Boolean getProperty() { return Boolean.TRUE }
            }
            abstract class MyTask extends DefaultTask {
                @Nested
                MyValue value = new MyValue()

                @TaskAction
                void run() {
                    println("property = " + value.property)
                }
            }
            tasks.register("run", MyTask)
        """

        when:
        executer.expectDocumentedDeprecationWarning("Annotating method 'isProperty()' of type 'MyValue' with @$annotation has been deprecated. " +
            "This will fail with an error in Gradle 11. " +
            "Methods with an 'is' prefix and a Boolean return type are not properties, so these annotations have no effect. " +
            "Remove the annotations. " +
            "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_major_version_10.html#removal_of_boolean_is_getter_properties")
        succeeds("run")

        then:
        outputContains("property = true")

        where:
        annotation   | annotationArguments
        "Internal"   | ""
        "ReplacedBy" | "('getProperty')"
    }
}
