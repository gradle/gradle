/*
 * Copyright 2017 the original author or authors.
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
package org.gradle.internal.execution.model.annotations;

import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Optional;
import org.gradle.internal.properties.InputFilePropertyType;
import org.gradle.internal.properties.annotations.PropertyMetadata;
import org.gradle.internal.reflect.validation.TypeValidationContext;

import static org.gradle.internal.execution.model.annotations.FileAnnotationPropertyTypeValidation.LocationKind.DIRECTORY;
import static org.gradle.internal.execution.model.annotations.FileAnnotationPropertyTypeValidation.LocationKind.FILE_COLLECTION;
import static org.gradle.internal.execution.model.annotations.FileAnnotationPropertyTypeValidation.validateNotOfKind;
import static org.gradle.internal.execution.model.annotations.ModifierAnnotationCategory.INCREMENTAL;
import static org.gradle.internal.execution.model.annotations.ModifierAnnotationCategory.NORMALIZATION;
import static org.gradle.internal.execution.model.annotations.ModifierAnnotationCategory.NORMALIZE_LINE_ENDINGS;
import static org.gradle.internal.execution.model.annotations.ModifierAnnotationCategory.OPTIONAL;
import static org.gradle.internal.execution.model.annotations.ModifierAnnotationCategory.REPLACES_EAGER_PROPERTY;

public class InputFilePropertyAnnotationHandler extends AbstractInputFilePropertyAnnotationHandler {
    public InputFilePropertyAnnotationHandler() {
        super(
            InputFile.class,
            InputFilePropertyType.FILE,
            ModifierAnnotationCategory.annotationsOf(INCREMENTAL, NORMALIZATION, OPTIONAL, NORMALIZE_LINE_ENDINGS, REPLACES_EAGER_PROPERTY)
        );
    }

    @Override
    public void validatePropertyMetadata(PropertyMetadata propertyMetadata, TypeValidationContext validationContext) {
        super.validatePropertyMetadata(propertyMetadata, validationContext);
        boolean isCollection = validateNotOfKind(
            propertyMetadata.isAnnotationPresent(Optional.class) ? validationContext::visitPropertyWarning : validationContext::visitPropertyError,
            getAnnotationType(), "a regular file", FILE_COLLECTION, propertyMetadata,
            "Annotate with @InputFiles for collections of files",
            "Change the property type to RegularFileProperty for a single regular file"
        );
        if (!isCollection) {
            validateNotOfKind(validationContext::visitPropertyWarning, getAnnotationType(), "a regular file", DIRECTORY, propertyMetadata,
                "Annotate with @InputDirectory for directories",
                "Change the property type to hold regular files, for example RegularFileProperty or ListProperty<RegularFile>"
            );
        }
    }
}
