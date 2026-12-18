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

import org.gradle.initialization.ReportedException;
import org.gradle.internal.IoActions;
import org.gradle.internal.build.event.types.AgentBuildDetails;
import org.gradle.launcher.bootstrap.ExecutionListener;
import org.gradle.launcher.cli.converter.AgentOutputFiles;
import org.gradle.util.GradleVersion;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * The output of a build in agent mode.
 *
 * <p>Standard output gets a start line in JSON when the build starts, and a summary line in JSON when it finishes.
 * All other output goes to the log file. The summary is also written to a file, over multiple lines.
 * A problem with either file never stops the summary line from being printed.</p>
 */
@NullMarked
final class AgentOutput {
    /**
     * The summary line on standard output keeps only this many lines of each failure's "what": half from the start and half from the end.
     * A line between the two halves tells how many lines are left out.
     */
    static final int MAX_WHAT_LINES_ON_STDOUT = 20;
    private static final int FIRST_WHAT_LINES_ON_STDOUT = MAX_WHAT_LINES_ON_STDOUT / 2;
    private static final int LAST_WHAT_LINES_ON_STDOUT = MAX_WHAT_LINES_ON_STDOUT - FIRST_WHAT_LINES_ON_STDOUT;

    private final AgentOutputFiles files;
    private final PrintStream stdout;
    private final PrintStream stderr;
    private final OutputStream log;
    private final long startNanos;
    private volatile boolean failed;
    private volatile @Nullable Throwable recordedFailure;
    private volatile @Nullable AgentBuildDetails buildDetails;

    private AgentOutput(AgentOutputFiles files, PrintStream stdout, PrintStream stderr, OutputStream log, long startNanos) {
        this.files = files;
        this.stdout = stdout;
        this.stderr = stderr;
        this.log = log;
        this.startNanos = startNanos;
    }

    /**
     * Opens the log file and writes the start line to standard output.
     */
    static AgentOutput start(AgentOutputFiles files, PrintStream stdout, PrintStream stderr) {
        long startNanos = System.nanoTime();
        OutputStream log;
        try {
            Files.createDirectories(files.getLogFile().getParentFile().toPath());
            log = new LineBufferingOutputStream(Files.newOutputStream(files.getLogFile().toPath()));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not open agent output file " + files.getLogFile(), e);
        }

        JsonObject start = new JsonObject()
            .put("type", "start")
            .put("base_path", files.getBasePath().getAbsolutePath())
            .put("log_file", files.relativize(files.getLogFile()));
        stdout.println(SimpleJsonWriter.compact(start));
        stdout.flush();

        return new AgentOutput(files, stdout, stderr, log, startNanos);
    }

    OutputStream getLog() {
        return log;
    }

    /**
     * Returns a listener that records a failure and the details of the build for the summary before passing them on.
     */
    ExecutionListener recordingFailures(ExecutionListener delegate) {
        return new ExecutionListener() {
            @Override
            public void onFailure(Throwable failure) {
                failed = true;
                recordedFailure = failure instanceof ReportedException ? failure.getCause() : failure;
                delegate.onFailure(failure);
            }

            @Override
            public void onBuildEvent(Object event) {
                if (event instanceof AgentBuildDetails) {
                    buildDetails = (AgentBuildDetails) event;
                }
                delegate.onBuildEvent(event);
            }
        };
    }

    /**
     * Closes the log file, then writes the summary to its file and to standard output.
     */
    void finish() {
        long durationMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        IoActions.closeQuietly(log);

        JsonObject summary = new JsonObject()
            .put("type", "summary")
            .put("gradle_version", GradleVersion.current().getVersion())
            .put("outcome", failed ? "FAILED" : "SUCCESS")
            .put("duration_ms", durationMillis)
            .put("base_path", files.getBasePath().getAbsolutePath())
            .put("summary_file", files.relativize(files.getSummaryFile()))
            .put("log_file", files.relativize(files.getLogFile()));
        AgentBuildDetails details = buildDetails;
        if (details != null) {
            summary.put("aggregates", aggregates(details));
        }
        JsonObject stdoutSummary = summary.copy();

        List<AgentBuildDetails.FailureEntry> failures = failures();
        if (!failures.isEmpty()) {
            List<JsonObject> fileFailures = new ArrayList<>(failures.size());
            List<JsonObject> stdoutFailures = new ArrayList<>(failures.size());
            for (AgentBuildDetails.FailureEntry failure : failures) {
                fileFailures.add(failureEntry(failure.getWhere(), failure.getWhat()));
                String cutWhat = firstAndLastLines(failure.getWhat());
                JsonObject stdoutFailure = failureEntry(failure.getWhere(), cutWhat == null ? failure.getWhat() : cutWhat);
                if (cutWhat != null) {
                    stdoutFailure.put("what_truncated", true);
                }
                stdoutFailures.add(stdoutFailure);
            }
            summary.put("failures", fileFailures);
            stdoutSummary.put("failures", stdoutFailures);
        }

        if (details != null) {
            List<JsonObject> fileReports = new ArrayList<>();
            List<JsonObject> stdoutReports = new ArrayList<>();
            for (AgentBuildDetails.ReportEntry report : details.getReports()) {
                fileReports.add(reportEntry(report, report.getFormats().keySet()));
                if (report.isDisplayAtEndOfBuild()) {
                    stdoutReports.add(reportEntry(report, Collections.singleton(mostMachineReadable(report.getFormats().keySet()))));
                }
            }
            if (!fileReports.isEmpty()) {
                summary.put("reports", fileReports);
            }
            if (!stdoutReports.isEmpty()) {
                stdoutSummary.put("reports", stdoutReports);
            }
        }

        try {
            Files.write(files.getSummaryFile().toPath(), (SimpleJsonWriter.pretty(summary) + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            stderr.println("Could not write agent build summary " + files.getSummaryFile() + ": " + e);
            stderr.flush();
        }
        stdout.println(SimpleJsonWriter.compact(stdoutSummary));
        stdout.flush();
    }

    private JsonObject reportEntry(AgentBuildDetails.ReportEntry report, Collection<String> formatNames) {
        JsonObject entry = new JsonObject().put("name", report.getName());
        if (report.getTask() != null) {
            entry.put("task", report.getTask());
        }
        JsonObject formats = new JsonObject();
        for (String formatName : formatNames) {
            formats.put(formatName, files.relativize(report.getFormats().get(formatName)));
        }
        return entry
            .put("failed", report.isFailed())
            .put("formats", formats);
    }

    /**
     * Returns the format that is the easiest for an agent to read. Of two formats that are equally easy, the first one wins.
     */
    private static String mostMachineReadable(Collection<String> formatNames) {
        String best = null;
        int bestRank = Integer.MAX_VALUE;
        for (String formatName : formatNames) {
            int rank = machineReadabilityRank(formatName);
            if (rank < bestRank) {
                best = formatName;
                bestRank = rank;
            }
        }
        return Objects.requireNonNull(best);
    }

    private static int machineReadabilityRank(String formatName) {
        switch (formatName) {
            case "url":
                return 0;
            case "json":
            case "sarif":
                return 1;
            case "junitXml":
            case "xml":
                return 2;
            case "txt":
            case "csv":
                return 3;
            case "html":
                return 5;
            default:
                return 4;
        }
    }

    private static JsonObject aggregates(AgentBuildDetails details) {
        AgentBuildDetails.TaskCounts tasks = details.getTasks();
        AgentBuildDetails.TestCounts tests = details.getTests();
        AgentBuildDetails.ProblemCounts problems = details.getProblems();
        JsonObject aggregates = new JsonObject()
            .put("tasks", new JsonObject()
                .put("executed", tasks.getExecuted())
                .put("avoided", tasks.getAvoided())
                .put("failed", tasks.getFailed()))
            .put("tests", new JsonObject()
                .put("passed", tests.getPassed())
                .put("failed", tests.getFailed())
                .put("skipped", tests.getSkipped()));
        if (problems.getFailures() > 0 || problems.getWarnings() > 0) {
            aggregates.put("problems", new JsonObject()
                .put("failures", problems.getFailures())
                .put("warnings", problems.getWarnings()));
        }
        return aggregates;
    }

    /**
     * The failures from the build, or else one entry for a failure that happened outside the build, such as a command line
     * that cannot be parsed or a daemon that stopped.
     */
    private List<AgentBuildDetails.FailureEntry> failures() {
        AgentBuildDetails details = buildDetails;
        if (details != null && !details.getFailures().isEmpty()) {
            return details.getFailures();
        }
        Throwable failure = recordedFailure;
        if (failure != null) {
            return Collections.singletonList(new AgentBuildDetails.FailureEntry(null, causeChain(failure)));
        }
        return Collections.emptyList();
    }

    /**
     * Returns the message of the failure, then a {@code > } line with the message of each cause.
     */
    private static String causeChain(Throwable failure) {
        StringBuilder what = new StringBuilder();
        String previous = null;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
            Throwable cause = current.getCause();
            String message = current.getMessage() == null ? current.getClass().getName() : current.getMessage();
            if (cause != null && message.equals(cause.toString())) {
                // Created from its cause only, so the cause tells the same
                continue;
            }
            if (message.equals(previous)) {
                continue;
            }
            if (what.length() > 0) {
                what.append("\n> ");
            }
            what.append(message);
            previous = message;
        }
        return what.toString();
    }

    private static JsonObject failureEntry(@Nullable String where, String what) {
        JsonObject entry = new JsonObject();
        if (where != null) {
            entry.put("where", where);
        }
        return entry.put("what", what);
    }

    /**
     * Returns the first and the last lines of the text, with a line between them that tells how many lines are left out.
     * Returns null when the text has no more than {@link #MAX_WHAT_LINES_ON_STDOUT} lines.
     */
    private static @Nullable String firstAndLastLines(String text) {
        String[] lines = text.split("\n", -1);
        if (lines.length <= MAX_WHAT_LINES_ON_STDOUT) {
            return null;
        }
        int leftOut = lines.length - MAX_WHAT_LINES_ON_STDOUT;
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < FIRST_WHAT_LINES_ON_STDOUT; i++) {
            builder.append(lines[i]).append('\n');
        }
        builder.append("... (").append(leftOut).append(leftOut == 1 ? " line" : " lines").append(" not shown)");
        for (int i = lines.length - LAST_WHAT_LINES_ON_STDOUT; i < lines.length; i++) {
            builder.append('\n').append(lines[i]);
        }
        return builder.toString();
    }
}
