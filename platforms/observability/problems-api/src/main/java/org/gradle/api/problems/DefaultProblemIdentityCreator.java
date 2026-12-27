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

package org.gradle.api.problems;

import org.gradle.api.problems.internal.ProblemIdentityFactory;
import org.jspecify.annotations.Nullable;

/**
 * Gives {@link ProblemIdentityFactory} access to the package-private implementations of {@link ProblemGroup} and {@link ProblemId}.
 */
final class DefaultProblemIdentityCreator implements ProblemIdentityFactory.Creator {

    @Override
    public ProblemGroup group(String name, String displayName, @Nullable ProblemGroup parent) {
        return new DefaultProblemGroup(name, displayName, parent);
    }

    @Override
    public ProblemId problemId(String name, String displayName, ProblemGroup group) {
        return new DefaultProblemId(name, displayName, group);
    }
}
