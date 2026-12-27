/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.api.internal.tasks.compile

import com.sun.tools.javac.util.Context
import org.gradle.api.problems.SecondLevelProblemGroup
import org.gradle.api.problems.internal.ProblemInternal
import org.gradle.api.problems.internal.ProblemReporterInternal
import org.gradle.api.problems.internal.ProblemSpecInternal
import spock.lang.Specification

import javax.tools.Diagnostic
import javax.tools.JavaFileObject

import static javax.tools.Diagnostic.NOPOS

class DiagnosticToProblemListenerTest extends Specification {

    private static final String DIAGNOSTIC_DETAIL = "Error detail line 1${System.lineSeparator()}error detail line 2"
    private static final String DIAGNOSTIC_DETAIL_WITH_LINE_INFO = "Main.java:6: " + DIAGNOSTIC_DETAIL;

    def spec = Mock(ProblemSpecInternal)

    def diagnosticToProblemListener = new DiagnosticToProblemListener(null, null, null, false)

    def "classifies #diagnosticKind with warningsAsErrors=#warningsAsErrors"() {
        given:
        def problem = Stub(ProblemInternal)
        def reporter = Stub(ProblemReporterInternal) {
            internalCreate(_) >> problem
        }
        def listener = new DiagnosticToProblemListener(reporter, Mock(SecondLevelProblemGroup), new Context(), warningsAsErrors)
        def diagnostic = Stub(Diagnostic) {
            getKind() >> diagnosticKind
        }

        when:
        listener.report(diagnostic)

        then:
        listener.errors == (isError ? [problem] : [])
        listener.nonErrors == (isError ? [] : [problem])

        where:
        diagnosticKind                    | warningsAsErrors | isError
        Diagnostic.Kind.ERROR             | false            | true
        Diagnostic.Kind.WARNING           | false            | false
        Diagnostic.Kind.MANDATORY_WARNING | false            | false
        Diagnostic.Kind.WARNING           | true             | true
        Diagnostic.Kind.MANDATORY_WARNING | true             | true
        Diagnostic.Kind.NOTE              | true             | false
        Diagnostic.Kind.OTHER             | true             | false
    }

    def "file location is correctly reported"() {
        given:
        def diagnostic = getMockDiagnostics()
        diagnostic.source >> Mock(JavaFileObject) {
            name >> "SomeFile.java"
        }
        diagnostic.lineNumber >> NOPOS
        diagnostic.columnNumber >> NOPOS
        diagnostic.startPosition >> NOPOS
        diagnostic.endPosition >> NOPOS

        when:
        diagnosticToProblemListener.buildProblem(diagnostic, spec)

        then:
        1 * spec.fileLocation("SomeFile.java")
        0 * spec.lineInFileLocation(_)
        0 * spec.lineInFileLocation(_, _, _)
        0 * spec.lineInFileLocation(_, _, _, _)
        0 * spec.offsetInFileLocation(_, _, _, _)
        1 * spec.details(_)
    }

    def "file location, and line is correctly reported"() {
        given:
        def diagnostic = getMockDiagnostics()
        diagnostic.source >> Mock(JavaFileObject) {
            name >> "SomeFile.java"
        }
        diagnostic.lineNumber >> 1
        diagnostic.columnNumber  >> NOPOS
        diagnostic.startPosition >> NOPOS
        diagnostic.endPosition >> NOPOS

        when:
        diagnosticToProblemListener.buildProblem(diagnostic, spec)

        then:
        0 * spec.fileLocation("SomeFile.java")
        1 * spec.lineInFileLocation("SomeFile.java", 1)
        0 * spec.lineInFileLocation(_, _, _)
        0 * spec.lineInFileLocation(_, _, _, _)
        0 * spec.offsetInFileLocation(_, _, _, _)
        1 * spec.details(_)
    }


    def "file location, line, and column is correctly reported"() {
        given:
        def diagnostic = getMockDiagnostics()
        diagnostic.source >> Mock(JavaFileObject) {
            name >> "SomeFile.java"
        }
        diagnostic.lineNumber >> 1
        diagnostic.columnNumber >> 1
        diagnostic.startPosition  >> NOPOS
        diagnostic.endPosition >> NOPOS
        diagnostic.position >> NOPOS

        when:
        diagnosticToProblemListener.buildProblem(diagnostic, spec)

        then:
        0 * spec.fileLocation("SomeFile.java")
        // With a column number, the line-only location should not be reported ...
        0 * spec.lineInFileLocation("SomeFile.java", 1)
        // ... but the line and column location should be
        1 * spec.lineInFileLocation("SomeFile.java", 1, 1)
        0 * spec.lineInFileLocation(_, _, _, _)
        0 * spec.offsetInFileLocation(_, _, _, _)
        1 * spec.details(_)
    }

    def "when only start defined, no offset or slice location is reported"() {
        given:
        def diagnostic = getMockDiagnostics()
        diagnostic.source >> Mock(JavaFileObject) {
            name >> "SomeFile.java"
        }
        diagnostic.lineNumber >> 1
        diagnostic.columnNumber >> 1
        diagnostic.position >> NOPOS
        // Start is defined ...
        diagnostic.startPosition >> 1
        // ... but end is not
        diagnostic.endPosition >> NOPOS

        when:
        diagnosticToProblemListener.buildProblem(diagnostic, spec)

        then:
        // Behavior should be the same as when only line and column are defined
        0 * spec.fileLocation("SomeFile.java")
        0 * spec.lineInFileLocation(_, _)
        1 * spec.lineInFileLocation("SomeFile.java", 1, 1)
        0 * spec.lineInFileLocation(_, _, _, _)
        0 * spec.offsetInFileLocation(_, _, _, _)
        1 * spec.details(_)
    }

    def "when only the end is defined, no offset or slice location is reported"() {
        given:
        def diagnostic = getMockDiagnostics()
        diagnostic.source >> Mock(JavaFileObject) {
            name >> "SomeFile.java"
        }
        diagnostic.lineNumber >> 1
        diagnostic.columnNumber >> 1
        // Start is not defined ...
        diagnostic.startPosition >> NOPOS
        // ... but end is
        diagnostic.endPosition >> 1
        diagnostic.position >> NOPOS

        when:
        diagnosticToProblemListener.buildProblem(diagnostic, spec)

        then:
        // Behavior should be the same as when only line and column are defined
        0 * spec.fileLocation("SomeFile.java")
        0 * spec.lineInFileLocation(_, _)
        1 * spec.lineInFileLocation("SomeFile.java", 1, 1)
        0 * spec.lineInFileLocation(_, _, _, _)
        0 * spec.offsetInFileLocation(_, _, _, _)
        1 * spec.details(_)
    }

    def "when both start, position, and end are defined, an offset location is reported"() {
        given:
        def diagnostic = getMockDiagnostics()
        diagnostic.source >> Mock(JavaFileObject) {
            name >> "SomeFile.java"
        }
        diagnostic.lineNumber >> 1
        diagnostic.columnNumber >> 1
        // Start is defined ...
        diagnostic.startPosition >> 5
        // ... and so is position
        diagnostic.position >> 10
        // ... and so is end
        diagnostic.endPosition >> 20

        when:
        diagnosticToProblemListener.buildProblem(diagnostic, spec)

        then:
        0 * spec.fileLocation("SomeFile.java")
        0 * spec.lineInFileLocation(_, _)
        0 * spec.lineInFileLocation(_, _, _)
        1 * spec.lineInFileLocation("SomeFile.java", 1, 1, 10)
        0 * spec.offsetInFileLocation("SomeFile.java", 10, 10)
        1 * spec.details(_)
    }

    def "multiline diagnostic messages are composed into contextual message and details"() {
        given:
        def diagnostic = getMockDiagnostics()

        when:
        diagnosticToProblemListener.buildProblem(diagnostic, spec)

        then:
        // Only the first line of the message is used as the contextual message
        1 * spec.contextualLabel("Error detail line 1")
        1 * spec.details(DIAGNOSTIC_DETAIL_WITH_LINE_INFO)
    }

    Diagnostic<?> getMockDiagnostics() {
        return Mock(Diagnostic) {
            code >> "dummy.code"
            getMessage(_) >> DIAGNOSTIC_DETAIL
            toString() >> DIAGNOSTIC_DETAIL_WITH_LINE_INFO
            kind >> Diagnostic.Kind.ERROR
        }
    }

}
