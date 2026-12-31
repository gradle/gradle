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

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes {@link JsonObject}s, lists, strings, numbers and booleans as JSON.
 *
 * <p>The client has no JSON library on its classpath, and agent mode only needs to write simple values.</p>
 */
@NullMarked
final class SimpleJsonWriter {
    private static final String INDENT = "  ";

    private final StringBuilder builder = new StringBuilder();
    private final boolean pretty;

    private SimpleJsonWriter(boolean pretty) {
        this.pretty = pretty;
    }

    /**
     * Writes the value on a single line.
     */
    static String compact(JsonObject value) {
        SimpleJsonWriter writer = new SimpleJsonWriter(false);
        writer.writeValue(value, 0);
        return writer.builder.toString();
    }

    /**
     * Writes the value over multiple lines, indented by two spaces.
     */
    static String pretty(JsonObject value) {
        SimpleJsonWriter writer = new SimpleJsonWriter(true);
        writer.writeValue(value, 0);
        return writer.builder.toString();
    }

    private void writeValue(Object value, int depth) {
        if (value instanceof JsonObject) {
            writeObject((JsonObject) value, depth);
        } else if (value instanceof List) {
            writeArray((List<?>) value, depth);
        } else if (value instanceof String) {
            writeString((String) value);
        } else if (value instanceof Number || value instanceof Boolean) {
            builder.append(value);
        } else {
            throw new IllegalArgumentException("Cannot write " + value.getClass().getName() + " as JSON");
        }
    }

    private void writeObject(JsonObject object, int depth) {
        builder.append('{');
        Set<Map.Entry<String, Object>> fields = object.fields();
        Iterator<Map.Entry<String, Object>> entries = fields.iterator();
        while (entries.hasNext()) {
            Map.Entry<String, Object> entry = entries.next();
            newLine(depth + 1);
            writeString(entry.getKey());
            builder.append(pretty ? ": " : ":");
            writeValue(entry.getValue(), depth + 1);
            if (entries.hasNext()) {
                builder.append(',');
            }
        }
        if (!fields.isEmpty()) {
            newLine(depth);
        }
        builder.append('}');
    }

    private void writeArray(List<?> list, int depth) {
        builder.append('[');
        for (int i = 0; i < list.size(); i++) {
            newLine(depth + 1);
            writeValue(list.get(i), depth + 1);
            if (i < list.size() - 1) {
                builder.append(',');
            }
        }
        if (!list.isEmpty()) {
            newLine(depth);
        }
        builder.append(']');
    }

    private void newLine(int depth) {
        if (pretty) {
            builder.append('\n');
            for (int i = 0; i < depth; i++) {
                builder.append(INDENT);
            }
        }
    }

    private void writeString(String value) {
        builder.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    builder.append("\\\"");
                    break;
                case '\\':
                    builder.append("\\\\");
                    break;
                case '\n':
                    builder.append("\\n");
                    break;
                case '\r':
                    builder.append("\\r");
                    break;
                case '\t':
                    builder.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        builder.append(String.format("\\u%04x", (int) c));
                    } else {
                        builder.append(c);
                    }
            }
        }
        builder.append('"');
    }
}
