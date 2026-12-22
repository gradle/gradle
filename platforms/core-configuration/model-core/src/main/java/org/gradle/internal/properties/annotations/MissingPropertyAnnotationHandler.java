/*
 * Copyright 2024 the original author or authors.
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
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.internal.reflect.annotations.PropertyAnnotationMetadata;
import org.gradle.internal.reflect.validation.TypeValidationContext;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.gradle.internal.deprecation.Documentation.userManual;

/**
 * A handler for properties discovered without a valid annotation.
 */
public interface MissingPropertyAnnotationHandler {
    void handleMissingPropertyAnnotation(
        TypeValidationContext context,
        PropertyAnnotationMetadata annotationMetadata,
        String displayName,
        Set<Class<? extends Annotation>> supportedAnnotations,
        Predicate<Class<?>> hasAnnotatedProperties
    );

    MissingPropertyAnnotationHandler DO_NOTHING = (context, annotationMetadata, displayName, supportedAnnotations, hasAnnotatedProperties) -> {};


    MissingPropertyAnnotationHandler MISSING_INPUT_OUTPUT_HANDLER = (context, annotationMetadata, displayName, supportedAnnotations, hasAnnotatedProperties) ->
        reportMissingAnnotation(context, annotationMetadata, supportedAnnotations, () -> MissingAnnotationSolutions.forPropertyType(annotationMetadata.getDeclaredReturnType(), supportedAnnotations, hasAnnotatedProperties, displayName), displayName);

    /**
     * For contexts whose annotations do not follow from the property type, e.g. a transform action.
     */
    MissingPropertyAnnotationHandler MISSING_INPUT_OUTPUT_HANDLER_WITHOUT_TYPE_SUGGESTIONS = (context, annotationMetadata, displayName, supportedAnnotations, hasAnnotatedProperties) ->
        reportMissingAnnotation(context, annotationMetadata, supportedAnnotations, () -> ImmutableList.of("Add " + displayName), displayName);

    static void reportMissingAnnotation(
        TypeValidationContext context,
        PropertyAnnotationMetadata annotationMetadata,
        Set<Class<? extends Annotation>> supportedAnnotations,
        Supplier<List<String>> annotationSolutions,
        String displayName
    ) {
        context.visitPropertyError(problem -> {
            final String missingAnnotation = "MISSING_ANNOTATION";
            problem
                .forProperty(annotationMetadata.getPropertyName())
                .id(problem.getGradleGroup().getPluginValidation().problemId("Missing annotation"))
                .contextualLabel("is missing " + displayName)
                .documentedAt(userManual("validation_problems", missingAnnotation.toLowerCase(Locale.ROOT)));
            boolean canBeInternal = supportedAnnotations.contains(Internal.class);
            if (annotationMetadata.isAnnotationPresent(Optional.class)) {
                problem.details("@Optional is a modifier annotation and has no effect without an input or output annotation");
                annotationSolutions.get().forEach(problem::solution);
                if (canBeInternal) {
                    problem.solution("Replace @Optional with @Internal for ignoring this property");
                }
            } else {
                problem.details("Properties must be annotated so that Gradle knows how to handle them during up-to-date checking");
                annotationSolutions.get().forEach(problem::solution);
                if (canBeInternal) {
                    problem.solution("Mark it as @Internal");
                }
            }
        });
    }
}
