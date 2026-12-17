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

package org.gradle.api.internal.provider;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.provider.views.ListPropertyListView;
import org.gradle.api.internal.provider.views.MapPropertyMapView;
import org.gradle.api.internal.provider.views.SetPropertySetView;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.HasMultipleValues;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.internal.Cast;
import org.gradle.internal.UncheckedException;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Reads and writes lazy properties with the rules of plain getters and setters.
 *
 * <p>Setting null hides the convention, so the getter returns null afterwards.</p>
 */
public final class EagerViews {

    private EagerViews() {
    }

    public static <T> void set(Property<T> property, @Nullable T value) {
        if (value == null) {
            property.set(Providers.<T>notDefined());
        } else {
            property.set(value);
        }
    }

    public static <T> void set(ListProperty<T> property, @Nullable Iterable<? extends T> value) {
        if (value == null) {
            property.set(Providers.<List<T>>notDefined());
        } else if (value instanceof ListPropertyListView) {
            // The value can be a view of this property
            property.set(new ArrayList<>((ListPropertyListView<? extends T>) value));
        } else {
            property.set(value);
        }
    }

    public static <K, V> void set(MapProperty<K, V> property, @Nullable Map<? extends K, ? extends V> value) {
        if (value == null) {
            property.set(Providers.<Map<K, V>>notDefined());
        } else if (value instanceof MapPropertyMapView) {
            // The value can be a view of this property
            property.set(new LinkedHashMap<>(value));
        } else {
            property.set(value);
        }
    }

    public static void set(ConfigurableFileCollection files, @Nullable FileCollection value) {
        if (value == null) {
            files.setFrom();
        } else {
            files.setFrom(value);
        }
    }

    public static @Nullable File get(DirectoryProperty directory) {
        return directory.getAsFile().getOrNull();
    }

    /**
     * A list that writes through to the property, or null when the property has no value.
     */
    public static <T> @Nullable List<T> get(ListProperty<T> property) {
        return property.isPresent() ? new AppendingListView<>(property) : null;
    }

    /**
     * A set that writes through to the property. Adding elements keeps the convention.
     */
    public static <T> Set<T> get(SetProperty<T> property) {
        return new AppendingSetView<>(property);
    }

    /**
     * Adds the elements and keeps the convention, as adding to a collection of an eager object kept its default elements.
     */
    public static <T> void appendAll(HasMultipleValues<T> property, Iterable<? extends T> elements) {
        Cast.<CollectionPropertyInternal<T, ?>>uncheckedNonnullCast(property).appendAll(elements);
    }

    /**
     * A map that writes through to the property.
     * Adding entries keeps the convention and does not evaluate the property, so {@code put} always returns null.
     */
    public static <K, V> Map<K, V> get(MapProperty<K, V> property) {
        return new InsertingMapView<>(property);
    }

    /**
     * Returns null when nothing is declared, and the declared collection when there is only one.
     * Never returns the lazy collection itself, so that {@code classpath = classpath + more} does not create a cycle.
     */
    public static @Nullable FileCollection get(ConfigurableFileCollection files, ObjectFactory objects) {
        Set<Object> sources = files.getFrom();
        if (sources.isEmpty()) {
            return null;
        }
        if (sources.size() == 1) {
            Object source = sources.iterator().next();
            Object value = source instanceof Callable ? UncheckedException.uncheckedCall((Callable<?>) source) : source;
            if (value instanceof FileCollection) {
                return (FileCollection) value;
            }
        }
        return objects.fileCollection().from(sources.toArray());
    }

    private static class InsertingMapView<K, V> extends MapPropertyMapView<K, V> {
        private final MapPropertyInternal<K, V> property;

        InsertingMapView(MapProperty<K, V> property) {
            super(property);
            this.property = Cast.uncheckedNonnullCast(property);
        }

        @Override
        public @Nullable V put(K key, V value) {
            property.insert(key, value);
            return null;
        }

        @Override
        public void putAll(Map<? extends K, ? extends V> entries) {
            property.insertAll(entries);
        }
    }

    private static class AppendingSetView<T> extends SetPropertySetView<T> {
        private final CollectionPropertyInternal<T, Set<T>> property;

        AppendingSetView(SetProperty<T> property) {
            super(property);
            this.property = Cast.uncheckedNonnullCast(property);
        }

        @Override
        public boolean add(T element) {
            boolean added = !contains(element);
            property.append(element);
            return added;
        }
    }

    private static class AppendingListView<T> extends ListPropertyListView<T> {
        private final CollectionPropertyInternal<T, List<T>> property;

        @SuppressWarnings("unchecked")
        AppendingListView(ListProperty<T> property) {
            super(property);
            this.property = (CollectionPropertyInternal<T, List<T>>) property;
        }

        @Override
        public boolean add(T element) {
            // Keeps the elements of the convention and does not evaluate the property
            property.append(element);
            return true;
        }
    }
}
