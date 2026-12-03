/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.api.internal.tasks.testing.retry;

import org.gradle.testretry.TestRetryTaskExtension;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Decides whether a test class must be retried as a whole when one of its tests fails.
 */
final class ClassRetryMatcher {

    private static final List<String> IMPLICIT_INCLUDE_ANNOTATION_CLASSES = Arrays.asList(
        // Spock's @Stepwise annotated classes must be retried as a whole
        "spock.lang.Stepwise",
        // Develocity testing annotations
        "com.gradle.enterprise.testing.annotations.ClassRetry",
        "com.gradle.develocity.testing.annotations.ClassRetry"
    );

    private final ClassAnnotationInspector annotationInspector;
    private final ClassNameGlobs includeClasses;
    private final ClassNameGlobs includeAnnotationClasses;

    ClassRetryMatcher(ClassAnnotationInspector annotationInspector, TestRetryTaskExtension.ClassRetryCriteria criteria) {
        Set<String> annotationClasses = new HashSet<>(IMPLICIT_INCLUDE_ANNOTATION_CLASSES);
        annotationClasses.addAll(criteria.getIncludeAnnotationClasses().get());
        this.annotationInspector = annotationInspector;
        this.includeClasses = new ClassNameGlobs(criteria.getIncludeClasses().get());
        this.includeAnnotationClasses = new ClassNameGlobs(annotationClasses);
    }

    boolean retryWholeClass(String className) {
        if (includeClasses.anyMatch(className)) {
            return true;
        }
        return includeAnnotationClasses.anyMatch(annotationInspector.getClassAnnotations(className));
    }
}
