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
 * Publishing applies the same rule, so that Gradle does not publish a module that it cannot resolve.</p>
 */
public final class CoordinatePathSyntax {
    private CoordinatePathSyntax() {
    }

    /**
     * Validates a value that becomes a single path element, or a part of one.
     *
     * <p>A null or empty value is accepted: it adds nothing to the path, as for an artifact without a classifier.</p>
     *
     * @param description what the value is, for example "Version". The failure message starts with it.
     * @throws InvalidUserDataException if {@link #findProblem(String)} finds a problem with the value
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
     * Validates a group that becomes several path elements, as in a Maven repository where {@code org.gradle} becomes {@code org/gradle}.
     *
     * <p>In addition to the checks of {@link #validate(String, String)}, the group cannot start or end with a dot, nor contain consecutive dots.
     * Each of these would become an empty path element: {@code org..gradle} would become {@code org//gradle}.</p>
     *
     * @param description what the value is, for example "Group". The failure message starts with it.
     * @throws InvalidUserDataException if the group is not valid
     */
    public static void validateDotSeparatedGroup(String description, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        String problem = findDotSeparatedGroupProblem(value);
        if (problem != null) {
            throw failure(description, value, problem);
        }
    }

    /**
     * Same as {@link #findProblem(String)}, with the additional checks of {@link #validateDotSeparatedGroup(String, String)}.
     */
    @Nullable
    public static String findDotSeparatedGroupProblem(String value) {
        String problem = findProblem(value);
        if (problem != null) {
            return problem;
        }
        if (value.startsWith(".") || value.endsWith(".") || value.contains("..")) {
            return "cannot start or end with '.', nor contain '..'";
        }
        return null;
    }

    /**
     * Returns why the given value cannot be substituted into a pattern, as the end of a sentence whose subject is the value. Returns null for a valid value.
     */
    @Nullable
    public static String findProblem(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isISOControl(ch)) {
                return String.format("cannot contain ISO control character '%s'", escape(ch));
            }
            if (ch == '/' || ch == '\\') {
                return String.format("cannot contain '%c'", ch);
            }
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
     * Replaces each ISO control character of the given value with its Unicode escape, for example a line feed with <code>&#92;u000a</code>.
     *
     * <p>Use this to show an invalid value in an error or log message, where a raw control character could break the line or be invisible.</p>
     */
    public static String escapeControlCharacters(String value) {
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isISOControl(ch)) {
                builder.append(escape(ch));
            } else {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    private static String escape(char ch) {
        return String.format("\\u%04x", (int) ch);
    }
}
