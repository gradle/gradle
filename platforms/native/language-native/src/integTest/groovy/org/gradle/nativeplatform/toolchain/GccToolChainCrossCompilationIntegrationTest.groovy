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

import org.gradle.internal.os.OperatingSystem
import org.gradle.nativeplatform.fixtures.RequiresInstalledToolChain

import static org.gradle.nativeplatform.fixtures.ToolChainRequirement.GCC_COMPATIBLE

@RequiresInstalledToolChain(GCC_COMPATIBLE)
class GccToolChainCrossCompilationIntegrationTest extends AbstractNativeToolChainIntegrationTest {
    def "uses naming scheme of target platform when cross-compiling"() {
        // TODO - use linux as the target when running on windows
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    target('custom')
                }
            }

            buildExecutableFor("Custom", new DefaultNativePlatform("custom", new DefaultOperatingSystem("windows"), DefaultNativePlatform.currentArchitecture))
        """

        when:
        run "linkCustom"

        then:
        file(OperatingSystem.WINDOWS.getStaticLibraryName("build/libs/helloCustom/hello")).file
        file(OperatingSystem.WINDOWS.getExecutableName("build/exe/mainCustom/main")).file
    }
}
