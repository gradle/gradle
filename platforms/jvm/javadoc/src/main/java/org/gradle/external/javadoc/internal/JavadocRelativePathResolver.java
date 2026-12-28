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

package org.gradle.external.javadoc.internal;

import com.google.common.collect.ImmutableSet;
import org.jspecify.annotations.NullMarked;

import java.io.File;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Makes relative paths in the values of known javadoc path options absolute.
 * <p>
 * A javadoc launcher resolves relative paths against its working directory, which Gradle sets to the
 * project directory. Javadoc running in a shared worker process cannot have that working directory,
 * so the options file holds absolute paths instead. Values of options this class does not know,
 * such as the options of custom doclets, are written as they are.
 */
@NullMarked
public class JavadocRelativePathResolver {

    // Option names as Gradle stores them: without the first '-'
    private static final Set<String> FILE_OPTIONS = ImmutableSet.of(
        "overview",
        "stylesheetfile",
        "helpfile",
        "d",
        "-add-stylesheet",
        "-add-script",
        "-main-stylesheet",
        "-legal-notices",
        "-system"
    );

    private static final Set<String> PATH_OPTIONS = ImmutableSet.of(
        "sourcepath",
        "-source-path",
        "classpath",
        "cp",
        "-class-path",
        "bootclasspath",
        "extdirs",
        "docletpath",
        "tagletpath",
        "p",
        "-module-path",
        "-upgrade-module-path",
        "-snippet-path"
    );

    // Values of these options can have the form module=path
    private static final Set<String> MODULE_PATH_OPTIONS = ImmutableSet.of(
        "-module-source-path",
        "-patch-module"
    );

    // Values that some file options take instead of a path
    private static final Set<String> FILE_OPTION_KEYWORDS = ImmutableSet.of("none", "default");

    private static final Pattern URL_SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]+:.*");
    private static final Pattern MODULE_NAME = Pattern.compile("^[A-Za-z0-9_.$]+$");

    private final File baseDirectory;

    public JavadocRelativePathResolver(File baseDirectory) {
        this.baseDirectory = baseDirectory;
    }

    /**
     * Resolves the value of the given option, if the option is known to take paths.
     */
    public String resolveOptionValue(String option, String value) {
        if (FILE_OPTIONS.contains(option)) {
            return FILE_OPTION_KEYWORDS.contains(value) ? value : resolveFile(value);
        }
        if (PATH_OPTIONS.contains(option)) {
            return resolvePathList(value);
        }
        if (MODULE_PATH_OPTIONS.contains(option)) {
            int equals = value.indexOf('=');
            if (equals > 0 && MODULE_NAME.matcher(value.substring(0, equals)).matches()) {
                return value.substring(0, equals + 1) + resolvePathList(value.substring(equals + 1));
            }
            return resolvePathList(value);
        }
        return value;
    }

    /**
     * Resolves a single path or URL, such as the package list location of {@code -linkoffline}.
     */
    public String resolveFile(String value) {
        if (value.isEmpty() || isUrl(value) || new File(value).isAbsolute()) {
            return value;
        }
        return new File(baseDirectory, value).getAbsolutePath();
    }

    private String resolvePathList(String value) {
        String[] entries = value.split(Pattern.quote(File.pathSeparator), -1);
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < entries.length; i++) {
            if (i > 0) {
                builder.append(File.pathSeparator);
            }
            builder.append(resolveFile(entries[i]));
        }
        return builder.toString();
    }

    private static boolean isUrl(String value) {
        // A scheme has at least two characters, which tells it apart from a Windows drive letter
        return URL_SCHEME.matcher(value).matches() && !new File(value).isAbsolute();
    }
}
