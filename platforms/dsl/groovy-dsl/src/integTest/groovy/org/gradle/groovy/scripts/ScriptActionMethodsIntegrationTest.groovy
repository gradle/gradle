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

package org.gradle.groovy.scripts

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class ScriptActionMethodsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        file("src/a.txt").text = "a"
        file("src/b.txt").text = "b"
        file("src/c.md").text = "c"
        file("other.gradle") << """
            println("other script applied")
        """
    }

    def "can call Action-taking methods of Script from a statically compiled #scriptName"() {
        given:
        file(scriptName) << """
            import groovy.transform.CompileStatic
            import org.gradle.api.Action
            import org.gradle.api.Script
            import org.gradle.api.file.ConfigurableFileCollection
            import org.gradle.api.file.ConfigurableFileTree
            import org.gradle.api.file.CopySpec
            import org.gradle.api.initialization.dsl.ScriptHandler
            import org.gradle.api.plugins.ObjectConfigurationAction

            @CompileStatic
            void useActionMethods(Script script) {
                script.apply({ ObjectConfigurationAction it -> it.from("other.gradle") } as Action<ObjectConfigurationAction>)

                script.buildscript({ ScriptHandler it -> println("buildscript source = " + it.sourceFile.name) } as Action<ScriptHandler>)

                ConfigurableFileTree tree = script.fileTree("src", { ConfigurableFileTree it -> it.include("*.txt") } as Action<ConfigurableFileTree>)
                println("fileTree = " + tree.files*.name.sort())

                ConfigurableFileCollection collection = script.files("src/a.txt", { ConfigurableFileCollection it -> it.from("src/c.md") } as Action<ConfigurableFileCollection>)
                println("files = " + collection.files*.name.sort())

                script.copy({ CopySpec it ->
                    it.from("src")
                    it.include("a.txt")
                    it.into("out/copy")
                } as Action<CopySpec>)

                CopySpec spec = script.copySpec({ CopySpec it ->
                    it.from("src")
                    it.include("b.txt")
                } as Action<CopySpec>)
                script.copy({ CopySpec it ->
                    it.with(spec)
                    it.into("out/copySpec")
                } as Action<CopySpec>)
            }

            useActionMethods(this)
        """

        when:
        run "help"

        then:
        outputContains("other script applied")
        outputContains("buildscript source = ${scriptName}")
        outputContains("fileTree = [a.txt, b.txt]")
        outputContains("files = [a.txt, c.md]")
        file("out/copy").assertHasDescendants("a.txt")
        file("out/copySpec").assertHasDescendants("b.txt")

        where:
        scriptName << ["settings.gradle", "build.gradle"]
    }

    def "closure literals select the Closure-taking methods of Script in #scriptName"() {
        given:
        // Each closure calls methods that only exist on its delegate. If the Action-taking
        // overload were selected instead, the closure would not have a delegate and the calls would fail.
        file(scriptName) << """
            buildscript {
                println("buildscript source = " + sourceFile.name)
            }

            apply {
                from "other.gradle"
            }

            def tree = fileTree("src") {
                include "*.txt"
            }
            println("fileTree = " + tree.files*.name.sort())

            def collection = files("src/a.txt") {
                from "src/c.md"
            }
            println("files = " + collection.files*.name.sort())

            copy {
                from "src"
                include "a.txt"
                into "out/copy"
            }

            def spec = copySpec {
                from "src"
                include "b.txt"
            }
            copy {
                with spec
                into "out/copySpec"
            }
        """

        when:
        run "help"

        then:
        outputContains("other script applied")
        outputContains("buildscript source = ${scriptName}")
        outputContains("fileTree = [a.txt, b.txt]")
        outputContains("files = [a.txt, c.md]")
        file("out/copy").assertHasDescendants("a.txt")
        file("out/copySpec").assertHasDescendants("b.txt")

        where:
        scriptName << ["settings.gradle", "build.gradle"]
    }
}
