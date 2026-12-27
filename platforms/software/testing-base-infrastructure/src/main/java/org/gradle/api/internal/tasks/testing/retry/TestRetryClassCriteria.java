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

import java.io.Serializable;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * The patterns that select the test classes that may be retried, and the test classes that are retried as a whole.
 * Sent to the test workers, which can inspect the test classes.
 */
public final class TestRetryClassCriteria implements Serializable {
    private final Set<String> includeClasses;
    private final Set<String> includeAnnotationClasses;
    private final Set<String> excludeClasses;
    private final Set<String> excludeAnnotationClasses;
    private final Set<String> classRetryIncludeClasses;
    private final Set<String> classRetryIncludeAnnotationClasses;

    public TestRetryClassCriteria(
        Collection<String> includeClasses,
        Collection<String> includeAnnotationClasses,
        Collection<String> excludeClasses,
        Collection<String> excludeAnnotationClasses,
        Collection<String> classRetryIncludeClasses,
        Collection<String> classRetryIncludeAnnotationClasses
    ) {
        this.includeClasses = new HashSet<String>(includeClasses);
        this.includeAnnotationClasses = new HashSet<String>(includeAnnotationClasses);
        this.excludeClasses = new HashSet<String>(excludeClasses);
        this.excludeAnnotationClasses = new HashSet<String>(excludeAnnotationClasses);
        this.classRetryIncludeClasses = new HashSet<String>(classRetryIncludeClasses);
        this.classRetryIncludeAnnotationClasses = new HashSet<String>(classRetryIncludeAnnotationClasses);
    }

    /**
     * The criteria that let all test classes be retried, and no test class be retried as a whole.
     */
    public static TestRetryClassCriteria none() {
        return new TestRetryClassCriteria(
            Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet(),
            Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet()
        );
    }

    public Set<String> getIncludeClasses() {
        return includeClasses;
    }

    public Set<String> getIncludeAnnotationClasses() {
        return includeAnnotationClasses;
    }

    public Set<String> getExcludeClasses() {
        return excludeClasses;
    }

    public Set<String> getExcludeAnnotationClasses() {
        return excludeAnnotationClasses;
    }

    public Set<String> getClassRetryIncludeClasses() {
        return classRetryIncludeClasses;
    }

    public Set<String> getClassRetryIncludeAnnotationClasses() {
        return classRetryIncludeAnnotationClasses;
    }
}
