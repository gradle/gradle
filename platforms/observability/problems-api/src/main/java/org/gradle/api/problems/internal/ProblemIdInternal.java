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
import org.gradle.api.problems.ProblemId;

/**
 * Internal view of a {@code ProblemId}.
 * <p>
 * Every {@code ProblemId} implements this type, because only Gradle can extend that class.
 */
public interface ProblemIdInternal {

    /**
     * The name of the problem, see {@code ProblemId#getName()}.
     */
    String getName();

    /**
     * The display name of the problem. An id created from a group of the predefined hierarchy has its name as display
     * name; an id created with the deprecated {@code ProblemId.create} has the display name given there.
     * <p>
     * Carries the {@code Internal} suffix so that a Groovy build script cannot read it as the {@code displayName}
     * property that the public API had until Gradle 10.
     */
    String getDisplayNameInternal();

    /**
     * The group of the problem, see {@code ProblemId#getGroup()}.
     */
    ProblemGroup getGroup();

    /**
     * Views an id as {@code ProblemIdInternal}.
     *
     * @throws IllegalArgumentException for an id that Gradle did not create, such as a mock
     */
    static ProblemIdInternal of(ProblemId id) {
        if (!(id instanceof ProblemIdInternal)) {
            throw new IllegalArgumentException("Problem id of type " + id.getClass().getName() + " is not supported. Create the id with problemId(name) on a group from Problems.getGroups().");
        }
        return (ProblemIdInternal) id;
    }

    /**
     * Returns the display name of {@code id}.
     */
    static String displayNameOf(ProblemId id) {
        return of(id).getDisplayNameInternal();
    }
}
