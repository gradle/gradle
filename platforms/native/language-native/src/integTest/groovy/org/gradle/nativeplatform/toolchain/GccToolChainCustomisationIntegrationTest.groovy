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
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.OsTestPreconditions

import static org.gradle.nativeplatform.fixtures.ToolChainRequirement.GCC_COMPATIBLE

@RequiresInstalledToolChain(GCC_COMPATIBLE)
class GccToolChainCustomisationIntegrationTest extends AbstractNativeToolChainIntegrationTest {
    def "can configure platform specific args"() {
        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    target("french") {
                        cCompiler.withArguments { args ->
                            args << "-DFRENCH"
                        }
                    }
                    target("english")
                }
            }
        """
        buildExecutableForPlatformNamed("french")
        buildExecutableForPlatformNamed("english")
        buildExecutableForPlatformNamed("other")

        and:
        succeeds "linkFrench", "linkEnglish", "linkOther"

        then:
        executableFor("french").exec().out == frenchOutput()
        executableFor("english").exec().out == englishOutput()
        executableFor("other").exec().out == englishOutput()
    }

    @Requires(OsTestPreconditions.NotWindows)
    def "can configure tool executables"() {
        def binDir = testDirectory.createDir("bin")
        wrapperTool(binDir, "c-compiler", toolChain.CCompiler, "-DFRENCH")
        wrapperTool(binDir, "static-lib", toolChain.staticLibArchiver)
        wrapperTool(binDir, "linker", toolChain.linker)

        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    path file('${binDir.toURI()}')
                    eachPlatform {
                        cCompiler.executable = 'c-compiler'
                        staticLibArchiver.executable = 'static-lib'
                        linker.executable = 'linker'
                    }
                }
            }
        """
        buildExecutableForHost()
        succeeds "link"

        then:
        executableFor().exec().out == frenchOutput()
    }

    @Requires(OsTestPreconditions.NotWindows)
    def "can configure platform specific executables"() {
        def binDir = testDirectory.createDir("bin")
        wrapperTool(binDir, "french-c-compiler", toolChain.CCompiler, "-DFRENCH")
        wrapperTool(binDir, "static-lib", toolChain.staticLibArchiver)
        wrapperTool(binDir, "linker", toolChain.linker)

        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    target("alwaysFrench") {
                        cCompiler.executable = '${binDir.absolutePath}/french-c-compiler'
                        staticLibArchiver.executable = '${binDir.absolutePath}/static-lib'
                        linker.executable = '${binDir.absolutePath}/linker'
                    }

                    target("alwaysCPlusPlus") {
                        def compilerMap = [gcc: 'g++', clang: 'clang++']
                        cCompiler.executable = compilerMap[cCompiler.executable]
                        cCompiler.withArguments { args ->
                            Collections.replaceAll(args, "c", "c++")
                        }
                    }
                }
            }
        """
        buildExecutableForPlatformNamed("alwaysFrench")
        buildExecutableForPlatformNamed("alwaysCPlusPlus")
        succeeds "linkAlwaysFrench", "linkAlwaysCPlusPlus"

        then:
        executableFor("alwaysFrench").exec().out == frenchOutput("C")
        executableFor("alwaysCPlusPlus").exec().out == englishOutput("C++")
    }

    @Requires(OsTestPreconditions.NotWindows)
    def "can configure setTargets with alternate toolchain"() {
        def binDir = testDirectory.createDir("bin")
        wrapperTool(binDir, "french-c-compiler", toolChain.CCompiler, "-DFRENCH")
        wrapperTool(binDir, "static-lib", toolChain.staticLibArchiver)
        wrapperTool(binDir, "linker", toolChain.linker)

        when:
        buildFile << """
            toolChains {
                ${toolChain.id} {
                    target('regular')
                }
                customToolchain(${toolChain.implementationClass}) {
                    setTargets('custom')
                    eachPlatform {
                        cCompiler.executable = '${binDir.absolutePath}/french-c-compiler'
                        staticLibArchiver.executable = '${binDir.absolutePath}/static-lib'
                        linker.executable = '${binDir.absolutePath}/linker'
                    }
                }
            }

            buildExecutableFor("Regular", new DefaultNativePlatform("regular"))
            // The first tool chain cannot build for this architecture, so the tool chain that explicitly targets the platform is used
            buildExecutableFor("Custom", new DefaultNativePlatform("custom", DefaultNativePlatform.currentOperatingSystem, Architectures.forInput("foo")))
        """
        succeeds "linkRegular", "linkCustom"

        then:
        executableFor("regular").exec().out == englishOutput()
        executableFor("custom").exec().out == frenchOutput()
    }

    def wrapperTool(TestFile binDir, String wrapperName, File executable, String... additionalArgs) {
        def script = binDir.file(OperatingSystem.current().getExecutableName(wrapperName))
        if (OperatingSystem.current().windows) {
            script.text = "${executable} ${additionalArgs.join(' ')} %*"
        } else {
            script.text = "${executable} ${additionalArgs.join(' ')} \"\$@\""
            script.permissions = "rwxr--r--"
        }
        return script
    }
}
