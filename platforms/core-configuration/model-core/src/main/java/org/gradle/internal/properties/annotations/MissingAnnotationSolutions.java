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
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    static List<String> forPropertyType(TypeToken<?> propertyType, Set<Class<? extends Annotation>> supportedAnnotations, String annotationKindDisplayName) {
        ValueKind kind = classify(propertyType);
        String candidates = kind.annotations.stream()
            .filter(supportedAnnotations::contains)
            .map(annotation -> "@" + annotation.getSimpleName())
            .collect(DefaultTypeMetadataStore.forDisplay());
        if (candidates.isEmpty()) {
            return ImmutableList.of("Add " + annotationKindDisplayName);
        }
        if (kind == ValueKind.BEAN) {
            // A bean might also be a plain value that should be tracked as a whole
            return ImmutableList.of("Annotate it with " + candidates + " if its type has annotated properties", "Add " + annotationKindDisplayName);
        }
        return ImmutableList.of("Annotate it with " + candidates);
    }

    private static ValueKind classify(TypeToken<?> type) {
        return classify(type, new HashSet<>());
    }

    private static ValueKind classify(TypeToken<?> type, Set<TypeToken<?>> enclosingTypes) {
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
        // A type can contain itself, e.g. a tree node that is an Iterable of nodes
        if (!enclosingTypes.add(type)) {
            return ValueKind.UNKNOWN;
        }
        if (Provider.class.isAssignableFrom(rawType)) {
            TypeToken<?> valueType = type.resolveType(Provider.class.getTypeParameters()[0]);
            if (BuildService.class.isAssignableFrom(valueType.getRawType())) {
                return ValueKind.SERVICE_REFERENCE;
            }
            return classify(valueType, enclosingTypes);
        }
        if (Iterable.class.isAssignableFrom(rawType)) {
            return inCollection(classify(type.resolveType(Iterable.class.getTypeParameters()[0]), enclosingTypes));
        }
        if (Map.class.isAssignableFrom(rawType)) {
            return inMap(classify(type.resolveType(Map.class.getTypeParameters()[1]), enclosingTypes));
        }
        TypeToken<?> componentType = type.getComponentType();
        if (componentType != null) {
            return inArray(classify(componentType, enclosingTypes));
        }
        // @ServiceReference only works on a Provider of a build service
        if (BuildService.class.isAssignableFrom(rawType) || rawType == Object.class) {
            return ValueKind.UNKNOWN;
        }
        if (rawType.isPrimitive() || rawType.isEnum()) {
            return ValueKind.SCALAR;
        }
        if (NestedValidationUtil.isSupportedBeanType(rawType)) {
            return ValueKind.BEAN;
        }
        // @Input falls back to Java serialization for types it does not snapshot natively
        if (Serializable.class.isAssignableFrom(rawType)) {
            return ValueKind.SCALAR;
        }
        return ValueKind.UNKNOWN;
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
                return element;
            default:
                return ValueKind.UNKNOWN;
        }
    }

    private static ValueKind inArray(ValueKind component) {
        // @Nested does not unpack arrays
        if (component == ValueKind.BEAN) {
            return ValueKind.UNKNOWN;
        }
        return inCollection(component);
    }

    private static ValueKind inMap(ValueKind value) {
        // Only output annotations unpack a map, and only when each value is a single location
        switch (value) {
            case REGULAR_FILE:
                return ValueKind.MAPPED_FILES;
            case DIRECTORY:
                return ValueKind.MAPPED_DIRECTORIES;
            case FILE_OR_DIRECTORY:
                return ValueKind.MAPPED_FILES_OR_DIRECTORIES;
            case SCALAR:
            case BEAN:
                return value;
            default:
                return ValueKind.UNKNOWN;
        }
    }
}
