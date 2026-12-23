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

trait CGreeterSources implements GreeterSources {
    String getCompileTaskType() {
        "CCompile"
    }

    String getPchCompileTaskType() {
        "CPreCompiledHeaderCompile"
    }

    String getToolType() {
        "C_COMPILER"
    }

    String getSourceExtension() {
        "c"
    }

    String getMainSource() {
        """
            #include "hello.h"

            int main() {
                sayHello();
                return 0;
            }
        """
    }

    String getGreeterHeader() {
        """
            #pragma once

            #include <stdio.h>

            void sayHello();

            #pragma message("${COMPILING_HEADER_MESSAGE}")
        """
    }

    String getGreeterSource() {
        """
            #include "hello.h"

            void sayHello() {
            #ifdef FRENCH
                printf("${BONJOUR}\\n");
            #else
                printf("${HELLO}\\n");
            #endif
                fflush(stdout);
            }
        """
    }
}
