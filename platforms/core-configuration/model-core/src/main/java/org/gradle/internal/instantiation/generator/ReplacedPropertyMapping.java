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

import com.google.common.primitives.Primitives;
import com.google.common.reflect.TypeToken;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileSystemLocationProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ReplacedByType;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.lang.reflect.TypeVariable;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The supported ways to implement an eager property of a type annotated with {@link org.gradle.api.model.ReplacedByType}
 * using a lazy property of the replacement type.
 */
@NullMarked
enum ReplacedPropertyMapping {
    VALUE(Property.class, "getValue", "setValue"),
    LIST(ListProperty.class, "getList", "setList"),
    SET(SetProperty.class, "getSet", "setSet"),
    MAP(MapProperty.class, "getMap", "setMap"),
    FILE(FileSystemLocationProperty.class, "getFile", "setFile"),
    FILE_COLLECTION(ConfigurableFileCollection.class, "getFileCollection", "setFileCollection"),
    FILE_SET(ConfigurableFileCollection.class, "getFileSet", "setFileSet"),

    /**
     * Both properties have the same type, so the getter returns the value of the new property.
     */
    SAME,

    /**
     * The eager type is replaced by the type of the new property.
     */
    NESTED,

    /**
     * Both properties are containers, and the element type of the eager one is replaced by the element type of the new one.
     */
    CONTAINER;

    /**
     * The type of the lazy property accepted by the accessor methods, or {@code null} for read-only mappings.
     */
    @Nullable
    final Class<?> lazyType;

    /**
     * The name of the static method of {@link ReplacedTypeSupport} that implements the getter, or {@code null} for read-only mappings.
     */
    @Nullable
    final String getterName;

    /**
     * The name of the static method of {@link ReplacedTypeSupport} that implements the setter, or {@code null} for read-only mappings.
     */
    @Nullable
    final String setterName;

    ReplacedPropertyMapping() {
        this.lazyType = null;
        this.getterName = null;
        this.setterName = null;
    }

    ReplacedPropertyMapping(Class<?> lazyType, String getterName, String setterName) {
        this.lazyType = lazyType;
        this.getterName = getterName;
        this.setterName = setterName;
    }

    /**
     * Whether the eager property cannot have a setter.
     */
    boolean isReadOnly() {
        return this == SAME || this == NESTED || this == CONTAINER;
    }

    /**
     * Returns the mapping between the given property types, or {@code null} when they are not compatible.
     */
    @Nullable
    static ReplacedPropertyMapping between(TypeToken<?> eagerType, TypeToken<?> lazyType) {
        Class<?> eager = Primitives.wrap(eagerType.getRawType());
        Class<?> lazy = lazyType.getRawType();
        if (eagerType.equals(lazyType)) {
            return SAME;
        }
        if (isReplacedBy(eager, lazy)) {
            return NESTED;
        }
        if (eager == NamedDomainObjectContainer.class && lazy == NamedDomainObjectContainer.class) {
            return isReplacedBy(elementType(eagerType), elementType(lazyType)) ? CONTAINER : null;
        }
        if (lazy == Property.class) {
            return lazyType.resolveType(Property.class.getTypeParameters()[0]).getRawType() == eager ? VALUE : null;
        }
        if (lazy == ListProperty.class) {
            return eager == List.class && haveSameTypeArguments(eagerType, lazyType) ? LIST : null;
        }
        if (lazy == SetProperty.class) {
            return eager == Set.class && haveSameTypeArguments(eagerType, lazyType) ? SET : null;
        }
        if (lazy == MapProperty.class) {
            return eager == Map.class && haveSameTypeArguments(eagerType, lazyType) ? MAP : null;
        }
        if (lazy == RegularFileProperty.class || lazy == DirectoryProperty.class) {
            return eager == File.class ? FILE : null;
        }
        if (lazy == ConfigurableFileCollection.class) {
            if (eager == FileCollection.class) {
                return FILE_COLLECTION;
            }
            // Lists are not supported because file collections do not keep duplicates
            if (eager == Set.class && eagerType.resolveType(Set.class.getTypeParameters()[0]).getRawType() == File.class) {
                return FILE_SET;
            }
        }
        return null;
    }

    /**
     * Returns the raw element type of the given {@link NamedDomainObjectContainer} type.
     */
    static Class<?> elementType(TypeToken<?> containerType) {
        return containerType.resolveType(NamedDomainObjectContainer.class.getTypeParameters()[0]).getRawType();
    }

    private static boolean isReplacedBy(Class<?> type, Class<?> replacementType) {
        ReplacedByType annotation = type.getAnnotation(ReplacedByType.class);
        return annotation != null && annotation.value() == replacementType;
    }

    private static boolean haveSameTypeArguments(TypeToken<?> eagerType, TypeToken<?> lazyType) {
        TypeVariable<?>[] eagerParameters = eagerType.getRawType().getTypeParameters();
        TypeVariable<?>[] lazyParameters = lazyType.getRawType().getTypeParameters();
        for (int i = 0; i < eagerParameters.length; i++) {
            if (eagerType.resolveType(eagerParameters[i]).getRawType() != lazyType.resolveType(lazyParameters[i]).getRawType()) {
                return false;
            }
        }
        return true;
    }
}
