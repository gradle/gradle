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

package org.gradle.api.model

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class PropertyActionMethodIntegrationTest extends AbstractIntegrationSpec {

    def "generates action method for @Nested property in Groovy DSL"() {
        buildFile """
            interface Options {
                @Input
                Property<String> getValue()
            }

            interface Extension {
                @Nested
                Options getOptions()

                void options(Action<? super Options> action)
            }

            abstract class PrintTask extends DefaultTask {
                @Nested
                abstract Options getOptions()

                abstract void options(Action<? super Options> action)

                @TaskAction
                void print() {
                    println("task value = " + options.value.get())
                }
            }

            def extension = extensions.create("custom", Extension)
            custom {
                options {
                    value = "from extension closure"
                }
            }
            println("extension value = " + extension.options.value.get())

            def managed = objects.newInstance(Extension)
            managed.options({ it.value.set("from managed action") } as Action)
            println("managed value = " + managed.options.value.get())

            tasks.register("print", PrintTask) {
                options {
                    value = "from task closure"
                }
            }
        """

        when:
        run("print")

        then:
        outputContains("extension value = from extension closure")
        outputContains("managed value = from managed action")
        outputContains("task value = from task closure")
    }

    def "generates action method for @Nested property in Kotlin DSL"() {
        buildKotlinFile """
            interface Options {
                @get:Input
                val value: Property<String>
            }

            interface Extension {
                @get:Nested
                val options: Options

                fun options(action: Action<in Options>)
            }

            abstract class PrintTask : DefaultTask() {
                @get:Nested
                abstract val options: Options

                abstract fun options(action: Action<in Options>)

                @TaskAction
                fun print() {
                    println("task value = " + options.value.get())
                }
            }

            val extension = extensions.create<Extension>("custom")
            extension.options {
                value.set("from extension action")
            }
            println("extension value = " + extension.options.value.get())

            val managed = objects.newInstance<Extension>()
            managed.options {
                value.set("from managed action")
            }
            println("managed value = " + managed.options.value.get())

            tasks.register<PrintTask>("print") {
                options {
                    value.set("from task action")
                }
            }
        """

        when:
        run("print")

        then:
        outputContains("extension value = from extension action")
        outputContains("managed value = from managed action")
        outputContains("task value = from task action")
    }

    def "generates action method for property without @Nested"() {
        buildFile """
            interface Options {
                Property<String> getValue()
            }

            interface Thing extends Named {
                Property<String> getValue()
            }

            abstract class Extension {
                private final Options options

                @Inject
                Extension(ObjectFactory objects) {
                    options = objects.newInstance(Options)
                }

                Options getOptions() {
                    return options
                }

                abstract void options(Action<? super Options> action)

                abstract NamedDomainObjectContainer<Thing> getThings()

                abstract void things(Action<? super NamedDomainObjectContainer<Thing>> action)
            }

            def extension = extensions.create("custom", Extension)
            custom {
                options {
                    value = "from options closure"
                }
                things {
                    register("a") {
                        value = "from things closure"
                    }
                }
            }
            println("options value = " + extension.options.value.get())
            println("thing value = " + extension.things.getByName("a").value.get())
        """

        when:
        run("help")

        then:
        outputContains("options value = from options closure")
        outputContains("thing value = from things closure")
    }

    def "does not replace an existing action method for property"() {
        javaFile "buildSrc/src/main/java/Options.java", """
            import org.gradle.api.provider.Property;

            public interface Options {
                Property<String> getValue();
            }
        """
        javaFile "buildSrc/src/main/java/Extension.java", """
            import org.gradle.api.Action;
            import org.gradle.api.tasks.Nested;

            public interface Extension {
                @Nested
                Options getOptions();

                default void options(Action<? super Options> action) {
                    action.execute(getOptions());
                    getOptions().getValue().set(getOptions().getValue().get() + " and default method");
                }
            }
        """
        buildFile """
            def extension = extensions.create("custom", Extension)
            extension.options({ it.value.set("from action") } as Action)
            println("extension value = " + extension.options.value.get())
        """

        when:
        run("help")

        then:
        outputContains("extension value = from action and default method")
    }

    def "fails when abstract action method has no matching property"() {
        buildFile """
            interface Options {
                Property<String> getValue()
            }

            interface Extension {
                void options(Action<? super Options> action)
            }

            extensions.create("custom", Extension)
        """

        when:
        fails("help")

        then:
        failure.assertHasCause("Could not create an instance of type Extension.")
        failure.assertHasCause("Could not generate a decorated class for type Extension.")
        failure.assertHasCause("Cannot have abstract method Extension.options(Action). Gradle implements an abstract method that takes an Action only when it returns void and the type declares a read-only property 'options' whose value the Action accepts.")
    }

    def "fails with hint when abstract action method has a property of an incompatible type"() {
        buildFile """
            interface Options {
                Property<String> getValue()
            }

            interface Extension {
                @Nested
                Options getOptions()

                void options(Action<? super String> action)
            }

            extensions.create("custom", Extension)
        """

        when:
        fails("help")

        then:
        failure.assertHasCause("Could not generate a decorated class for type Extension.")
        failure.assertHasCause("Cannot have abstract method Extension.options(Action). Gradle implements an abstract method that takes an Action only when it returns void and the type declares a read-only property 'options' whose value the Action accepts.")
    }
}
