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

package org.gradle.api.tasks.compile;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.ParametersAttachSupport;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.Serializable;
import java.util.List;

/**
 * Where an eager compile option keeps its value.
 *
 * <p>An option starts in a plain field. When the options are attached to a parameters object, the option moves
 * to a lazy property of it, so the option has one storage at any time.</p>
 *
 * <p>Only the field storage can be serialized. The copies of the options that are sent to a compiler worker
 * are created with {@code new}, so they always store in fields.</p>
 */
@NullMarked
abstract class CompileOptionStorage<T> implements Serializable {

    @Nullable
    abstract T get();

    abstract void set(@Nullable T value);

    /**
     * Whether the value was set, and must not be lost when the option moves.
     */
    abstract boolean isExplicit();

    static <T> CompileOptionStorage<T> inField(@Nullable T initialValue) {
        return new FieldStorage<>(initialValue);
    }

    CompileOptionStorage<T> movedTo(Property<T> property) {
        if (isExplicit() && ParametersAttachSupport.canReceive(property)) {
            EagerPropertySupport.setEager(property, get());
        }
        return new PropertyStorage<>(property);
    }

    static CompileOptionStorage<File> movedTo(CompileOptionStorage<File> storage, DirectoryProperty property) {
        if (storage.isExplicit() && ParametersAttachSupport.canReceive(property)) {
            property.fileValue(storage.get());
        }
        return new DirectoryStorage(property);
    }

    /**
     * The getter of a list option returns a live view of the property, or null when the option was set to null.
     */
    static <E> CompileOptionStorage<List<E>> movedTo(CompileOptionStorage<List<E>> storage, ListProperty<E> property) {
        if (storage.isExplicit() && ParametersAttachSupport.canReceive(property)) {
            EagerPropertySupport.setEager(property, storage.get());
        }
        return new ListPropertyStorage<>(property);
    }

    private static final class FieldStorage<T> extends CompileOptionStorage<T> {
        private static final long serialVersionUID = 0;

        @Nullable
        private T value;
        private boolean explicit;

        FieldStorage(@Nullable T value) {
            this.value = value;
        }

        @Override
        @Nullable
        T get() {
            return value;
        }

        @Override
        void set(@Nullable T value) {
            this.value = value;
            this.explicit = true;
        }

        @Override
        boolean isExplicit() {
            // A list that was changed through the getter counts as set
            return explicit || (value instanceof List && !((List<?>) value).isEmpty());
        }
    }

    private static final class PropertyStorage<T> extends CompileOptionStorage<T> {
        private static final long serialVersionUID = 0;

        private final Property<T> property;

        PropertyStorage(Property<T> property) {
            this.property = property;
        }

        @Override
        @Nullable
        T get() {
            return property.getOrNull();
        }

        @Override
        void set(@Nullable T value) {
            EagerPropertySupport.setEager(property, value);
        }

        @Override
        boolean isExplicit() {
            return ParametersAttachSupport.hasExplicitValue(property);
        }
    }

    private static final class DirectoryStorage extends CompileOptionStorage<File> {
        private static final long serialVersionUID = 0;

        private final DirectoryProperty property;

        DirectoryStorage(DirectoryProperty property) {
            this.property = property;
        }

        @Override
        @Nullable
        File get() {
            return property.getAsFile().getOrNull();
        }

        @Override
        void set(@Nullable File value) {
            property.fileValue(value);
        }

        @Override
        boolean isExplicit() {
            return ParametersAttachSupport.hasExplicitValue(property);
        }
    }

    private static final class ListPropertyStorage<E> extends CompileOptionStorage<List<E>> {
        private static final long serialVersionUID = 0;

        private final ListProperty<E> property;

        ListPropertyStorage(ListProperty<E> property) {
            this.property = property;
        }

        @Override
        @Nullable
        List<E> get() {
            return property.isPresent() ? EagerPropertySupport.conventionKeepingView(property) : null;
        }

        @Override
        void set(@Nullable List<E> value) {
            EagerPropertySupport.setEager(property, value);
        }

        @Override
        boolean isExplicit() {
            return ParametersAttachSupport.hasExplicitValue(property);
        }
    }
}
