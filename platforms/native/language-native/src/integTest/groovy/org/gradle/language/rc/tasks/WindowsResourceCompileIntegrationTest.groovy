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


package org.gradle.language.rc.tasks

import org.gradle.language.nativeplatform.tasks.AbstractHandWiredNativeTaskIntegrationTest
import org.gradle.nativeplatform.fixtures.RequiresInstalledToolChain

import static org.gradle.nativeplatform.fixtures.ToolChainRequirement.VISUALCPP
import static org.gradle.util.Matchers.containsText

@RequiresInstalledToolChain(VISUALCPP)
class WindowsResourceCompileIntegrationTest extends AbstractHandWiredNativeTaskIntegrationTest {
    static final String HELLO = "Hello, World!"
    static final String BONJOUR = "Bonjour, Monde!"

    def setup() {
        file("src/main/headers/hello.h") << """
            #define IDS_HELLO 111
        """
        file("src/main/rc/resources.rc") << """
            #include "hello.h"

            // Check that the headers of the Windows SDK are on the include path
            #include "winres.h"

            STRINGTABLE
            {
                #ifdef FRENCH
                IDS_HELLO, "${BONJOUR}"
                #else
                IDS_HELLO, "${HELLO}"
                #endif
            }
        """
        file("src/main/cpp/main.cpp") << """
            #include <iostream>
            #include <windows.h>
            #include <string>
            #include "hello.h"

            std::string LoadStringFromResource(UINT stringID) {
                HINSTANCE instance = GetModuleHandle(NULL);
                WCHAR * pBuf = NULL;
                int len = LoadStringW(instance, stringID, reinterpret_cast<LPWSTR>(&pBuf), 0);
                std::wstring wide = std::wstring(pBuf, len);
                return std::string(wide.begin(), wide.end());
            }

            int main() {
                std::cout << LoadStringFromResource(IDS_HELLO);
                return 0;
            }
        """

        buildFile << """
            tasks.register("compileRc", WindowsResourceCompile) {
                ${toolChainWiring}
                source(fileTree("src/main/rc"))
                includes("src/main/headers")
                includes(systemIncludesFor(ToolType.WINDOW_RESOURCES_COMPILER))
                outputDir = layout.buildDirectory.dir("obj/rc").get().asFile
            }

            tasks.register("compile", CppCompile) {
                ${toolChainWiring}
                source(fileTree("src/main/cpp"))
                includes("src/main/headers")
                systemIncludes.from(systemIncludesFor(ToolType.CPP_COMPILER))
                objectFileDir = layout.buildDirectory.dir("obj/main")
            }
        """
        linkExecutableFrom(["compileRc", "compile"], ["user32.lib"])
    }

    def "compiles resources that can be linked into an executable"() {
        when:
        succeeds "link"

        then:
        executedAndNotSkipped ":compileRc", ":compile", ":link"
        file("build/obj/rc").allDescendants().any { it.endsWith("resources.res") }
        mainExecutable.exec().out == HELLO
    }

    def "skips resource compilation when nothing has changed"() {
        given:
        succeeds "link"

        when:
        succeeds "link"

        then:
        skipped ":compileRc", ":link"
    }

    def "recompiles when a resource file changes"() {
        given:
        succeeds "link"
        maybeWait()

        when:
        file("src/main/rc/resources.rc").replace(HELLO, "Hello, again!")
        succeeds "link"

        then:
        executedAndNotSkipped ":compileRc", ":link"
        skipped ":compile"
        mainExecutable.exec().out == "Hello, again!"
    }

    def "recompiles when a header on the include path changes"() {
        given:
        file("src/main/headers/hello.h") << """
            #define GREETING "${HELLO}"
        """
        file("src/main/rc/resources.rc").replace("\"${HELLO}\"", "GREETING")
        succeeds "link"
        assert mainExecutable.exec().out == HELLO
        maybeWait()

        when:
        file("src/main/headers/hello.h").replace(HELLO, "Hello, again!")
        succeeds "link"

        then:
        executedAndNotSkipped ":compileRc", ":link"
        mainExecutable.exec().out == "Hello, again!"
    }

    def "passes macros to the resource compiler"() {
        given:
        buildFile << """
            tasks.named("compileRc") {
                macros.put("FRENCH", null)
            }
        """

        when:
        succeeds "link"

        then:
        mainExecutable.exec().out == BONJOUR
    }

    def "reports a resource compilation failure"() {
        given:
        file("src/main/rc/broken.rc") << """
            #include <stdio.h>

            NOT A VALID RESOURCE
        """

        when:
        fails "compileRc"

        then:
        failure.assertHasDescription("Execution failed for task ':compileRc' (registered in build file 'build.gradle').")
        failure.assertHasCause("A build operation failed.")
        failure.assertThatCause(containsText("Windows resource compiler failed while compiling broken.rc"))
    }
}
