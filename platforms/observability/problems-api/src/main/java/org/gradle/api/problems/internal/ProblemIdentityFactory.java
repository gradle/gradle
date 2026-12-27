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
import org.jspecify.annotations.Nullable;

/**
 * Creates problem ids, and groups outside the predefined hierarchy, for Gradle's own code.
 * <p>
 * The constructors of {@link ProblemGroup} and {@link ProblemId} are package-private, so that only Gradle can extend
 * these classes. Their implementations therefore live in the public package, as package-private classes that code in
 * other packages cannot name. {@code ProblemGroup} installs a {@link Creator} here when it is initialized, and Gradle's
 * own code creates ids and groups through the static methods of this class.
 */
public final class ProblemIdentityFactory {

    /**
     * Creates the instances. Implemented in the package of {@link ProblemGroup}.
     */
    public interface Creator {
        ProblemGroup group(String name, String displayName, @Nullable ProblemGroup parent);

        ProblemId problemId(String name, String displayName, ProblemGroup group);
    }

    @Nullable
    private static volatile Creator creator;

    private ProblemIdentityFactory() {
    }

    /**
     * Called one time, by {@link ProblemGroup} when it is initialized.
     *
     * @throws IllegalStateException if a creator is already installed
     */
    public static synchronized void install(Creator newCreator) {
        if (creator != null) {
            throw new IllegalStateException("A creator of problem ids and groups is already installed");
        }
        creator = newCreator;
    }

    /**
     * Creates a group outside the predefined hierarchy.
     *
     * @param name the name of the group; must not be blank
     * @param displayName the display name of the group; must not be blank
     * @param parent the parent group, or {@code null} for a root group
     */
    public static ProblemGroup group(String name, String displayName, @Nullable ProblemGroup parent) {
        return creator().group(name, displayName, parent);
    }

    /**
     * Creates a problem id.
     *
     * @param name the name of the problem; must not be blank
     * @param displayName the display name of the problem; must not be blank
     * @param group the group of the problem
     */
    public static ProblemId problemId(String name, String displayName, ProblemGroup group) {
        return creator().problemId(name, displayName, group);
    }

    private static Creator creator() {
        Creator installed = creator;
        if (installed == null) {
            initialize(ProblemGroup.class);
            installed = creator;
            if (installed == null) {
                throw new IllegalStateException("ProblemGroup did not install a creator of problem ids and groups");
            }
        }
        return installed;
    }

    /**
     * Runs the static initializer of {@code type}, which a class literal alone does not do.
     */
    private static void initialize(Class<?> type) {
        try {
            Class.forName(type.getName(), true, type.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }
}
