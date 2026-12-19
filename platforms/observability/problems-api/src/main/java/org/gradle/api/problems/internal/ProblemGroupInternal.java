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

package org.gradle.api.problems.internal;

import org.gradle.api.problems.ProblemGroup;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Internal view of a {@code ProblemGroup}.
 * <p>
 * Every {@code ProblemGroup} implements this type, because only Gradle can extend that class. Internal consumers such
 * as report and trace renderers work against this type, which also exposes the description that is not part of the
 * public API.
 */
public interface ProblemGroupInternal {

    /**
     * The name of the group, see {@code ProblemGroup#getName()}.
     */
    String getName();

    /**
     * The display name of the group. A group of the predefined hierarchy has its name as display name; a group created
     * with the deprecated {@code ProblemGroup.create} has the display name given there.
     * <p>
     * Carries the {@code Internal} suffix so that a Groovy build script cannot read it as the {@code displayName}
     * property that the public API had until Gradle 10.
     */
    String getDisplayNameInternal();

    /**
     * The parent group, or {@code null} for root groups. Internal code walks the hierarchy through this method.
     * <p>
     * Carries the {@code Internal} suffix so that a Groovy build script cannot read it as the {@code parent} property
     * that the public API had until Gradle 10.
     */
    @Nullable
    ProblemGroupInternal getParentInternal();

    /**
     * A description of what problems in this group are about, or {@code null} if the group has none.
     * <p>
     * Predefined groups have a description; groups created through the public API do not. Descriptions are
     * surfaced to consumers by Gradle-owned renderers (reports, traces) and are not part of the public API.
     */
    @Nullable
    String getDescription();

    /**
     * Views a group as {@code ProblemGroupInternal}.
     *
     * @throws IllegalArgumentException for a group that Gradle did not create, such as a mock
     */
    static ProblemGroupInternal of(ProblemGroup group) {
        if (!(group instanceof ProblemGroupInternal)) {
            throw new IllegalArgumentException("Problem group of type " + group.getClass().getName() + " is not supported. Use a group from Problems.getGroups().");
        }
        return (ProblemGroupInternal) group;
    }

    /**
     * Returns the display name of {@code group}.
     */
    static String displayNameOf(ProblemGroup group) {
        return of(group).getDisplayNameInternal();
    }

    /**
     * Returns the parent of {@code group}, or {@code null} for a root group.
     */
    @Nullable
    static ProblemGroup parentOf(ProblemGroup group) {
        // every implementation extends ProblemGroup
        return (ProblemGroup) of(group).getParentInternal();
    }

    /**
     * Structural equality shared by all implementations: two groups are equal if their names and parents are equal.
     */
    static boolean structurallyEquals(ProblemGroup self, @Nullable Object o) {
        if (self == o) {
            return true;
        }
        if (!(o instanceof ProblemGroup && o instanceof ProblemGroupInternal)) {
            return false;
        }
        ProblemGroup that = (ProblemGroup) o;
        return self.getName().equals(that.getName()) && Objects.equals(parentOf(self), parentOf(that));
    }

    /**
     * Hash code consistent with {@link #structurallyEquals(ProblemGroup, Object)}.
     */
    static int structuralHashCode(ProblemGroupInternal self) {
        return Objects.hash(self.getName(), self.getParentInternal());
    }
}
