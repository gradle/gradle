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


package org.gradle.language.assembler.tasks

import org.gradle.language.nativeplatform.tasks.AbstractHandWiredNativeTaskIntegrationTest

import static org.gradle.util.Matchers.containsText

class AssembleIntegrationTest extends AbstractHandWiredNativeTaskIntegrationTest {
    def setup() {
        // The assembly source only defines data, so that it does not depend on the instruction set of the host
        file("src/main/asm/answer.s") << answerAssembly(42)
        file("src/main/c/main.c") << """
            #include <stdio.h>

            #if defined(_MSC_VER)
            extern int asm_answer;
            #else
            // Use the same symbol name on all platforms
            extern int asm_answer __asm__("asm_answer");
            #endif

            int main() {
                printf("%d\\n", asm_answer);
                fflush(stdout);
                return 0;
            }
        """

        buildFile << """
            tasks.register("assembleAsm", Assemble) {
                ${toolChainWiring}
                source(fileTree("src/main/asm"))
                includes(systemIncludesFor(ToolType.ASSEMBLER))
                objectFileDir = layout.buildDirectory.dir("obj/asm").get().asFile
                assemblerArgs = []
            }

            tasks.register("compile", CCompile) {
                ${toolChainWiring}
                source(fileTree("src/main/c"))
                systemIncludes.from(systemIncludesFor(ToolType.C_COMPILER))
                objectFileDir = layout.buildDirectory.dir("obj/main")
            }
        """
        linkExecutableFrom(["assembleAsm", "compile"])
    }

    def "assembles sources that can be linked into an executable"() {
        when:
        succeeds "link"

        then:
        executedAndNotSkipped ":assembleAsm", ":compile", ":link"
        mainExecutable.exec().out.trim() == "42"
    }

    def "skips assembly when nothing has changed"() {
        given:
        succeeds "link"

        when:
        succeeds "link"

        then:
        skipped ":assembleAsm", ":link"
    }

    def "assembles again when a source file changes"() {
        given:
        succeeds "link"
        maybeWait()

        when:
        file("src/main/asm/answer.s").text = answerAssembly(43)
        succeeds "link"

        then:
        executedAndNotSkipped ":assembleAsm", ":link"
        skipped ":compile"
        mainExecutable.exec().out.trim() == "43"
    }

    def "removes the object file of a source file that has been removed"() {
        given:
        file("src/main/asm/other.s") << answerAssembly(1).replace("asm_answer", "asm_other")
        succeeds "assembleAsm"
        assert objectFileNames == ["answer", "other"]

        when:
        file("src/main/asm/other.s").delete()
        succeeds "assembleAsm"

        then:
        executedAndNotSkipped ":assembleAsm"
        objectFileNames == ["answer"]
    }

    def "reports an assembly failure"() {
        given:
        file("src/main/asm/broken.s") << """
            this is not valid assembly
        """

        when:
        fails "assembleAsm"

        then:
        failure.assertHasDescription("Execution failed for task ':assembleAsm' (registered in build file 'build.gradle').")
        failure.assertHasCause("A build operation failed.")
        failure.assertThatCause(containsText("Assembler failed while compiling broken.s"))
    }

    private List<String> getObjectFileNames() {
        def names = []
        file("build/obj/asm").eachFileRecurse {
            if (it.name.endsWith(".o") || it.name.endsWith(".obj")) {
                names << it.name.substring(0, it.name.lastIndexOf('.'))
            }
        }
        return names.sort()
    }

    private static String answerAssembly(int answer) {
        if (toolChain.visualCpp) {
            return """
PUBLIC asm_answer
_DATA SEGMENT
asm_answer DD ${answer}
_DATA ENDS
END
"""
        }
        return """
    .data
    .globl asm_answer
    .p2align 2
asm_answer:
    .long ${answer}
"""
    }
}
