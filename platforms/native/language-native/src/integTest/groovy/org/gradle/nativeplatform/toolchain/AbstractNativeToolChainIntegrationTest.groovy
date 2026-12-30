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


package org.gradle.nativeplatform.toolchain

import org.gradle.language.nativeplatform.tasks.AbstractHandWiredNativeTaskIntegrationTest
import org.gradle.nativeplatform.fixtures.ExecutableFixture

/**
 * Base class for tests that configure tool chains and check the result by building a C executable that is linked against a static library.
 *
 * No plugin builds C, so the tasks are registered by the tests and wired to the tool chain that the tool chain registry selects for a platform.
 */
abstract class AbstractNativeToolChainIntegrationTest extends AbstractHandWiredNativeTaskIntegrationTest {
    static final String HELLO = "Hello, World!"
    static final String BONJOUR = "Bonjour, Monde!"

    def setup() {
        file("src/hello/headers/hello.h") << """
            void sayHello();
        """
        file("src/hello/c/hello.c") << """
            #include <stdio.h>
            #include "hello.h"

            void sayHello() {
            #ifdef FRENCH
                printf("${BONJOUR}\\n");
            #else
                printf("${HELLO}\\n");
            #endif
            }
        """
        file("src/main/c/main.c") << """
            #include <stdio.h>
            #include "hello.h"

            int main() {
                sayHello();
            #if defined(__cplusplus)
                printf("compiled as C++\\n");
            #else
                printf("compiled as C\\n");
            #endif
                fflush(stdout);
                return 0;
            }
        """

        buildFile << """
            import org.gradle.nativeplatform.platform.internal.Architectures
            import org.gradle.nativeplatform.platform.internal.DefaultNativePlatform
            import org.gradle.nativeplatform.platform.internal.DefaultOperatingSystem

            // Registers the tasks that build the executable for the given platform, using the tool chain that is selected for that platform
            def buildExecutableFor = { String variant, platform ->
                def selectedToolChain = provider { toolChains.getForPlatform(platform) }
                def toolProvider = selectedToolChain.map { it.select(platform) }
                def systemHeaders = toolProvider.map { it.getSystemLibraries(ToolType.C_COMPILER).includeDirs }
                def objectFiles = { task ->
                    files(task).asFileTree.matching { include '**/*.o', '**/*.obj' }
                }

                def compileHello = tasks.register("compileHello" + variant, CCompile) {
                    toolChain = selectedToolChain
                    targetPlatform = platform
                    source(fileTree("src/hello/c"))
                    includes("src/hello/headers")
                    systemIncludes.from(systemHeaders)
                    objectFileDir = layout.buildDirectory.dir("obj/hello" + variant)
                }
                def createHello = tasks.register("createHello" + variant, CreateStaticLibrary) {
                    toolChain = selectedToolChain
                    targetPlatform = platform
                    source(objectFiles(compileHello))
                    outputFile = layout.buildDirectory.file(toolProvider.map { it.getStaticLibraryName("libs/hello" + variant + "/hello") })
                }
                def compileMain = tasks.register("compileMain" + variant, CCompile) {
                    toolChain = selectedToolChain
                    targetPlatform = platform
                    source(fileTree("src/main/c"))
                    includes("src/hello/headers")
                    systemIncludes.from(systemHeaders)
                    objectFileDir = layout.buildDirectory.dir("obj/main" + variant)
                }
                tasks.register("link" + variant, LinkExecutable) {
                    toolChain = selectedToolChain
                    targetPlatform = platform
                    source(objectFiles(compileMain))
                    lib(createHello.flatMap { it.outputFile })
                    linkedFile = layout.buildDirectory.file(toolProvider.map { it.getExecutableName("exe/main" + variant + "/main") })
                }
            }
        """
    }

    /**
     * Registers the tasks {@code compileHello}, {@code createHello}, {@code compileMain} and {@code link}, which build the executable for the host platform.
     */
    void buildExecutableForHost() {
        buildFile << """
            buildExecutableFor("", DefaultNativePlatform.host())
        """
    }

    /**
     * Registers the same tasks as {@link #buildExecutableForHost()}, with the name of the platform as a suffix, for a platform that only differs from the host by its name.
     */
    void buildExecutableForPlatformNamed(String name) {
        buildFile << """
            buildExecutableFor("${name.capitalize()}", new DefaultNativePlatform("${name}"))
        """
    }

    ExecutableFixture executableFor(String platformName = "") {
        executable("build/exe/main${platformName.capitalize()}/main")
    }

    static String englishOutput(String language = "C") {
        "${HELLO}\ncompiled as ${language}\n"
    }

    static String frenchOutput(String language = "C") {
        "${BONJOUR}\ncompiled as ${language}\n"
    }
}
