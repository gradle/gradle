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

import org.gradle.internal.IoActions;
import org.gradle.launcher.bootstrap.ExecutionListener;
import org.gradle.launcher.cli.converter.AgentOutputFiles;
import org.gradle.util.GradleVersion;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
    private final AgentOutputFiles files;
    private final PrintStream stdout;
    private final PrintStream stderr;
    private final OutputStream log;
    private final long startNanos;
    private volatile boolean failed;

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
     * Returns a listener that records a failure for the summary before passing it on.
     */
    ExecutionListener recordingFailures(ExecutionListener delegate) {
        return failure -> {
            failed = true;
            delegate.onFailure(failure);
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

        try {
            Files.write(files.getSummaryFile().toPath(), (SimpleJsonWriter.pretty(summary) + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            stderr.println("Could not write agent build summary " + files.getSummaryFile() + ": " + e);
            stderr.flush();
        }
        stdout.println(SimpleJsonWriter.compact(summary));
        stdout.flush();
    }
}
