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

package org.gradle.internal.jacoco;

import com.google.common.collect.ImmutableList;
import org.gradle.testing.jacoco.tasks.rules.JacocoViolationRule;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;

/**
 * The values of a {@link JacocoViolationRule}, passed to the coverage check worker.
 */
@NullMarked
public final class SerializableJacocoViolationRule implements Serializable {

    private final boolean enabled;
    private final String element;
    private final List<String> includes;
    private final List<String> excludes;
    private final List<SerializableJacocoLimit> limits;

    private SerializableJacocoViolationRule(boolean enabled, String element, List<String> includes, List<String> excludes, List<SerializableJacocoLimit> limits) {
        this.enabled = enabled;
        this.element = element;
        this.includes = includes;
        this.excludes = excludes;
        this.limits = limits;
    }

    public static SerializableJacocoViolationRule of(JacocoViolationRule rule) {
        return new SerializableJacocoViolationRule(
            rule.getEnabled().get(),
            rule.getElement().get(),
            ImmutableList.copyOf(rule.getIncludes().get()),
            ImmutableList.copyOf(rule.getExcludes().get()),
            rule.getLimits().stream().map(SerializableJacocoLimit::of).collect(ImmutableList.toImmutableList())
        );
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getElement() {
        return element;
    }

    public List<String> getIncludes() {
        return includes;
    }

    public List<String> getExcludes() {
        return excludes;
    }

    public List<SerializableJacocoLimit> getLimits() {
        return limits;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        SerializableJacocoViolationRule that = (SerializableJacocoViolationRule) o;
        return enabled == that.enabled
            && element.equals(that.element)
            && includes.equals(that.includes)
            && excludes.equals(that.excludes)
            && limits.equals(that.limits);
    }

    @Override
    public int hashCode() {
        return Objects.hash(enabled, element, includes, excludes, limits);
    }
}
