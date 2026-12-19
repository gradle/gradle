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

/**
 * The sources of an application that prints a greeting, written in one of the C-family languages, together with the tasks that compile it.
 */
trait GreeterSources {
    static final String HELLO = "Hello, World!"
    static final String BONJOUR = "Bonjour, Monde!"
    static final String COMPILING_HEADER_MESSAGE = "<==== compiling hello.h ====>"

    /**
     * The simple name of the task type that compiles the sources.
     */
    abstract String getCompileTaskType()

    /**
     * The simple name of the task type that compiles a precompiled header for the sources.
     */
    abstract String getPchCompileTaskType()

    /**
     * The name of the {@code ToolType} that compiles the sources.
     */
    abstract String getToolType()

    abstract String getSourceExtension()

    /**
     * A {@code main()} function that calls {@code sayHello()}. Includes {@code hello.h} before anything else.
     */
    abstract String getMainSource()

    /**
     * Declares {@code sayHello()}, is only included once per compilation unit, and makes the compiler print {@link #COMPILING_HEADER_MESSAGE} each time it is compiled.
     */
    abstract String getGreeterHeader()

    /**
     * Implements {@code sayHello()}, printing {@link #BONJOUR} when the {@code FRENCH} macro is defined and {@link #HELLO} otherwise.
     * Includes {@code hello.h} before anything else.
     */
    abstract String getGreeterSource()

    List<String> getCompilerArgs() {
        []
    }

    List<String> getLinkerArgs() {
        []
    }
}
