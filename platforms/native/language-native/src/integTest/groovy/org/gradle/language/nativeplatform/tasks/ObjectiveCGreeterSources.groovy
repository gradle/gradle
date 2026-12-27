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

import org.gradle.internal.os.OperatingSystem

trait ObjectiveCGreeterSources implements GreeterSources {
    String getCompileTaskType() {
        "ObjectiveCCompile"
    }

    String getPchCompileTaskType() {
        "ObjectiveCPreCompiledHeaderCompile"
    }

    String getToolType() {
        "OBJECTIVEC_COMPILER"
    }

    String getSourceExtension() {
        "m"
    }

    String getMainSource() {
        """
            #include "hello.h"

            int main(int argc, const char * argv[]) {
                sayHello();
                return 0;
            }
        """
    }

    String getGreeterHeader() {
        """
            #pragma once

            #import <Foundation/Foundation.h>
            #include <stdio.h>

            @interface Greeter : NSObject
                - (void)greet;
            @end

            void sayHello();

            #pragma message("${COMPILING_HEADER_MESSAGE}")
        """
    }

    String getGreeterSource() {
        """
            #include "hello.h"

            @implementation Greeter
            - (void) greet {
            #ifdef FRENCH
                NSString *greeting = @"${BONJOUR}";
            #else
                NSString *greeting = @"${HELLO}";
            #endif
                fprintf(stdout, "%s\\n", [greeting UTF8String]);
                fflush(stdout);
            }
            @end

            void sayHello() {
                Greeter* greeter = [Greeter new];
                [greeter greet];
                [greeter release];
            }
        """
    }

    List<String> getCompilerArgs() {
        if (OperatingSystem.current().macOsX) {
            return []
        }
        return ["-I/usr/include/GNUstep", "-I/usr/local/include/objc", "-fconstant-string-class=NSConstantString", "-D_NATIVE_OBJC_EXCEPTIONS"]
    }

    List<String> getLinkerArgs() {
        if (OperatingSystem.current().macOsX) {
            return ["-framework", "Foundation"]
        }
        return ["-lgnustep-base", "-lobjc"]
    }
}
