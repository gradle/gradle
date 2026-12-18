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
package org.gradle.internal.buildevents;

import com.google.common.collect.ImmutableMap;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.Map;

/**
 * A report that the build wrote, with a file for each of its formats.
 */
public final class WrittenReport {
    private final String name;
    private final @Nullable String taskPath;
    private final boolean failed;
    private final boolean displayAtEndOfBuild;
    private final ImmutableMap<String, File> formats;

    /**
     * @param taskPath the path of the task in the build tree, or null for a report that belongs to the whole build
     * @param failed whether the report is about a failure of the build
     * @param displayAtEndOfBuild whether the report is worth showing at the end of the build, and not only in the full list
     * @param formats the file of each format, by format name
     */
    public WrittenReport(String name, @Nullable String taskPath, boolean failed, boolean displayAtEndOfBuild, Map<String, File> formats) {
        this.name = name;
        this.taskPath = taskPath;
        this.failed = failed;
        this.displayAtEndOfBuild = displayAtEndOfBuild;
        this.formats = ImmutableMap.copyOf(formats);
    }

    public String getName() {
        return name;
    }

    public @Nullable String getTaskPath() {
        return taskPath;
    }

    public boolean isFailed() {
        return failed;
    }

    public boolean isDisplayAtEndOfBuild() {
        return displayAtEndOfBuild;
    }

    public ImmutableMap<String, File> getFormats() {
        return formats;
    }

    @Override
    public String toString() {
        return "WrittenReport{name=" + name + ", taskPath=" + taskPath + ", failed=" + failed + ", displayAtEndOfBuild=" + displayAtEndOfBuild + ", formats=" + formats + '}';
    }
}
