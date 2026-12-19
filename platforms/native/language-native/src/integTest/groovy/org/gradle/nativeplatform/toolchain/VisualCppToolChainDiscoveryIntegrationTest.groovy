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

import org.gradle.nativeplatform.fixtures.RequiresInstalledToolChain
import org.gradle.nativeplatform.fixtures.ToolChainRequirement
import org.gradle.nativeplatform.platform.internal.DefaultNativePlatform

@RequiresInstalledToolChain(ToolChainRequirement.VISUALCPP)
class VisualCppToolChainDiscoveryIntegrationTest extends AbstractNativeToolChainIntegrationTest {
    def setup() {
        buildExecutableForHost()
    }

    def "tool chain is not available when visual studio install is not available"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    installDir = "does-not-exist"
                }
            }
        """

        fails "link"

        then:
        failure.assertHasDescription("Execution failed for task ':compileMain' (registered in build file 'build.gradle').")
        failure.assertHasCause("""No tool chain is available to build for ${DefaultNativePlatform.host().displayName}:
  - ${toolChain.instanceDisplayName}:
      - The specified installation directory '${file('does-not-exist')}' does not appear to contain a Visual Studio installation.""")
    }

    def "tool chain is not available when SDK install is not available"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    windowsSdkDir = "does-not-exist"
                }
            }
        """
        fails "link"

        then:
        failure.assertHasDescription("Execution failed for task ':compileMain' (registered in build file 'build.gradle').")
        failure.assertHasCause("""No tool chain is available to build for ${DefaultNativePlatform.host().displayName}:
  - ${toolChain.instanceDisplayName}:
      - The specified installation directory '${file('does-not-exist')}' does not appear to contain a Windows SDK installation.""")
    }
}
