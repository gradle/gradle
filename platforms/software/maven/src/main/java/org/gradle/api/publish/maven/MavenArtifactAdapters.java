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

package org.gradle.api.publish.maven;

import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Bridges of {@link MavenArtifact}. They live here because classes nested in an interface are public.
 */
@NullMarked
class MavenArtifactAdapters {

    private MavenArtifactAdapters() {
    }

    static class ClassifierAdapter {
        // An empty classifier means "no classifier", which the eager getter returned as null
        @BytecodeUpgrade
        static @Nullable String getClassifier(MavenArtifact self) {
            String classifier = self.getClassifier().getOrNull();
            return classifier == null || classifier.isEmpty() ? null : classifier;
        }
    }
}
