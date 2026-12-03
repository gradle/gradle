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

import java.util.Set;

/**
 * Decides whether the tests of a class may be retried.
 */
final class RetryFilter {

    private final ClassAnnotationInspector annotationInspector;
    private final ClassNameGlobs includeClasses;
    private final ClassNameGlobs includeAnnotationClasses;
    private final ClassNameGlobs excludeClasses;
    private final ClassNameGlobs excludeAnnotationClasses;

    RetryFilter(ClassAnnotationInspector annotationInspector, TestRetryTaskExtension.Filter filter) {
        this.annotationInspector = annotationInspector;
        this.includeClasses = new ClassNameGlobs(filter.getIncludeClasses().get());
        this.includeAnnotationClasses = new ClassNameGlobs(filter.getIncludeAnnotationClasses().get());
        this.excludeClasses = new ClassNameGlobs(filter.getExcludeClasses().get());
        this.excludeAnnotationClasses = new ClassNameGlobs(filter.getExcludeAnnotationClasses().get());
    }

    boolean canRetry(String className) {
        if (!includeClasses.isEmpty() && !includeClasses.anyMatch(className)) {
            return false;
        }
        if (excludeClasses.anyMatch(className)) {
            return false;
        }
        // Reading annotations is expensive, only do it when there are annotation patterns
        if (includeAnnotationClasses.isEmpty() && excludeAnnotationClasses.isEmpty()) {
            return true;
        }
        Set<String> annotations = annotationInspector.getClassAnnotations(className);
        if (!includeAnnotationClasses.isEmpty() && !includeAnnotationClasses.anyMatch(annotations)) {
            return false;
        }
        return !excludeAnnotationClasses.anyMatch(annotations);
    }
}
