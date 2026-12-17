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

package org.gradle.internal.properties.annotations;

import com.google.common.collect.ImmutableList;
import com.google.common.reflect.TypeToken;
import org.gradle.api.Named;
import org.gradle.api.Task;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Provider;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectories;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.OutputFiles;

import java.io.File;
import java.io.Serializable;
import java.lang.annotation.Annotation;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.URL;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

/**
 * Suggests annotations for an unannotated property based on its declared type.
 */
final class MissingAnnotationSolutions {

    private enum ValueKind {
        SCALAR(Input.class),
        REGULAR_FILE(InputFile.class, OutputFile.class),
        DIRECTORY(InputDirectory.class, OutputDirectory.class),
        FILE_OR_DIRECTORY(InputFile.class, InputDirectory.class, OutputFile.class, OutputDirectory.class),
        FILES(InputFiles.class, OutputFiles.class),
        DIRECTORIES(InputFiles.class, OutputDirectories.class),
        FILES_OR_DIRECTORIES(InputFiles.class, OutputFiles.class, OutputDirectories.class),
        MAPPED_FILES(OutputFiles.class),
        MAPPED_DIRECTORIES(OutputDirectories.class),
        MAPPED_FILES_OR_DIRECTORIES(OutputFiles.class, OutputDirectories.class),
        SERVICE_REFERENCE(ServiceReference.class),
        BEAN(Nested.class),
        UNANNOTATED_BEAN(Nested.class),
        UNSUPPORTED,
        UNKNOWN;

        private final ImmutableList<Class<?>> annotations;

        ValueKind(Class<?>... annotations) {
            this.annotations = ImmutableList.copyOf(annotations);
        }
    }

    private MissingAnnotationSolutions() {
    }

    /**
     * Returns the solutions for adding an annotation, mentioning only annotations
     * from {@code supportedAnnotations}, as not every annotation is valid in every context.
     */
    static List<String> forPropertyType(TypeToken<?> propertyType, Set<Class<? extends Annotation>> supportedAnnotations, Predicate<Class<?>> hasAnnotatedProperties, String annotationKindDisplayName) {
        ValueKind kind = classify(propertyType, hasAnnotatedProperties, new HashSet<>());
        switch (kind) {
            case UNKNOWN:
                return ImmutableList.of("Add " + annotationKindDisplayName);
            case UNSUPPORTED:
                return ImmutableList.of("Add " + annotationKindDisplayName + " and change its type to one that annotation supports");
            case UNANNOTATED_BEAN:
                if (supportedAnnotations.contains(Nested.class)) {
                    return ImmutableList.of("Annotate it with @Nested and annotate the properties of the nested type", "Add " + annotationKindDisplayName + " and change its type to one that annotation supports");
                }
                return ImmutableList.of("Add " + annotationKindDisplayName + " and change its type to one that annotation supports");
            default:
                String candidates = kind.annotations.stream()
                    .filter(supportedAnnotations::contains)
                    .map(annotation -> "@" + annotation.getSimpleName())
                    .collect(DefaultTypeMetadataStore.forDisplay());
                // E.g. transform parameters have no output annotations
                if (candidates.isEmpty()) {
                    return ImmutableList.of("Add " + annotationKindDisplayName + " and change its type to one that annotation supports");
                }
                return ImmutableList.of("Annotate it with " + candidates);
        }
    }

    private static ValueKind classify(TypeToken<?> type, Predicate<Class<?>> hasAnnotatedProperties, Set<Class<?>> enclosingTypes) {
        Class<?> rawType = type.getRawType();
        // A type can contain itself, e.g. a tree node that is an Iterable of nodes
        if (!NestedValidationUtil.isSupportedBeanType(rawType)) {
            return kindOf(type, hasAnnotatedProperties, enclosingTypes);
        }
        if (!enclosingTypes.add(rawType)) {
            return ValueKind.UNKNOWN;
        }
        ValueKind kind = kindOf(type, hasAnnotatedProperties, enclosingTypes);
        enclosingTypes.remove(rawType);
        return kind;
    }

    private static ValueKind kindOf(TypeToken<?> type, Predicate<Class<?>> hasAnnotatedProperties, Set<Class<?>> enclosingTypes) {
        Class<?> rawType = type.getRawType();
        if (FileCollection.class.isAssignableFrom(rawType)) {
            return ValueKind.FILES;
        }
        if (RegularFile.class.isAssignableFrom(rawType)) {
            return ValueKind.REGULAR_FILE;
        }
        if (Directory.class.isAssignableFrom(rawType)) {
            return ValueKind.DIRECTORY;
        }
        if (File.class.isAssignableFrom(rawType) || Path.class.isAssignableFrom(rawType) || FileSystemLocation.class.isAssignableFrom(rawType)) {
            return ValueKind.FILE_OR_DIRECTORY;
        }
        if (Provider.class.isAssignableFrom(rawType)) {
            TypeToken<?> valueType = type.resolveType(Provider.class.getTypeParameters()[0]);
            if (BuildService.class.isAssignableFrom(valueType.getRawType())) {
                if (isServiceReferenceType(type.getType())) {
                    return ValueKind.SERVICE_REFERENCE;
                }
                return ValueKind.UNSUPPORTED;
            }
            return classify(valueType, hasAnnotatedProperties, enclosingTypes);
        }
        // Deferred values, including closures, are called before Gradle uses the value
        if (Callable.class.isAssignableFrom(rawType)) {
            ValueKind value = classify(type.resolveType(Callable.class.getTypeParameters()[0]), hasAnnotatedProperties, enclosingTypes);
            // @Nested unpacks only providers
            if (value == ValueKind.BEAN || value == ValueKind.UNANNOTATED_BEAN) {
                return ValueKind.UNSUPPORTED;
            }
            return value;
        }
        if (rawType.isPrimitive() || rawType.isEnum()) {
            return ValueKind.SCALAR;
        }
        // Erased or undeclared types, e.g. wildcards and Groovy's def, can hold any value
        if (rawType == Object.class) {
            return ValueKind.UNKNOWN;
        }
        // Nesting another task would make its inputs and outputs this task's own
        if (Task.class.isAssignableFrom(rawType)) {
            return ValueKind.UNKNOWN;
        }
        // @ServiceReference only works on a Provider of a build service
        if (BuildService.class.isAssignableFrom(rawType)) {
            return ValueKind.UNSUPPORTED;
        }
        TypeToken<?> componentType = type.getComponentType();
        if (componentType != null) {
            return inArray(classify(componentType, hasAnnotatedProperties, enclosingTypes));
        }
        // @Nested walks a type with annotated properties as a bean, even if it is an Iterable or a Map
        if (NestedValidationUtil.isSupportedBeanType(rawType) && hasAnnotatedProperties.test(rawType)) {
            return ValueKind.BEAN;
        }
        if (Iterable.class.isAssignableFrom(rawType)) {
            ValueKind elements = inCollection(classify(type.resolveType(Iterable.class.getTypeParameters()[0]), hasAnnotatedProperties, enclosingTypes));
            if (NestedValidationUtil.isSupportedBeanType(rawType) && !isUnpacked(rawType, elements)) {
                return customType(rawType);
            }
            return elements;
        }
        if (Map.class.isAssignableFrom(rawType)) {
            TypeToken<?> keyType = type.resolveType(Map.class.getTypeParameters()[0]);
            TypeToken<?> valueType = type.resolveType(Map.class.getTypeParameters()[1]);
            return inMap(
                keyType.getRawType(), classify(keyType, hasAnnotatedProperties, enclosingTypes),
                valueType.getRawType(), classify(valueType, hasAnnotatedProperties, enclosingTypes)
            );
        }
        // @Input rejects URL, as its Java serialization is inconsistent
        if (URL.class.isAssignableFrom(rawType)) {
            return ValueKind.UNSUPPORTED;
        }
        // @Input falls back to Java serialization for types it does not snapshot natively
        if (Serializable.class.isAssignableFrom(rawType)) {
            return ValueKind.SCALAR;
        }
        if (NestedValidationUtil.isSupportedBeanType(rawType)) {
            return customType(rawType);
        }
        return ValueKind.UNSUPPORTED;
    }

    /**
     * {@code @ServiceReference} reads the service class from the single type argument of the declared type.
     */
    private static boolean isServiceReferenceType(Type type) {
        if (!(type instanceof ParameterizedType)) {
            return false;
        }
        Type[] typeArguments = ((ParameterizedType) type).getActualTypeArguments();
        return typeArguments.length == 1 && typeArguments[0] instanceof Class;
    }

    private static ValueKind customType(Class<?> rawType) {
        // @Input snapshots managed types, such as named objects, and Gradle types via serializers that are registered elsewhere
        if (rawType.getName().startsWith("org.gradle.") || Named.class.isAssignableFrom(rawType)) {
            return ValueKind.UNKNOWN;
        }
        // @Nested finds no properties on a record, as its accessors are not getters
        if (rawType.getSuperclass() != null && rawType.getSuperclass().getName().equals("java.lang.Record")) {
            return ValueKind.UNSUPPORTED;
        }
        return ValueKind.UNANNOTATED_BEAN;
    }

    private static boolean isUnpacked(Class<?> iterableType, ValueKind elements) {
        switch (elements) {
            case FILES:
            case DIRECTORIES:
            case FILES_OR_DIRECTORIES:
            case BEAN:
            case UNANNOTATED_BEAN:
                return true;
            case SCALAR:
            case UNKNOWN:
                // @Input snapshots only lists and sets element by element, and serializes other types as a whole
                return List.class.isAssignableFrom(iterableType) || Set.class.isAssignableFrom(iterableType) || Serializable.class.isAssignableFrom(iterableType);
            default:
                return false;
        }
    }

    private static ValueKind inCollection(ValueKind element) {
        switch (element) {
            case REGULAR_FILE:
            case FILES:
                return ValueKind.FILES;
            case DIRECTORY:
            case DIRECTORIES:
                return ValueKind.DIRECTORIES;
            case FILE_OR_DIRECTORY:
            case FILES_OR_DIRECTORIES:
                return ValueKind.FILES_OR_DIRECTORIES;
            case SCALAR:
            case BEAN:
            case UNANNOTATED_BEAN:
            case UNKNOWN:
                return element;
            default:
                return ValueKind.UNSUPPORTED;
        }
    }

    private static ValueKind inArray(ValueKind component) {
        // @Nested does not unpack arrays
        if (component == ValueKind.BEAN || component == ValueKind.UNANNOTATED_BEAN) {
            return ValueKind.UNSUPPORTED;
        }
        return inCollection(component);
    }

    private static ValueKind inMap(Class<?> keyType, ValueKind key, Class<?> valueType, ValueKind value) {
        // Only output annotations unpack a map, and only when each value is a single location
        switch (value) {
            case REGULAR_FILE:
                return ValueKind.MAPPED_FILES;
            case DIRECTORY:
                return ValueKind.MAPPED_DIRECTORIES;
            case FILE_OR_DIRECTORY:
                return ValueKind.MAPPED_FILES_OR_DIRECTORIES;
            case BEAN:
            case UNANNOTATED_BEAN:
                if (NestedValidationUtil.isSupportedKeyType(keyType)) {
                    return value;
                }
                if (Serializable.class.isAssignableFrom(valueType)) {
                    return withScalarKeys(key);
                }
                return ValueKind.UNSUPPORTED;
            case SCALAR:
                return withScalarKeys(key);
            case UNKNOWN:
                return ValueKind.UNKNOWN;
            default:
                return ValueKind.UNSUPPORTED;
        }
    }

    private static ValueKind withScalarKeys(ValueKind key) {
        // @Input snapshots the keys of a map as well
        if (key == ValueKind.SCALAR || key == ValueKind.UNKNOWN) {
            return key;
        }
        return ValueKind.UNSUPPORTED;
    }
}
