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

package org.gradle.api.internal.artifacts.repositories.resolver;

import org.gradle.api.InvalidUserDataException;
import org.jspecify.annotations.Nullable;

/**
 * The rule for a value that is substituted into the pattern of a repository, such as a module name or a version.
 *
 * <p>Such a value is one element of the path of a file, so it must not be able to designate another directory:
 * it cannot contain a path separator or a control character, and cannot consist only of dots, with or without path parameters.
 * Except for the dots, this is the rule that publishing applies to the same values.</p>
 */
public final class CoordinatePathSyntax {
    private CoordinatePathSyntax() {
    }

    /**
     * Returns true when the given value can be substituted into a pattern.
     */
    public static boolean isValid(String value) {
        return findProblem(value) == null;
    }

    /**
     * Fails when the given value cannot be substituted into a pattern. Does nothing for a null or empty value, which leaves its token out.
     *
     * @param description what the value is, to start the message of the failure
     */
    public static void validate(String description, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        String problem = findProblem(value);
        if (problem != null) {
            throw failure(description, value, problem);
        }
    }

    /**
     * Same as {@link #validate(String, String)} for a group whose dots are turned into path separators, which must not produce an empty path element.
     */
    public static void validateDotSeparatedGroup(String description, @Nullable String value) {
        validate(description, value);
        if (value != null && (value.startsWith(".") || value.endsWith(".") || value.contains(".."))) {
            throw failure(description, value, "cannot start or end with '.', nor contain '..'");
        }
    }

    /**
     * Returns why the given value cannot be substituted into a pattern, as the end of a sentence whose subject is the value. Returns null for a valid value.
     */
    @Nullable
    public static String findProblem(String value) {
        int offset = 0;
        while (offset < value.length()) {
            int codePoint = value.codePointAt(offset);
            if (Character.isISOControl(codePoint)) {
                return String.format("cannot contain ISO control character '\\u%04x'", codePoint);
            }
            if (codePoint == '/' || codePoint == '\\') {
                return String.format("cannot contain '%c'", (char) codePoint);
            }
            offset += Character.charCount(codePoint);
        }
        if (isOnlyDots(value)) {
            return "cannot consist only of '.' characters";
        }
        // Some servers remove the parameters of a path element before they handle '..', so that '..;x' designates the parent directory
        int parameters = value.indexOf(';');
        if (parameters > 0 && isOnlyDots(value.substring(0, parameters))) {
            return "cannot consist only of '.' characters before ';'";
        }
        return null;
    }

    private static boolean isOnlyDots(String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) != '.') {
                return false;
            }
        }
        return true;
    }

    private static InvalidUserDataException failure(String description, String value, String problem) {
        return new InvalidUserDataException(String.format("%s '%s' %s.", description, escapeControlCharacters(value), problem));
    }

    /**
     * Returns the given value in a form that can be part of a message.
     */
    public static String escapeControlCharacters(String value) {
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isISOControl(ch)) {
                builder.append(String.format("\\u%04x", (int) ch));
            } else {
                builder.append(ch);
            }
        }
        return builder.toString();
    }
}
