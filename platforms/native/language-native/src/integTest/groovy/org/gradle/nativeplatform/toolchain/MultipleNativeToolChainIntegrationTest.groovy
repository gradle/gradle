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

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.internal.os.OperatingSystem
import org.gradle.nativeplatform.fixtures.AvailableToolChains
import org.gradle.nativeplatform.fixtures.RequiresInstalledToolChain
import org.gradle.nativeplatform.fixtures.ToolChainRequirement
import org.gradle.nativeplatform.fixtures.app.CppCompilerDetectingTestApp
import org.junit.jupiter.api.Assumptions

@RequiresInstalledToolChain
class MultipleNativeToolChainIntegrationTest extends AbstractIntegrationSpec {
    def helloWorld = new CppCompilerDetectingTestApp()

    def setup() {
        helloWorld.writeSources(file("src/main"))
    }

    @RequiresInstalledToolChain(ToolChainRequirement.GCC)
    def "can build with multiple tool chains"() {
        AvailableToolChains.InstalledToolChain hostToolChain = OperatingSystem.current().isWindows() ?
                AvailableToolChains.getToolChain(ToolChainRequirement.VISUALCPP) :
                AvailableToolChains.getToolChain(ToolChainRequirement.CLANG)
        AvailableToolChains.InstalledToolChain sparcToolChain = AvailableToolChains.getToolChain(ToolChainRequirement.GCC)

        // This is a JUnit class, but works in Spock too.
        Assumptions.assumeTrue(hostToolChain?.buildScriptConfig != null && sparcToolChain?.buildScriptConfig != null)

        when:
        buildFile << """
            import org.gradle.nativeplatform.platform.internal.Architectures
            import org.gradle.nativeplatform.platform.internal.DefaultNativePlatform
            import org.gradle.nativeplatform.toolchain.internal.ToolType

            apply plugin: ${hostToolChain.pluginClass}
            apply plugin: ${sparcToolChain.pluginClass}

            toolChains {
                ${hostToolChain.buildScriptConfig}
                ${sparcToolChain.buildScriptConfig}
                ${sparcToolChain.id} {
                    target("sparc")
                }
            }

            // No plugin builds for an architecture that the host cannot run, so register the tasks directly and use the tool chain selected for each platform
            def buildExecutableFor = { String variant, platform ->
                def selectedToolChain = provider { toolChains.getForPlatform(platform) }
                def toolProvider = selectedToolChain.map { it.select(platform) }

                def compile = tasks.register("compile" + variant, CppCompile) {
                    toolChain = selectedToolChain
                    targetPlatform = platform
                    source(fileTree("src/main/cpp"))
                    includes("src/main/headers")
                    systemIncludes.from(toolProvider.map { it.getSystemLibraries(ToolType.CPP_COMPILER).includeDirs })
                    objectFileDir = layout.buildDirectory.dir("obj/main/" + variant)
                }
                tasks.register("link" + variant, LinkExecutable) {
                    toolChain = selectedToolChain
                    targetPlatform = platform
                    source(files(compile).asFileTree.matching { include '**/*.o', '**/*.obj' })
                    linkedFile = layout.buildDirectory.file(toolProvider.map { it.getExecutableName("exe/main/" + variant + "/main") })
                }
            }

            buildExecutableFor("host", DefaultNativePlatform.host())
            // The first tool chain cannot build for this architecture, so the tool chain that explicitly targets the platform is used
            buildExecutableFor("sparc", new DefaultNativePlatform("sparc", DefaultNativePlatform.currentOperatingSystem, Architectures.forInput("sparc")))
        """

        then:
        succeeds 'linkhost', 'linksparc'

        and:
        def hostExe = hostToolChain.executable(file("build/exe/main/host/main"))
        assert hostExe.exec().out == helloWorld.expectedOutput(hostToolChain)
        def sparcExe = sparcToolChain.executable(file("build/exe/main/sparc/main"))
        assert sparcExe.exec().out == helloWorld.expectedOutput(sparcToolChain)
    }
}
