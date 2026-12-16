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

import org.gradle.nativeplatform.fixtures.AbstractInstalledToolChainIntegrationSpec
import org.gradle.nativeplatform.fixtures.ExecutableFixture

/**
 * Base class for tests of native tasks that no plugin registers.
 *
 * Each test registers the tasks itself and wires them to the tool chain under test.
 */
abstract class AbstractHandWiredNativeTaskIntegrationTest extends AbstractInstalledToolChainIntegrationSpec {
    def setup() {
        settingsFile << "rootProject.name = 'test'"
        buildFile << """
            import org.gradle.internal.os.OperatingSystem
            import org.gradle.nativeplatform.platform.internal.DefaultNativePlatform
            import org.gradle.nativeplatform.toolchain.internal.PreCompiledHeader
            import org.gradle.nativeplatform.toolchain.internal.ToolType

            def hostPlatform = DefaultNativePlatform.host()
            // Select the tool chain lazily, so that a test can configure the tool chains further down the build script
            def hostToolChain = provider { toolChains.getForPlatform(hostPlatform) }
            // The directories that contain the headers of the tool chain and the platform, which a plugin would add to the include path
            def systemIncludesFor = { ToolType toolType ->
                provider { hostToolChain.get().select(hostPlatform).getSystemLibraries(toolType).includeDirs }
            }
        """
    }

    /**
     * The task configuration that selects the tool chain under test and the host platform.
     */
    static String getToolChainWiring() {
        """
                toolChain = hostToolChain
                targetPlatform = hostPlatform
        """
    }

    /**
     * Registers a {@code link} task that links the object files produced by the given tasks into {@code build/exe/main}.
     */
    void linkExecutableFrom(List<String> producerTasks, List<String> linkerArgs = []) {
        buildFile << """
            tasks.register("link", LinkExecutable) {
                ${toolChainWiring}
                source(files(${producerTasks.collect { "tasks.named('$it')" }.join(', ')}).asFileTree.matching {
                    include '**/*.o', '**/*.obj', '**/*.res'
                })
                linkedFile = layout.buildDirectory.file(OperatingSystem.current().getExecutableName("exe/main"))
                linkerArgs.addAll(${linkerArgs.collect { "'$it'" }})
            }
        """
    }

    ExecutableFixture getMainExecutable() {
        executable("build/exe/main")
    }
}
