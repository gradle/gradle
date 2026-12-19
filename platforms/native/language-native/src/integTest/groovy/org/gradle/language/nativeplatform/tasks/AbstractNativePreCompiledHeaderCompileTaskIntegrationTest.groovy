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
 * Tests a hand-wired task that compiles a precompiled header, together with the compile task that uses the result.
 */
abstract class AbstractNativePreCompiledHeaderCompileTaskIntegrationTest extends AbstractHandWiredNativeTaskIntegrationTest implements GreeterSources {
    static final String ALTERNATE_COMPILING_HEADER_MESSAGE = "<==== compiling alternate hello.h ====>"

    def setup() {
        file("src/main/headers/hello.h") << greeterHeader
        file("src/main/pch/prefix-headers.h") << '#include "hello.h"'
        file("src/main/${sourceExtension}/hello.${sourceExtension}") << greeterSource
        file("src/main/${sourceExtension}/main.${sourceExtension}") << mainSource

        buildFile << """
            def pch = new PreCompiledHeader()
            pch.prefixHeaderFile = file("src/main/pch/prefix-headers.h")
            pch.includeString = "hello.h"

            def compilePch = tasks.register("compilePch", ${pchCompileTaskType}) {
                ${toolChainWiring}
                source(pch.prefixHeaderFile)
                includes("src/main/headers")
                systemIncludes.from(systemIncludesFor(ToolType.${toolType}))
                objectFileDir = layout.buildDirectory.dir("obj/pch")
                compilerArgs.addAll(${compilerArgs.collect { "'$it'" }})
            }
            pch.pchObjects = files(compilePch).asFileTree.matching {
                include '**/*.pch', '**/*.gch'
            }

            tasks.register("compile", ${compileTaskType}) {
                ${toolChainWiring}
                source(fileTree("src/main/${sourceExtension}"))
                includes("src/main/headers")
                systemIncludes.from(systemIncludesFor(ToolType.${toolType}))
                objectFileDir = layout.buildDirectory.dir("obj/main")
                compilerArgs.addAll(${compilerArgs.collect { "'$it'" }})
                preCompiledHeader = pch
            }
        """
        // Visual C++ also produces an object file for the precompiled header, which has to be linked
        linkExecutableFrom(["compilePch", "compile"], linkerArgs)
        executer.beforeExecute { withArgument("--info") }
    }

    def "compiles a precompiled header that is used to compile the sources"() {
        when:
        succeeds "link"

        then:
        executedAndNotSkipped ":compilePch", ":compile", ":link"
        precompiledHeaderFile.assertIsFile()
        // The header is compiled once for the precompiled header, and not again for either source file
        output.count(compilerMessage(COMPILING_HEADER_MESSAGE)) == 1
        mainExecutable.exec().out.trim() == HELLO
    }

    def "does not recompile the precompiled header when only a source file changes"() {
        given:
        succeeds "link"
        maybeWait()

        when:
        file("src/main/${sourceExtension}/hello.${sourceExtension}").replace(HELLO, "Hello, again!")
        succeeds "link"

        then:
        skipped ":compilePch"
        executedAndNotSkipped ":compile", ":link"
        output.count(compilerMessage(COMPILING_HEADER_MESSAGE)) == 0
        mainExecutable.exec().out.trim() == "Hello, again!"
    }

    def "recompiles the precompiled header and the sources when the header changes"() {
        given:
        succeeds "link"
        maybeWait()

        when:
        file("src/main/headers/hello.h").replace(COMPILING_HEADER_MESSAGE, ALTERNATE_COMPILING_HEADER_MESSAGE)
        succeeds "link"

        then:
        executedAndNotSkipped ":compilePch", ":compile"
        output.count(compilerMessage(ALTERNATE_COMPILING_HEADER_MESSAGE)) == 1
    }

    def "passes macros to the precompiled header compiler"() {
        given:
        file("src/main/headers/hello.h") << """
            #ifdef FRENCH
            #pragma message("${ALTERNATE_COMPILING_HEADER_MESSAGE}")
            #endif
        """
        buildFile << """
            tasks.named("compilePch") {
                macros.put("FRENCH", null)
            }
            tasks.named("compile") {
                macros.put("FRENCH", null)
            }
        """

        when:
        succeeds "link"

        then:
        output.count(compilerMessage(ALTERNATE_COMPILING_HEADER_MESSAGE)) == 1
        mainExecutable.exec().out.trim() == BONJOUR
    }

    def "warns and compiles without the precompiled header when it is not the first header a source file includes"() {
        given:
        def source = file("src/main/${sourceExtension}/hello.${sourceExtension}")
        source.text = '#include "other.h"\n' + source.text
        file("src/main/headers/other.h") << "#define OTHER 1"

        when:
        succeeds "link"

        then:
        output.contains("The source file hello.${sourceExtension} includes the header hello.h but it is not the first declared header, so the pre-compiled header will not be used.")
        // Once for the precompiled header and once for the source file that could not use it
        output.count(compilerMessage(COMPILING_HEADER_MESSAGE)) == 2
        mainExecutable.exec().out.trim() == HELLO
    }

    def "reports a failure to compile the precompiled header"() {
        given:
        file("src/main/headers/hello.h") << """
            this is not valid source code
        """

        when:
        fails "compilePch"

        then:
        failure.assertHasDescription("Execution failed for task ':compilePch' (registered in build file 'build.gradle').")
        failure.assertHasCause("A build operation failed.")
        failure.assertThatCause(containsText("compiler failed while compiling prefix-headers"))
    }

    private File getPrecompiledHeaderFile() {
        def extension = toolChain.visualCpp ? "pch" : "h.gch"
        def candidates = []
        file("build/obj/pch").eachFileRecurse { if (it.name == "prefix-headers.${extension}") { candidates << it } }
        assert candidates.size() == 1
        return file(candidates[0])
    }

    /**
     * How the tool chain under test renders the message of a {@code #pragma message}.
     */
    private String compilerMessage(String message) {
        if (toolChain.displayName.startsWith("clang")) {
            return "warning: ${message}"
        } else if (toolChain.displayName.startsWith("gcc") || toolChain.displayName == "mingw") {
            return "message: ${message}"
        } else {
            return message
        }
    }
}
