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

package org.gradle.api.tasks

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class TaskConfigureActionIntegrationTest extends AbstractIntegrationSpec {

    def "can configure a task with an action or a closure in a Groovy build script"() {
        given:
        buildFile << """
            import groovy.transform.CompileStatic

            @CompileStatic
            void configureStatically(Task task) {
                Task result = task.configure({ Task it -> it.group = "from static action" } as Action<Task>)
                println("static action result is task = " + result.is(task))
            }

            def foo = tasks.register("foo").get()

            // A closure literal selects the Closure overload, which sets the task as the delegate
            def closureResult = foo.configure {
                description = "from closure"
            }
            println("closure result is task = " + closureResult.is(foo))

            def actionResult = foo.configure({ Task task -> task.description += ", from action" } as Action)
            println("action result is task = " + actionResult.is(foo))

            configureStatically(foo)

            println("description = " + foo.description)
            println("group = " + foo.group)
        """

        when:
        run "help"

        then:
        outputContains("closure result is task = true")
        outputContains("action result is task = true")
        outputContains("static action result is task = true")
        outputContains("description = from closure, from action")
        outputContains("group = from static action")
    }

    def "can configure a task with an action in a Kotlin build script"() {
        given:
        buildKotlinFile << """
            open class MyExtension {
                var value: String = ""
            }

            tasks.register("foo") {
                extensions.create<MyExtension>("myExtension")
                configure {
                    description = "from action"
                }
                // The reified ExtensionAware.configure<T>() extension is still selected
                configure<MyExtension> {
                    value = "from extension"
                }
                println("description = " + description)
                println("extension value = " + the<MyExtension>().value)
            }
        """

        when:
        run "foo"

        then:
        outputContains("description = from action")
        outputContains("extension value = from extension")
    }
}
