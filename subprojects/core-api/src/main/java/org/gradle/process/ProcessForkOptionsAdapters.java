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

package org.gradle.process;

import org.gradle.api.internal.provider.views.MapPropertyMapView;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Bridges of {@link ProcessForkOptions}. They live here because classes nested in an interface are public.
 */
@NullMarked
class ProcessForkOptionsAdapters {

    private ProcessForkOptionsAdapters() {
    }

    static class EnvironmentAdapter {
        @BytecodeUpgrade
        static Map<String, Object> getEnvironment(ProcessForkOptions self) {
            return new EnvironmentView(self);
        }
    }

    /**
     * Writes go through {@link ProcessForkOptions#environment(String, Object)}, which accepts a {@code null} value as the map of Gradle 9 did.
     */
    private static class EnvironmentView extends MapPropertyMapView<String, Object> {
        private final ProcessForkOptions options;

        EnvironmentView(ProcessForkOptions options) {
            super(options.getEnvironment());
            this.options = options;
        }

        @Override
        @Nullable
        public Object put(String key, @Nullable Object value) {
            Object oldValue = get(key);
            options.environment(key, value);
            return oldValue;
        }

        @Override
        public void putAll(Map<? extends String, ?> m) {
            m.forEach(options::environment);
        }
    }
}
