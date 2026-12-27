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

package org.gradle.api.problems;

import org.gradle.api.problems.internal.ProblemGroupInternal;
import org.gradle.util.internal.TextUtil;
import org.jspecify.annotations.Nullable;

import java.io.Serializable;

/**
 * A group outside the predefined hierarchy, as the deprecated {@code ProblemGroup.create} methods produce it.
 * <p>
 * Gradle's own code creates it through {@link org.gradle.api.problems.internal.ProblemIdentityFactory}.
 */
final class DefaultProblemGroup extends ProblemGroup implements ProblemGroupInternal, Serializable {

    private final String name;
    private final String displayNameInternal;
    @Nullable
    private final ProblemGroupInternal parentInternal;

    DefaultProblemGroup(String name, String displayName, @Nullable ProblemGroup parent) {
        validateFields(name, displayName);
        this.name = TextUtil.replaceLineSeparatorsOf(name, "");
        this.displayNameInternal = TextUtil.replaceLineSeparatorsOf(displayName, "");
        this.parentInternal = parent == null ? null : ProblemGroupInternal.of(parent);
    }

    private static void validateFields(String name, String displayName) {
        if (TextUtil.isBlank(name)) {
            throw new IllegalArgumentException("Problem group name must not be blank");
        }
        if (TextUtil.isBlank(displayName)) {
            throw new IllegalArgumentException("Problem group displayName must not be blank");
        }
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getDisplayNameInternal() {
        return displayNameInternal;
    }

    @Nullable
    @Override
    public ProblemGroupInternal getParentInternal() {
        return parentInternal;
    }

    @Nullable
    @Override
    public String getDescription() {
        return null;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        return ProblemGroupInternal.structurallyEquals(this, o);
    }

    @Override
    public int hashCode() {
        return ProblemGroupInternal.structuralHashCode(this);
    }
}
