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

package org.gradle.internal.instantiation.generator;

import com.google.common.base.Defaults;
import com.google.common.primitives.Primitives;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileSystemLocationProperty;
import org.gradle.api.internal.provider.Providers;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.SetProperty;
import org.gradle.internal.instantiation.generator.ReplacedPropertyViews.FileSetView;
import org.gradle.internal.instantiation.generator.ReplacedPropertyViews.ListView;
import org.gradle.internal.instantiation.generator.ReplacedPropertyViews.MapView;
import org.gradle.internal.instantiation.generator.ReplacedPropertyViews.SetView;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Used by the generated implementations of types annotated with {@link org.gradle.api.model.ReplacedByType}.
 *
 * @see ReplacedPropertyMapping
 */
@NullMarked
@SuppressWarnings("unused") // Called from generated code
public class ReplacedTypeSupport {
    /**
     * Returns the value of the provider, or the Java default value of the given primitive type when the provider has no value.
     */
    public static Object getOrDefault(Provider<?> provider, Class<?> wrapperType) {
        Object value = provider.getOrNull();
        return value != null ? value : Defaults.defaultValue(Primitives.unwrap(wrapperType));
    }

    @Nullable
    public static Object getValue(Property<?> property) {
        return property.getOrNull();
    }

    /**
     * Sets the value of the property. Unlike {@link Property#set(Object)}, {@code null} does not restore the convention,
     * because the getter of an eager property returns {@code null} after its setter is called with {@code null}.
     */
    public static void setValue(Property<Object> property, @Nullable Object value) {
        if (value == null) {
            property.set(Providers.notDefined());
        } else {
            property.set(value);
        }
    }

    @Nullable
    public static Object getFile(FileSystemLocationProperty<?> property) {
        return property.getAsFile().getOrNull();
    }

    /**
     * Sets the location of the property. As for {@link #setValue(Property, Object)}, {@code null} does not restore the convention.
     */
    public static void setFile(FileSystemLocationProperty<?> property, @Nullable Object file) {
        if (file == null) {
            property.set(Providers.notDefined());
        } else {
            property.set((File) file);
        }
    }

    public static Object getFileCollection(ConfigurableFileCollection collection) {
        return collection;
    }

    /**
     * Sets the contents of the collection, which can be derived from its current contents, for example by {@code files += other}.
     */
    public static void setFileCollection(ConfigurableFileCollection collection, @Nullable Object files) {
        if (files == null) {
            collection.setFrom();
        } else {
            collection.setFrom(files);
        }
    }

    public static Object getFileSet(ConfigurableFileCollection collection) {
        return new FileSetView(collection);
    }

    public static void setFileSet(ConfigurableFileCollection collection, @Nullable Object files) {
        if (files instanceof FileSetView && ((FileSetView) files).collection == collection) {
            // Assigned to itself
            return;
        }
        setFileCollection(collection, files);
    }

    /**
     * Returns a mutable list, or {@code null} when the property has no value.
     */
    @Nullable
    public static Object getList(ListProperty<?> property) {
        return property.isPresent() ? new ListView<>(property) : null;
    }

    /**
     * Sets the elements of the property. As for {@link #setValue(Property, Object)}, {@code null} does not restore the convention.
     */
    public static void setList(ListProperty<Object> property, @Nullable Object elements) {
        if (elements == null) {
            property.set(Providers.notDefined());
        } else if (!(elements instanceof ListView) || ((ListView<?>) elements).property != property) {
            property.set((List<?>) elements);
        }
    }

    /**
     * Returns a mutable set, or {@code null} when the property has no value.
     */
    @Nullable
    public static Object getSet(SetProperty<?> property) {
        return property.isPresent() ? new SetView<>(property) : null;
    }

    /**
     * Sets the elements of the property. As for {@link #setValue(Property, Object)}, {@code null} does not restore the convention.
     */
    public static void setSet(SetProperty<Object> property, @Nullable Object elements) {
        if (elements == null) {
            property.set(Providers.notDefined());
        } else if (!(elements instanceof SetView) || ((SetView<?>) elements).property != property) {
            property.set((Set<?>) elements);
        }
    }

    /**
     * Returns a mutable map, or {@code null} when the property has no value.
     */
    @Nullable
    public static Object getMap(MapProperty<?, ?> property) {
        return property.isPresent() ? new MapView<>(property) : null;
    }

    /**
     * Sets the entries of the property. As for {@link #setValue(Property, Object)}, {@code null} does not restore the convention.
     */
    public static void setMap(MapProperty<Object, Object> property, @Nullable Object entries) {
        if (entries == null) {
            property.set(Providers.notDefined());
        } else if (!(entries instanceof MapView) || ((MapView<?, ?>) entries).property != property) {
            property.set((Map<?, ?>) entries);
        }
    }
}
