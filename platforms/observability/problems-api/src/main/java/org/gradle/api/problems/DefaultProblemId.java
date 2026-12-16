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

import com.google.common.base.Objects;
import org.gradle.api.problems.internal.ProblemGroupInternal;
import org.gradle.api.problems.internal.ProblemIdInternal;
import org.gradle.util.internal.TextUtil;
import org.jspecify.annotations.Nullable;

import java.io.Serializable;

/**
 * The only implementation of {@link ProblemId}.
 * <p>
 * Gradle's own code creates it through {@link org.gradle.api.problems.internal.ProblemIdentityFactory}.
 */
final class DefaultProblemId extends ProblemId implements ProblemIdInternal, Serializable {

    private final String name;
    private final String displayNameInternal;
    private final ProblemGroup group;

    DefaultProblemId(String name, String displayName, ProblemGroup parent) {
        validateFields(name, displayName, parent);
        this.name = TextUtil.replaceLineSeparatorsOf(name, "");
        this.displayNameInternal = TextUtil.replaceLineSeparatorsOf(displayName, "");
        this.group = parent;
    }

    private static void validateFields(String name, String displayName, ProblemGroup parent) {
        if (TextUtil.isBlank(name)) {
            throw new IllegalArgumentException("Problem id name must not be blank");
        }
        if (TextUtil.isBlank(displayName)) {
            throw new IllegalArgumentException("Problem id displayName must not be blank");
        }
        if (parent == null) {
            throw new IllegalArgumentException("Problem id parent must not be null");
        }
        // fails for a group that Gradle did not create
        ProblemGroupInternal.of(parent);
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getDisplayNameInternal() {
        return displayNameInternal;
    }

    @Override
    public ProblemGroup getGroup() {
        return group;
    }

    @Override
    public String toString() {
        // a debugging aid; the rendering for humans, with quoting, lives in problems-rendering
        return name + " (in " + groupPath(group) + ")";
    }

    private static String groupPath(ProblemGroup group) {
        ProblemGroup parent = ProblemGroupInternal.parentOf(group);
        return parent == null ? group.getName() : groupPath(parent) + " > " + group.getName();
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ProblemId)) {
            return false;
        }

        ProblemId that = (ProblemId) o;

        if (!name.equals(that.getName())) {
            return false;
        }
        return group.equals(that.getGroup());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(name, group);
    }
}
