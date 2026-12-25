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

package org.gradle.launcher.cli;

import org.jspecify.annotations.NullMarked;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * A JSON object for {@link SimpleJsonWriter}. Its fields are written in the order they were first put.
 */
@NullMarked
final class JsonObject {
    private final Map<String, Object> fields = new LinkedHashMap<>();

    /**
     * Sets the value of the field. The value must be a {@link JsonObject}, a list, a string, a number or a boolean.
     */
    JsonObject put(String name, Object value) {
        fields.put(name, value);
        return this;
    }

    Set<Map.Entry<String, Object>> fields() {
        return Collections.unmodifiableMap(fields).entrySet();
    }
}
