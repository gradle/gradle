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

import org.gradle.api.Incubating;
import org.gradle.api.problems.internal.ProblemGroupInternal;
import org.gradle.api.problems.internal.ProblemIdentityFactory;
import org.jspecify.annotations.Nullable;

import javax.annotation.concurrent.Immutable;

/**
 * Represents a group of problems.
 * <p>
 * Groups are organized in hierarchy where the parent group should represent the more broad problem group.
 * <p>
 * Two problem groups are considered equal if their {@link #getName()} and their parents are equal.
 * <p>
 * Gradle provides a predefined hierarchy of groups, see {@link ProblemGroups}.
 *
 * @since 8.8
 * @see ProblemId
 */
@Incubating
@Immutable
public abstract class ProblemGroup {

    static {
        ProblemIdentityFactory.install(new DefaultProblemIdentityCreator());
    }

    ProblemGroup() {
        // Package-private, so that only the group types of this package can extend this class. Their constructors are
        // protected, because their implementations live in other modules, so a subclass that Gradle does not own
        // compiles and fails here.
        if (!(this instanceof ProblemGroupInternal)) {
            throw new UnsupportedOperationException("Subclassing " + ProblemGroup.class.getSimpleName() + " is not supported. Use the predefined groups from Problems.getGroups() instead.");
        }
    }

    /**
     * The name of the problem group.
     *
     * @since 8.8
     */
    public abstract String getName();

    /**
     * Creates a new root problem group i.e. a group with no parent.
     *
     * @param name the name of the group. Cannot be blank (i.e., {@code null}, empty string, or only whitespaces).
     * @param displayName the user-friendly display name of the group. Cannot be blank (i.e., {@code null}, empty string, or only whitespaces).
     * @return the new group
     * @since 8.13
     * @deprecated Use the predefined groups from {@link Problems#getGroups()} instead. For problems that fit no predefined root group,
     * create a sub-group with {@code getGroups().getOthers().group(name)}, see {@link RootProblemGroup#group(String)}.
     * This method will be removed in Gradle 11.
     */
    @Deprecated
    public static ProblemGroup create(String name, String displayName) {
        return new DefaultProblemGroup(name, displayName, null);
    }

    /**
     * Creates a new problem group.
     *
     * @param name the name of the group. Cannot be blank (i.e., {@code null}, empty string, or only whitespaces).
     * @param displayName the user-friendly display name of the group. Cannot be blank (i.e., {@code null}, empty string, or only whitespaces).
     * @param parent the parent group. May be {@code null} for root groups.
     * @return the new group
     * @since 8.13
     * @deprecated Use the predefined groups from {@link Problems#getGroups()} instead, and create sub-groups with
     * {@link RootProblemGroup#group(String)} or {@link SecondLevelProblemGroup#group(String)}.
     * This method will be removed in Gradle 11.
     */
    @Deprecated
    public static ProblemGroup create(String name, String displayName, @Nullable ProblemGroup parent) {
        return new DefaultProblemGroup(name, displayName, parent);
    }
}
