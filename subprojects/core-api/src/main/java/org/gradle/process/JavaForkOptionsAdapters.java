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

import com.google.common.collect.ImmutableList;
import org.gradle.api.Task;
import org.gradle.api.internal.provider.views.MapPropertyMapView;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bridges of {@link JavaForkOptions}. They live here because classes nested in an interface are public.
 */
@NullMarked
class JavaForkOptionsAdapters {

    private JavaForkOptionsAdapters() {
    }

    static class SystemPropertiesAdapter {
        @BytecodeUpgrade
        static Map<String, Object> getSystemProperties(JavaForkOptions self) {
            return new SystemPropertiesView(self);
        }
    }

    /**
     * Gradle 9 returned a copy, except {@code JavaExec}, which returned an immutable list.
     */
    static class JvmArgsAdapter {
        @BytecodeUpgrade
        @SuppressWarnings("MixedMutabilityReturnType")
        static List<String> getJvmArgs(JavaForkOptions self) {
            List<String> jvmArgs = self.getJvmArgs().get();
            if (self instanceof Task && self instanceof JavaExecSpec) {
                return ImmutableList.copyOf(jvmArgs);
            }
            return new ArrayList<>(jvmArgs);
        }
    }

    /**
     * The map of Gradle 9 accepted a {@code null} value and passed it to the process as {@code -Dname}, as it does for an empty value.
     */
    private static class SystemPropertiesView extends MapPropertyMapView<String, Object> {
        SystemPropertiesView(JavaForkOptions options) {
            super(options.getSystemProperties());
        }

        @Override
        @Nullable
        public Object put(String key, @Nullable Object value) {
            return super.put(key, value == null ? "" : value);
        }

        @Override
        public void putAll(Map<? extends String, ?> m) {
            m.forEach(this::put);
        }
    }
}
