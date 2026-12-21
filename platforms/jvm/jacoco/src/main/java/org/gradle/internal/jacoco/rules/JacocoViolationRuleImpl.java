/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.internal.jacoco.rules;

import org.gradle.api.Action;
import org.gradle.api.internal.provider.DefaultListProperty;
import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.testing.jacoco.tasks.rules.JacocoLimit;
import org.gradle.testing.jacoco.tasks.rules.JacocoViolationRule;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class JacocoViolationRuleImpl implements JacocoViolationRule {

    private final Property<Boolean> enabled = new DefaultProperty<>(PropertyHost.NO_OP, Boolean.class).convention(true);
    private final Property<String> element = new DefaultProperty<>(PropertyHost.NO_OP, String.class).convention("BUNDLE");
    private final ListProperty<String> includes = new DefaultListProperty<>(PropertyHost.NO_OP, String.class).convention(Collections.singletonList("*"));
    private final ListProperty<String> excludes = new DefaultListProperty<>(PropertyHost.NO_OP, String.class).convention(Collections.emptyList());
    private final List<JacocoLimit> limits = new ArrayList<JacocoLimit>();

    @Override
    public Property<Boolean> getEnabled() {
        return enabled;
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled.set(enabled);
    }

    @Override
    public void setElement(String element) {
        this.element.set(element);
    }

    @Override
    public Property<String> getElement() {
        return element;
    }

    @Override
    public void setIncludes(List<String> includes) {
        this.includes.set(includes);
    }

    @Override
    public ListProperty<String> getIncludes() {
        return includes;
    }

    @Override
    public void setExcludes(List<String> excludes) {
        this.excludes.set(excludes);
    }

    @Override
    public ListProperty<String> getExcludes() {
        return excludes;
    }

    @Override
    public List<JacocoLimit> getLimits() {
        return Collections.unmodifiableList(limits);
    }

    @Override
    public JacocoLimit limit(Action<? super JacocoLimit> configureAction) {
        JacocoLimit limit = new JacocoLimitImpl();
        configureAction.execute(limit);
        limits.add(limit);
        return limit;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        JacocoViolationRuleImpl that = (JacocoViolationRuleImpl) o;
        return Objects.equals(enabled.getOrNull(), that.enabled.getOrNull())
            && Objects.equals(element.getOrNull(), that.element.getOrNull())
            && Objects.equals(includes.getOrNull(), that.includes.getOrNull())
            && Objects.equals(excludes.getOrNull(), that.excludes.getOrNull())
            && limits.equals(that.limits);
    }

    @Override
    public int hashCode() {
        return Objects.hash(enabled.getOrNull(), element.getOrNull(), includes.getOrNull(), excludes.getOrNull(), limits);
    }
}
