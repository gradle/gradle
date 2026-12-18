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

package org.gradle.problems.internal.services;

import org.gradle.api.problems.Severity;
import org.gradle.api.problems.internal.DeprecationData;
import org.gradle.api.problems.internal.ProblemCounts;
import org.gradle.api.problems.internal.ProblemInternal;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Counts problems as failures or warnings, after {@link #start()} is called.
 * A problem is a failure when its severity is {@link Severity#ERROR}, or when it is a deprecation and deprecations fail the build.
 * Every other problem is a warning.
 */
@ServiceScope(Scope.BuildTree.class)
public class ProblemCounter implements ProblemCounts {
    private final boolean deprecationsFailBuild;
    private final AtomicLong failures = new AtomicLong();
    private final AtomicLong warnings = new AtomicLong();
    private volatile boolean started;

    public ProblemCounter(boolean deprecationsFailBuild) {
        this.deprecationsFailBuild = deprecationsFailBuild;
    }

    @Override
    public void start() {
        started = true;
    }

    void count(ProblemInternal problem) {
        if (!started) {
            return;
        }
        if (isFailure(problem)) {
            failures.incrementAndGet();
        } else {
            warnings.incrementAndGet();
        }
    }

    private boolean isFailure(ProblemInternal problem) {
        return problem.getDefinition().getSeverity() == Severity.ERROR
            || (deprecationsFailBuild && problem.getAdditionalData() instanceof DeprecationData);
    }

    @Override
    public long getFailures() {
        return failures.get();
    }

    @Override
    public long getWarnings() {
        return warnings.get();
    }
}
