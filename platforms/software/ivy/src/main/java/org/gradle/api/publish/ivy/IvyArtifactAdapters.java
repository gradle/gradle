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

package org.gradle.api.publish.ivy;

import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Bridges of {@link IvyArtifact}. They live here because classes nested in an interface are public.
 * An empty classifier or conf means "none", which the eager getters returned as null.
 */
@NullMarked
class IvyArtifactAdapters {

    private IvyArtifactAdapters() {
    }

    static class ClassifierAdapter {
        @BytecodeUpgrade
        static @Nullable String getClassifier(IvyArtifact self) {
            return emptyToNull(self.getClassifier().getOrNull());
        }
    }

    static class ConfAdapter {
        @BytecodeUpgrade
        static @Nullable String getConf(IvyArtifact self) {
            return emptyToNull(self.getConf().getOrNull());
        }
    }

    private static @Nullable String emptyToNull(@Nullable String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
