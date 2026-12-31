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

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a build in agent mode sends to the client for the summary, as a build event.
 */
@NullMarked
public final class AgentBuildDetails {

    private final TaskCounts tasks;
    private final TestCounts tests;
    private final ProblemCounts problems;
    private final List<FailureEntry> failures;
    private final List<ReportEntry> reports;

    public AgentBuildDetails(TaskCounts tasks, TestCounts tests, ProblemCounts problems, List<FailureEntry> failures, List<ReportEntry> reports) {
        this.tasks = tasks;
        this.tests = tests;
        this.problems = problems;
        this.failures = failures;
        this.reports = reports;
    }

    public TaskCounts getTasks() {
        return tasks;
    }

    public TestCounts getTests() {
        return tests;
    }

    public ProblemCounts getProblems() {
        return problems;
    }

    public List<FailureEntry> getFailures() {
        return failures;
    }

    public List<ReportEntry> getReports() {
        return reports;
    }

    /**
     * The number of tasks that ran, that were avoided and that failed. A failed task also counts as one that ran.
     */
    public static final class TaskCounts {
        private final int executed;
        private final int avoided;
        private final int failed;

        public TaskCounts(int executed, int avoided, int failed) {
            this.executed = executed;
            this.avoided = avoided;
            this.failed = failed;
        }

        public int getExecuted() {
            return executed;
        }

        public int getAvoided() {
            return avoided;
        }

        public int getFailed() {
            return failed;
        }
    }

    /**
     * The number of tests that passed, that failed and that were skipped.
     */
    public static final class TestCounts {
        private final long passed;
        private final long failed;
        private final long skipped;

        public TestCounts(long passed, long failed, long skipped) {
            this.passed = passed;
            this.failed = failed;
            this.skipped = skipped;
        }

        public long getPassed() {
            return passed;
        }

        public long getFailed() {
            return failed;
        }

        public long getSkipped() {
            return skipped;
        }
    }

    /**
     * The number of distinct problems that failed the build and that did not.
     */
    public static final class ProblemCounts {
        private final long failures;
        private final long warnings;

        public ProblemCounts(long failures, long warnings) {
            this.failures = failures;
            this.warnings = warnings;
        }

        public long getFailures() {
            return failures;
        }

        public long getWarnings() {
            return warnings;
        }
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

    /**
     * A report that the build wrote, with the file of each format.
     */
    public static final class ReportEntry {
        private final String name;
        private final @Nullable String task;
        private final boolean failed;
        private final boolean displayAtEndOfBuild;
        private final Map<String, File> formats;

        public ReportEntry(String name, @Nullable String task, boolean failed, boolean displayAtEndOfBuild, Map<String, File> formats) {
            this.name = name;
            this.task = task;
            this.failed = failed;
            this.displayAtEndOfBuild = displayAtEndOfBuild;
            this.formats = Collections.unmodifiableMap(new LinkedHashMap<>(formats));
        }

        public String getName() {
            return name;
        }

        public @Nullable String getTask() {
            return task;
        }

        public boolean isFailed() {
            return failed;
        }

        public boolean isDisplayAtEndOfBuild() {
            return displayAtEndOfBuild;
        }

        /**
         * The file of each format, by format name, in the order the report gives them.
         */
        public Map<String, File> getFormats() {
            return formats;
        }
    }
}
