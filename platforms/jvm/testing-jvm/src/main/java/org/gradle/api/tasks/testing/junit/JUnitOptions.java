/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.tasks.testing.junit;

import org.gradle.api.internal.provider.CollectionPropertyInternal;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.testing.TestFrameworkOptions;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

/**
 * The JUnit specific test options.
 * @since 0.7
 */
public abstract class JUnitOptions extends TestFrameworkOptions {

    /**
     * Creates the JUnit options.
     *
     * @since 0.7
     */
    @SuppressWarnings("this-escape")
    public JUnitOptions() {
        getIncludeCategories().convention(Collections.emptySet());
        getExcludeCategories().convention(Collections.emptySet());
    }

    /**
     * Copies the options from the source options into the current one.
     * @since 8.0
     */
    public void copyFrom(JUnitOptions other) {
        getIncludeCategories().set(other.getIncludeCategories().get());
        getExcludeCategories().set(other.getExcludeCategories().get());
    }

    /**
     * Include categories.
     *
     * @since 1.6
     */
    public JUnitOptions includeCategories(String... includeCategories) {
        appendAll(getIncludeCategories(), includeCategories);
        return this;
    }

    /**
     * Exclude categories.
     *
     * @since 1.6
     */
    public JUnitOptions excludeCategories(String... excludeCategories) {
        appendAll(getExcludeCategories(), excludeCategories);
        return this;
    }

    /**
     * The set of categories to run.
     * @since 1.6
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getIncludeCategories();

    /**
     * The set of categories to run.
     * @since 1.6
     */
    public void setIncludeCategories(Set<String> includeCategories) {
        getIncludeCategories().set(includeCategories);
    }

    /**
     * The set of categories to exclude.
     * @since 1.6
     */
    @Input
    @ReplacesEagerProperty
    public abstract SetProperty<String> getExcludeCategories();

    /**
     * The set of categories to exclude.
     * @since 1.6
     */
    public void setExcludeCategories(Set<String> excludeCategories) {
        getExcludeCategories().set(excludeCategories);
    }

    @SuppressWarnings("unchecked")
    private static void appendAll(SetProperty<String> property, String... values) {
        ((CollectionPropertyInternal<String, ?>) property).appendAll(Arrays.asList(values));
    }
}
