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

import spock.lang.Issue

class CommonToolChainIntegrationTest extends AbstractNativeToolChainIntegrationTest {
    @Issue("https://github.com/gradle/gradle-native/issues/139")
    def "can rely on working directory to be project directory"() {
        given:
        buildExecutableForHost()
        buildFile << """
            tasks.named("link") {
                // Find the library using linker arguments that are relative to the project directory
                libs.setFrom()
                dependsOn("createHello")

                def librarySearchPath = 'build/libs/hello'
                def libraryName = 'hello'
                if (toolChain.get() in VisualCpp) {
                    linkerArgs.addAll("/LIBPATH:\${librarySearchPath}", "\${libraryName}.lib")
                } else {
                    linkerArgs.addAll("-L\${librarySearchPath}", "-l\${libraryName}")
                }
            }
        """

        when:
        succeeds "link"

        then:
        executableFor().exec().out == englishOutput()
    }
}
