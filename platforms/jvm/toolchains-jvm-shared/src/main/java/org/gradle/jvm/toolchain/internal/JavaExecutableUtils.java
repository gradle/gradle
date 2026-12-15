/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.jvm.toolchain.internal;

import org.gradle.api.InvalidUserDataException;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;

/**
 * Utility class for resolving and validating string paths pointing to
 * Java executables.
 */
public class JavaExecutableUtils {

    public static File resolveExecutable(String executable) {
        File executableFile = new File(executable);
        if (!executableFile.isAbsolute()) {
            throw new InvalidUserDataException("The configured executable is a relative path (" + executable + "). Configure an absolute path to a Java executable instead.");
        }
        if (!executableFile.exists()) {
            throw new InvalidUserDataException("The configured executable does not exist (" + executableFile + ")");
        }
        if (executableFile.isDirectory()) {
            throw new InvalidUserDataException("The configured executable is a directory (" + executableFile + ")");
        }
        return executableFile;
    }

    public static File resolveJavaHomeOfExecutable(String executable) {
        // Relying on the layout of the toolchain distribution: <JAVA HOME>/bin/<executable>
        return resolveExecutable(executable).getParentFile().getParentFile();
    }


    public static void validateExecutable(@Nullable String executable, String executableDescription, File referenceFile, String referenceDescription) {
        if (executable == null) {
            return;
        }

        File executableFile = resolveExecutable(executable);
        validateMatchingFiles(executableFile, executableDescription, referenceFile, referenceDescription);
    }

    public static void validateMatchingFiles(File customFile, String customDescription, File referenceFile, String referenceDescription) {
        if (customFile.equals(referenceFile)) {
            return;
        }

        File canonicalCustomFile = canonicalFile(customFile);
        File canonicalReferenceFile = canonicalFile(referenceFile);
        if (canonicalCustomFile.equals(canonicalReferenceFile)) {
            return;
        }

        throw new IllegalStateException(customDescription + " does not match " + referenceDescription + ".");
    }

    private static File canonicalFile(File file) {
        try {
            return file.getCanonicalFile();
        } catch (IOException e) {
            throw new RuntimeException("Can't resolve canonical path of file " + file, e);
        }
    }

}
