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

package org.gradle.launcher.cli.converter

import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

class AgentOutputFilesTest extends Specification {
    @Rule
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())
    def rootDir = tmpDir.file("project")

    def "gives the path of a file inside the base path relative to it"() {
        def files = new AgentOutputFiles(rootDir, rootDir.file(".gradle/agent/builds/abc"))

        expect:
        files.relativize(files.logFile) == ".gradle/agent/builds/abc/build-output.log"
        files.relativize(files.summaryFile) == ".gradle/agent/builds/abc/build-summary.json"
    }

    def "gives the absolute path of a file in #description"() {
        def invocationDir = tmpDir.file(dirName)
        def files = new AgentOutputFiles(rootDir, invocationDir)

        expect:
        files.relativize(files.logFile) == new File(invocationDir, "build-output.log").absolutePath

        where:
        description                                       | dirName
        "a directory outside the base path"               | "cache/abc"
        "a sibling directory whose name starts the same"  | "project-other/abc"
    }

    def "normalizes the paths it is given"() {
        def files = new AgentOutputFiles(new File(rootDir, "sub/.."), new File(rootDir, "sub/../.gradle/./abc"))

        expect:
        files.basePath == rootDir
        files.logFile == rootDir.file(".gradle/abc/build-output.log")
        files.relativize(files.logFile) == ".gradle/abc/build-output.log"
        files.relativize(new File(rootDir, "sub/../other.txt")) == "other.txt"
    }
}
