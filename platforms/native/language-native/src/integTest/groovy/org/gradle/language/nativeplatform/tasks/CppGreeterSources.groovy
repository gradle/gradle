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

trait CppGreeterSources implements GreeterSources {
    String getCompileTaskType() {
        "CppCompile"
    }

    String getPchCompileTaskType() {
        "CppPreCompiledHeaderCompile"
    }

    String getToolType() {
        "CPP_COMPILER"
    }

    String getSourceExtension() {
        "cpp"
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

            #include <iostream>

            void sayHello();

            #pragma message("${COMPILING_HEADER_MESSAGE}")
        """
    }

    String getGreeterSource() {
        """
            #include "hello.h"

            void sayHello() {
            #ifdef FRENCH
                std::cout << "${BONJOUR}" << std::endl;
            #else
                std::cout << "${HELLO}" << std::endl;
            #endif
            }
        """
    }
}
