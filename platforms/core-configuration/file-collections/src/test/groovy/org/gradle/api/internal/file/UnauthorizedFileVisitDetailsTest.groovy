/*
 * Copyright 2026 Gradle and contributors.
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

package org.gradle.api.internal.file

import org.gradle.api.file.RelativePath
import spock.lang.Issue
import spock.lang.Specification

class UnauthorizedFileVisitDetailsTest extends Specification {
    private static final File SOURCE = new File("source dir", "資料.txt")

    @Issue("https://github.com/gradle/gradle/issues/25117")
    def "reports the operation and source path when a root cannot be visited: #operation"() {
        given:
        def details = new UnauthorizedFileVisitDetails(SOURCE, RelativePath.EMPTY_ROOT)

        when:
        action(details)

        then:
        def failure = thrown(UnsupportedOperationException)
        failure.message == "Cannot $operation because the path could not be visited."

        where:
        operation                                        | action
        "determine whether '$SOURCE' is a directory"     | { it.isDirectory() }
        "determine the last modified time of '$SOURCE'"  | { it.getLastModified() }
        "determine the size of '$SOURCE'"                | { it.getSize() }
        "open '$SOURCE'"                                 | { it.open() }
        "copy '$SOURCE' to an output stream"             | { it.copyTo(new ByteArrayOutputStream()) }
        "copy '$SOURCE' to a file"                       | { it.copyTo(new File("target.txt")) }
        "determine the permissions of '$SOURCE'"         | { it.getPermissions() }
    }

    def "provides path information and allows stopping the visit"() {
        given:
        def relativePath = new RelativePath(true, SOURCE.name)
        def details = new UnauthorizedFileVisitDetails(SOURCE, relativePath)

        when:
        details.stopVisiting()

        then:
        details.file == SOURCE
        details.name == SOURCE.name
        details.path == SOURCE.name
        details.relativePath == relativePath
    }
}
