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
import org.gradle.nativeplatform.platform.internal.DefaultNativePlatform
import org.hamcrest.CoreMatchers

import static org.gradle.nativeplatform.fixtures.ToolChainRequirement.GCC_COMPATIBLE

@RequiresInstalledToolChain(GCC_COMPATIBLE)
class GccToolChainDiscoveryIntegrationTest extends AbstractNativeToolChainIntegrationTest {
    def setup() {
        buildExecutableForHost()
    }

    def "can build when language tools that are not required are not available"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    eachPlatform {
                        cppCompiler.executable = 'does-not-exist'
                    }
                }
            }
        """
        succeeds "link"

        then:
        executableFor().exec().out == englishOutput()
    }

    def "does not break when compiler not available and not building"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    eachPlatform {
                        cCompiler.executable = 'does-not-exist'
                        cppCompiler.executable = 'does-not-exist'
                        linker.executable = 'does-not-exist'
                    }
                }
            }
        """

        then:
        succeeds "help"
    }

    def "tool chain is not available when no tools are available"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    eachPlatform {
                        assembler.executable = 'does-not-exist'
                        cCompiler.executable = 'does-not-exist'
                        cppCompiler.executable = 'does-not-exist'
                        linker.executable = 'does-not-exist'
                        staticLibArchiver.executable = 'does-not-exist'
                        objcCompiler.executable = 'does-not-exist'
                        objcppCompiler.executable = 'does-not-exist'
                        symbolExtractor.executable = 'does-not-exist'
                        stripper.executable = 'does-not-exist'
                    }
                }
            }
        """
        fails "compileMain"

        then:
        failure.assertHasDescription("Execution failed for task ':compileMain' (registered in build file 'build.gradle').")
        failure.assertHasCause("""No tool chain is available to build for ${DefaultNativePlatform.host().displayName}:
  - ${toolChain.instanceDisplayName}:
      - Could not find C compiler 'does-not-exist'""")
    }

    def "fails when required language tool is not available but other language tools are available"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    eachPlatform {
                        cCompiler.executable = 'does-not-exist'
                    }
                }
            }
        """
        fails "compileMain"

        then:
        // The compiler is queried for its system headers in order to calculate the inputs of the task, so the failure is reported before the task runs
        failure.assertHasDescription("Could not determine the dependencies of task ':compileMain'.")
        failure.assertThatCause(CoreMatchers.startsWith("Could not find C compiler 'does-not-exist'"))
    }

    def "fails when required linker tool is not available but language tool is available"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    eachPlatform {
                        linker.executable = 'does-not-exist'
                    }
                }
            }
        """
        fails "link"

        then:
        failure.assertHasDescription("Execution failed for task ':link' (registered in build file 'build.gradle').")
        failure.assertThatCause(CoreMatchers.startsWith("Could not find Linker 'does-not-exist'"))
    }
}
