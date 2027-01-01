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

package org.gradle.api.internal.file.collections

import org.gradle.api.GradleException
import org.gradle.api.file.FileTreeElement
import org.gradle.api.file.FileVisitor
import org.gradle.api.file.RelativePath
import org.gradle.api.specs.Spec
import org.gradle.internal.nativeintegration.filesystem.FileSystem
import spock.lang.Issue
import spock.lang.Specification

import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.FileSystemLoopException
import java.nio.file.FileVisitResult
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicBoolean

class PathVisitorTest extends Specification {
    private static final Path SOURCE = Paths.get("source dir", "資料.txt")

    @Issue("https://github.com/gradle/gradle/issues/25117")
    def "reports the original failure when a filter queries a failed visit: #diagnostic, root: #root"() {
        given:
        def visitor = pathVisitor {
            assert it.path == (root ? "" : SOURCE.fileName.toString())
            it.isDirectory()
        }
        if (!root) {
            visitor.preVisitDirectory(SOURCE.parent, Stub(BasicFileAttributes) {
                isDirectory() >> true
            })
        }

        when:
        visitor.visitFileFailed(SOURCE, failure)

        then:
        def ex = thrown(UnsupportedOperationException)
        verifyAll {
            ex.cause.is(failure)
            ex.message == "Cannot determine whether '$SOURCE' is a directory because the path could not be visited ($diagnostic)."
        }

        where:
        root  | failure                                                        | diagnostic
        true  | new AccessDeniedException(SOURCE.toString())                   | "AccessDeniedException"
        true  | new NoSuchFileException(SOURCE.toString())                     | "NoSuchFileException"
        false | new AccessDeniedException(SOURCE.toString())                   | "AccessDeniedException"
        false | new NoSuchFileException(SOURCE.toString())                     | "NoSuchFileException"
        true  | new FileSystemException(SOURCE.toString(), null, "Disk error") | "FileSystemException: Disk error"
        false | new IOException("Device unavailable")                          | "IOException: Device unavailable"
        true  | new IOException(SOURCE.toString())                             | "IOException"
        false | new IOException() {}                                           | "IOException"
    }

    def "ignores a failed visit excluded by the filter"() {
        expect:
        pathVisitor { false }.visitFileFailed(SOURCE, new IOException()) == FileVisitResult.CONTINUE
    }

    def "reports the original I/O failure for an included path"() {
        given:
        def failure = new IOException()

        when:
        pathVisitor { true }.visitFileFailed(SOURCE, failure)

        then:
        def ex = thrown(GradleException)
        ex.message == "Could not read path '$SOURCE'."
        ex.cause.is(failure)
    }

    def "skips file system loops without evaluating the filter"() {
        given:
        def spec = Mock(Spec)

        when:
        def result = pathVisitor(spec).visitFileFailed(SOURCE, new FileSystemLoopException(SOURCE.toString()))

        then:
        result == FileVisitResult.CONTINUE
        0 * spec._
    }

    def "does not modify unsupported operation exceptions thrown by the filter"() {
        given:
        def failure = new UnsupportedOperationException("Filter failure")

        when:
        pathVisitor { throw failure }.visitFileFailed(SOURCE, new IOException())

        then:
        def ex = thrown(UnsupportedOperationException)
        ex.is(failure)
        ex.cause == null
    }

    private PathVisitor pathVisitor(Spec<FileTreeElement> spec) {
        new PathVisitor(spec, false, Stub(FileVisitor), new AtomicBoolean(), RelativePath.EMPTY_ROOT, Stub(FileSystem))
    }
}
