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

package org.gradle.api.tasks.javadoc.internal;

import org.gradle.external.javadoc.JavadocOptionFileOption;
import org.gradle.external.javadoc.StandardJavadocDocletOptions;

import java.io.File;
import java.io.IOException;
import java.util.Collection;

/**
 * The copy of the options that a {@link org.gradle.api.tasks.javadoc.Javadoc} task passes to the javadoc tool.
 */
public class TaskJavadocOptions extends StandardJavadocDocletOptions {

    public TaskJavadocOptions(StandardJavadocDocletOptions original) {
        super(original);
    }

    /**
     * Writes the options file, making relative paths in the values of known path options absolute against the given directory.
     */
    public void write(File outputFile, File baseDirectory) throws IOException {
        optionFile.write(outputFile, baseDirectory);
    }

    /**
     * Returns whether the option with the given name has a value that javadoc gets, for example a non-empty string.
     * <p>
     * Unlike the getters for known options, this also sees options that a build script added again with {@code addStringOption} and similar methods.
     */
    public boolean hasValue(String optionName) {
        JavadocOptionFileOption<?> option = optionFile.getOptions().get(optionName);
        if (option == null) {
            return false;
        }
        Object value = option.getValue();
        if (value instanceof String) {
            return !((String) value).isEmpty();
        }
        if (value instanceof Collection) {
            return !((Collection<?>) value).isEmpty();
        }
        return value != null;
    }
}
