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

package org.gradle.internal.build.event.types;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What a build in agent mode sends to the client for the summary, as a build event.
 */
@NullMarked
public final class AgentBuildDetails {

    private final List<FailureEntry> failures;

    public AgentBuildDetails(List<FailureEntry> failures) {
        this.failures = failures;
    }

    public List<FailureEntry> getFailures() {
        return failures;
    }

    public static final class FailureEntry {
        private final @Nullable String where;
        private final String what;

        public FailureEntry(@Nullable String where, String what) {
            this.where = where;
            this.what = what;
        }

        public @Nullable String getWhere() {
            return where;
        }

        public String getWhat() {
            return what;
        }
    }
}
