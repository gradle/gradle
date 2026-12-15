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

import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.internal.Cast;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the value of a Javadoc option is stored: a plain field, or a lazy property of the task's parameters.
 *
 * <p>Each kind keeps the read and write behavior of the plain option for the same kind of value.</p>
 */
@NullMarked
public abstract class JavadocOptionValue<T> {

    @Nullable
    public abstract T get();

    public abstract void set(@Nullable T value);

    public static <T> JavadocOptionValue<T> inField(@Nullable T initialValue) {
        return new FieldValue<>(initialValue);
    }

    public static <T> JavadocOptionValue<T> of(Property<T> property) {
        return new PropertyValue<>(property);
    }

    /**
     * Like the list options of the option file: setting null empties the list, so the getter never returns null.
     */
    public static <E> JavadocOptionValue<List<E>> clearingList(ListProperty<E> property) {
        return new ClearingListValue<>(property);
    }

    /**
     * Like a list stored in a field: setting null stores null, and the getter then returns null.
     */
    public static <E> JavadocOptionValue<List<E>> nullableList(ListProperty<E> property) {
        return new NullableListValue<>(property);
    }

    public static <K, V> JavadocOptionValue<Map<K, V>> nullableMap(MapProperty<K, V> property) {
        return new NullableMapValue<>(property);
    }

    /**
     * Copies lists and maps, and the lists in a map, so a snapshot shares nothing with the parameters.
     */
    @Nullable
    public static <T> T copyOf(@Nullable T value) {
        if (value instanceof List) {
            return Cast.uncheckedCast(new ArrayList<>((List<?>) value));
        }
        if (value instanceof Map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                copy.put(entry.getKey(), copyOf(entry.getValue()));
            }
            return Cast.uncheckedCast(copy);
        }
        return value;
    }

    private static final class FieldValue<T> extends JavadocOptionValue<T> {
        @Nullable
        private T value;

        FieldValue(@Nullable T value) {
            this.value = value;
        }

        @Override
        @Nullable
        public T get() {
            return value;
        }

        @Override
        public void set(@Nullable T value) {
            this.value = value;
        }
    }

    private static final class PropertyValue<T> extends JavadocOptionValue<T> {
        private final Property<T> property;

        PropertyValue(Property<T> property) {
            this.property = property;
        }

        @Override
        @Nullable
        public T get() {
            return property.getOrNull();
        }

        @Override
        public void set(@Nullable T value) {
            EagerPropertySupport.setEager(property, value);
        }
    }

    private static final class ClearingListValue<E> extends JavadocOptionValue<List<E>> {
        private final ListProperty<E> property;

        ClearingListValue(ListProperty<E> property) {
            this.property = property;
        }

        @Override
        public List<E> get() {
            return EagerPropertySupport.conventionKeepingView(property);
        }

        @Override
        public void set(@Nullable List<E> value) {
            if (value == null) {
                property.empty();
            } else {
                EagerPropertySupport.setEager(property, value);
            }
        }
    }

    private static final class NullableListValue<E> extends JavadocOptionValue<List<E>> {
        private final ListProperty<E> property;

        NullableListValue(ListProperty<E> property) {
            this.property = property;
        }

        @Override
        @Nullable
        public List<E> get() {
            return property.isPresent() ? EagerPropertySupport.conventionKeepingView(property) : null;
        }

        @Override
        public void set(@Nullable List<E> value) {
            EagerPropertySupport.setEager(property, value);
        }
    }

    private static final class NullableMapValue<K, V> extends JavadocOptionValue<Map<K, V>> {
        private final MapProperty<K, V> property;

        NullableMapValue(MapProperty<K, V> property) {
            this.property = property;
        }

        @Override
        @Nullable
        public Map<K, V> get() {
            return property.isPresent() ? EagerPropertySupport.conventionKeepingView(property) : null;
        }

        @Override
        public void set(@Nullable Map<K, V> value) {
            EagerPropertySupport.setEager(property, value);
        }
    }
}
