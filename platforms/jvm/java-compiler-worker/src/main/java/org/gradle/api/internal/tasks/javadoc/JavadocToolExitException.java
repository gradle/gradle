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

package org.gradle.api.internal.tasks.javadoc;

/**
 * Thrown when the javadoc tool finishes with a non-zero exit value in a worker process.
 */
public class JavadocToolExitException extends RuntimeException {

    private final int exitValue;

    public JavadocToolExitException(int exitValue) {
        super("Javadoc finished with non-zero exit value " + exitValue);
        this.exitValue = exitValue;
    }

    public int getExitValue() {
        return exitValue;
    }
}
