/*
 * Copyright 2009 the original author or authors.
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

import org.gradle.external.javadoc.JavadocOptionFileOption;
import org.gradle.external.javadoc.OptionLessJavadocOptionFileOption;
import org.gradle.internal.Cast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class JavadocOptionFile {
    private final Map<String, JavadocOptionFileOptionInternal<?>> options;

    private final OptionLessJavadocOptionFileOptionInternal<List<String>> sourceNames;

    // Not written to the option file: the tool gets them on the command line
    private final JavadocOptionValue<List<String>> jFlags;
    private final JavadocOptionValue<List<File>> optionFiles;

    public JavadocOptionFile() {
        this(new OptionLessStringsJavadocOptionFileOption(new ArrayList<>()), JavadocOptionValue.inField(new ArrayList<>()), JavadocOptionValue.inField(new ArrayList<>()));
    }

    protected JavadocOptionFile(
        OptionLessJavadocOptionFileOptionInternal<List<String>> sourceNames,
        JavadocOptionValue<List<String>> jFlags,
        JavadocOptionValue<List<File>> optionFiles
    ) {
        this(new LinkedHashMap<>(), sourceNames, jFlags, optionFiles);
    }

    private JavadocOptionFile(
        Map<String, JavadocOptionFileOptionInternal<?>> options,
        OptionLessJavadocOptionFileOptionInternal<List<String>> sourceNames,
        JavadocOptionValue<List<String>> jFlags,
        JavadocOptionValue<List<File>> optionFiles
    ) {
        this.options = options;
        this.sourceNames = sourceNames;
        this.jFlags = jFlags;
        this.optionFiles = optionFiles;
    }

    /**
     * A copy that stores every value in fields, also when the original stores them in the task's parameters.
     */
    public JavadocOptionFile(JavadocOptionFile original) {
        this(
            duplicateOptions(original.options),
            original.sourceNames.duplicate(),
            JavadocOptionValue.inField(JavadocOptionValue.copyOf(original.jFlags.get())),
            JavadocOptionValue.inField(JavadocOptionValue.copyOf(original.optionFiles.get()))
        );
    }

    private static Map<String, JavadocOptionFileOptionInternal<?>> duplicateOptions(Map<String, JavadocOptionFileOptionInternal<?>> original) {
        Map<String, JavadocOptionFileOptionInternal<?>> duplicateOptions = new LinkedHashMap<>();
        for (Map.Entry<String, JavadocOptionFileOptionInternal<?>> entry : original.entrySet()) {
            duplicateOptions.put(entry.getKey(), entry.getValue().duplicate());
        }
        return duplicateOptions;
    }

    public OptionLessJavadocOptionFileOption<List<String>> getSourceNames() {
        return sourceNames;
    }

    public JavadocOptionValue<List<String>> getJFlags() {
        return jFlags;
    }

    public JavadocOptionValue<List<File>> getOptionFiles() {
        return optionFiles;
    }

    public Map<String, JavadocOptionFileOptionInternal<?>> getOptions() {
        return Collections.unmodifiableMap(options);
    }

    public <T> JavadocOptionFileOption<T> addOption(JavadocOptionFileOptionInternal<T> option) {
        if (option == null) {
            throw new IllegalArgumentException("option == null!");
        }

        options.put(option.getOption(), option);

        return option;
    }

    public JavadocOptionFileOption<String> addStringOption(String option) {
        return addStringOption(option, null);
    }

    public JavadocOptionFileOption<String> addStringOption(String option, String value) {
        return addOption(new StringJavadocOptionFileOption(option, value));
    }

    public <T> JavadocOptionFileOption<T> addEnumOption(String option) {
        return addEnumOption(option, null);
    }

    public <T> JavadocOptionFileOption<T> addEnumOption(String option, T value) {
        return addOption(new EnumJavadocOptionFileOption<T>(option, value));
    }

    public JavadocOptionFileOption<List<File>> addPathOption(String option) {
        return addPathOption(option, System.getProperty("path.separator"));
    }

    public JavadocOptionFileOption<List<File>> addPathOption(String option, String joinBy) {
        return addOption(new PathJavadocOptionFileOption(option, new ArrayList<>(), joinBy));
    }

    public JavadocOptionFileOption<List<String>> addStringsOption(String option) {
        return addStringsOption(option, System.getProperty("path.separator"));
    }

    public JavadocOptionFileOption<List<String>> addStringsOption(String option, String joinBy) {
        return addOption(new StringsJavadocOptionFileOption(option, new ArrayList<>(), joinBy));
    }

    public JavadocOptionFileOption<List<String>> addMultilineStringsOption(String option) {
        return addOption(new MultilineStringsJavadocOptionFileOption(option, new ArrayList<>()));
    }

    public JavadocOptionFileOption<Boolean> addBooleanOption(String option) {
        return addBooleanOption(option, false);
    }

    public JavadocOptionFileOption<Boolean> addBooleanOption(String option, boolean value) {
        return addOption(new BooleanJavadocOptionFileOption(option, value));
    }

    public JavadocOptionFileOption<File> addFileOption(String option) {
        return addFileOption(option, null);
    }

    public JavadocOptionFileOption<File> addFileOption(String option, File value) {
        return addOption(new FileJavadocOptionFileOption(option, value));
    }

    public void write(File optionFile) throws IOException {
        if (optionFile == null) {
            throw new IllegalArgumentException("optionFile == null!");
        }

        final JavadocOptionFileWriter optionFileWriter = new JavadocOptionFileWriter(this);

        optionFileWriter.write(optionFile);
    }

    public <T> JavadocOptionFileOption<T> getOption(String option) {
        JavadocOptionFileOption<?> foundOption = options.get(option);
        if (foundOption == null) {
            throw new IllegalArgumentException("Cannot find option " + option);
        }
        return Cast.uncheckedCast(foundOption);
    }

    public JavadocOptionFileOption<List<List<String>>> addMultilineMultiValueOption(String option) {
        return addOption(new MultilineMultiValueJavadocOptionFileOption(option, new ArrayList<>(), " "));
    }

    public Map<String, String> stringifyExtraOptionsToMap(Set<String> optionsToExclude) {
        return options.entrySet().stream()
                .filter(entry -> !optionsToExclude.contains(entry.getKey()))
                .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> String.valueOf(entry.getValue().getValue()),
                    (a, b) -> {
                        throw new AssertionError();
                    },
                    LinkedHashMap::new));
    }
}
