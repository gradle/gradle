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

package org.gradle.launcher.cli

import groovy.json.JsonSlurper
import org.gradle.launcher.bootstrap.ExecutionListener
import org.gradle.launcher.cli.converter.AgentOutputFiles
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

class AgentOutputTest extends Specification {
    @Rule
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def stdoutBytes = new ByteArrayOutputStream()
    def stderrBytes = new ByteArrayOutputStream()
    def stdout = new PrintStream(stdoutBytes, true)
    def stderr = new PrintStream(stderrBytes, true)
    def files = new AgentOutputFiles(tmpDir.testDirectory, tmpDir.file(".gradle/agent/builds/abc"))

    def "writes the start line, the log and the summary"() {
        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.log.write("Hello\n".bytes)
        output.finish()

        then:
        def lines = stdoutBytes.toString().readLines()
        lines.size() == 2
        json(lines[0]) == [type: "start", base_path: tmpDir.testDirectory.absolutePath, log_file: ".gradle/agent/builds/abc/build-output.log"]
        json(lines[1]).outcome == "SUCCESS"
        json(files.summaryFile.text) == json(lines[1])
        files.logFile.text == "Hello\n"
        stderrBytes.size() == 0
    }

    def "reports a failure passed to the listener"() {
        given:
        def delegate = Mock(ExecutionListener)
        def failure = new RuntimeException()

        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.recordingFailures(delegate).onFailure(failure)
        output.finish()

        then:
        1 * delegate.onFailure(failure)
        json(stdoutBytes.toString().readLines()[1]).outcome == "FAILED"
    }

    def "writes the rest of an unfinished line to the log before the summary"() {
        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.log.write("no line end".bytes)
        output.finish()

        then:
        files.logFile.text == "no line end"
    }

    def "prints the summary line when the summary file cannot be written"() {
        given:
        files.summaryFile.mkdirs()

        when:
        def output = AgentOutput.start(files, stdout, stderr)
        output.finish()

        then:
        def lines = stdoutBytes.toString().readLines()
        lines.size() == 2
        json(lines[1]).summary_file == ".gradle/agent/builds/abc/build-summary.json"
        stderrBytes.toString().startsWith("Could not write agent build summary ${files.summaryFile}")
    }

    private static Map<String, Object> json(String text) {
        new JsonSlurper().parseText(text) as Map<String, Object>
    }
}
