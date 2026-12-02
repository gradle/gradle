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


package org.gradle.language.nativeplatform.tasks

import static org.gradle.util.Matchers.containsText

/**
 * Tests a hand-wired compile task for a C-family language.
 */
abstract class AbstractNativeSourceCompileTaskIntegrationTest extends AbstractHandWiredNativeTaskIntegrationTest implements GreeterSources {

    def setup() {
        file("src/main/headers/hello.h") << greeterHeader
        file("src/main/${sourceExtension}/hello.${sourceExtension}") << greeterSource
        file("src/main/${sourceExtension}/main.${sourceExtension}") << mainSource

        buildFile << """
            tasks.register("compile", ${compileTaskType}) {
                ${toolChainWiring}
                source(fileTree("src/main/${sourceExtension}"))
                includes("src/main/headers")
                systemIncludes.from(systemIncludesFor(ToolType.${toolType}))
                objectFileDir = layout.buildDirectory.dir("obj/main")
                compilerArgs.addAll(${compilerArgs.collect { "'$it'" }})
            }
        """
        linkExecutableFrom(["compile"], linkerArgs)
    }

    def "compiles sources that can be linked into an executable"() {
        when:
        succeeds "link"

        then:
        executedAndNotSkipped ":compile", ":link"
        mainExecutable.exec().out.trim() == HELLO
    }

    def "skips compilation when nothing has changed"() {
        given:
        succeeds "link"

        when:
        succeeds "link"

        then:
        skipped ":compile", ":link"
    }

    def "recompiles when a source file changes"() {
        given:
        succeeds "link"
        maybeWait()

        when:
        file("src/main/${sourceExtension}/hello.${sourceExtension}").replace(HELLO, "Hello, again!")
        succeeds "link"

        then:
        executedAndNotSkipped ":compile", ":link"
        mainExecutable.exec().out.trim() == "Hello, again!"
    }

    def "recompiles when a header on the include path changes"() {
        given:
        file("src/main/headers/hello.h") << """
            #define PUNCTUATION "!"
        """
        file("src/main/${sourceExtension}/hello.${sourceExtension}").replace("World!", 'World" PUNCTUATION "')
        succeeds "link"
        assert mainExecutable.exec().out.trim() == HELLO
        maybeWait()

        when:
        file("src/main/headers/hello.h").replace('PUNCTUATION "!"', 'PUNCTUATION "?"')
        succeeds "link"

        then:
        executedAndNotSkipped ":compile", ":link"
        mainExecutable.exec().out.trim() == "Hello, World?"
    }

    def "passes macros to the compiler"() {
        given:
        buildFile << """
            tasks.named("compile") {
                macros.put("FRENCH", null)
            }
        """

        when:
        succeeds "link"

        then:
        mainExecutable.exec().out.trim() == BONJOUR
    }

    def "recompiles when a macro changes"() {
        given:
        buildFile << """
            tasks.named("compile") {
                if (providers.gradleProperty("french").present) {
                    macros.put("FRENCH", null)
                }
            }
        """
        succeeds "link"
        assert mainExecutable.exec().out.trim() == HELLO
        maybeWait()

        when:
        succeeds "link", "-Pfrench"

        then:
        executedAndNotSkipped ":compile", ":link"
        mainExecutable.exec().out.trim() == BONJOUR
    }

    def "reports a compilation failure"() {
        given:
        file("src/main/${sourceExtension}/broken.${sourceExtension}") << """
            this is not valid source code
        """

        when:
        fails "compile"

        then:
        failure.assertHasDescription("Execution failed for task ':compile' (registered in build file 'build.gradle').")
        failure.assertHasCause("A build operation failed.")
        failure.assertThatCause(containsText("compiler failed while compiling broken.${sourceExtension}"))
    }
}
