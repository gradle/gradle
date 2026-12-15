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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;

/**
 * A built-in option whose value lives in a lazy property of the task's parameters.
 *
 * <p>It writes the option file, and creates the copy for the task action, through a plain option of the same kind
 * that holds a copy of the current value. So the option file is the same as for a plain option with that value.</p>
 */
@NullMarked
final class PropertyBackedJavadocOptionFileOption<T> implements JavadocOptionFileOptionInternal<T> {

    // The plain option that the options class created. It gives the name and the kind, and is never changed.
    private final JavadocOptionFileOptionInternal<T> plain;
    private final JavadocOptionValue<T> value;

    PropertyBackedJavadocOptionFileOption(JavadocOptionFileOptionInternal<T> plain, JavadocOptionValue<T> value) {
        this.plain = plain;
        this.value = value;
    }

    @Override
    public String getOption() {
        return plain.getOption();
    }

    @Override
    @Nullable
    public T getValue() {
        return value.get();
    }

    @Override
    public void setValue(@Nullable T value) {
        this.value.set(value);
    }

    @Override
    public void write(JavadocOptionFileWriterContext writerContext) throws IOException {
        duplicate().write(writerContext);
    }

    @Override
    public JavadocOptionFileOptionInternal<T> duplicate() {
        JavadocOptionFileOptionInternal<T> copy = plain.duplicate();
        copy.setValue(JavadocOptionValue.copyOf(value.get()));
        return copy;
    }
}
