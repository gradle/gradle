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

package org.gradle.internal.buildevents

import org.gradle.api.GradleException
import org.gradle.api.internal.artifacts.ivyservice.TypedResolveException
import org.gradle.api.logging.LogLevel
import org.gradle.api.logging.configuration.LoggingConfiguration
import org.gradle.api.problems.ProblemGroups
import org.gradle.api.problems.internal.ProblemInternal
import org.gradle.api.problems.internal.ProblemLocator
import org.gradle.api.problems.internal.ProblemsInternal
import org.gradle.execution.MultipleBuildFailures
import org.gradle.initialization.BuildClientMetaData
import org.gradle.internal.exceptions.ContextAwareException
import org.gradle.internal.exceptions.DefaultMultiCauseException
import org.gradle.internal.exceptions.LocationAwareException
import org.gradle.internal.exceptions.StyledException
import org.gradle.internal.logging.DefaultLoggingConfiguration
import org.gradle.internal.logging.text.StyledTextOutputFactory
import org.gradle.internal.logging.text.TestStyledTextOutput
import org.gradle.internal.problems.failure.DefaultFailureFactory
import org.gradle.internal.problems.failure.Failure
import org.gradle.internal.problems.failure.FailureFactory
import org.gradle.util.TestUtil
import spock.lang.Specification

import static org.gradle.internal.logging.text.StyledTextOutput.Style.Failure as FailureStyle
import static org.gradle.internal.logging.text.StyledTextOutput.Style.UserInput

class FailureTextRendererTest extends Specification {
    static final String MESSAGE = "<message>"
    static final String LOCATION = "<location>"

    final FailureFactory failureFactory = DefaultFailureFactory.withDefaultClassifier()
    final FailureTextRenderer renderer = new FailureTextRenderer()

    def "renders a single failure as one entry that matches the console"() {
        def failure = failureFactory.create(exception)

        when:
        def entries = renderer.render(failure)

        then:
        entries.size() == 1
        entries[0].where == consoleSection(failure, "* Where:")
        entries[0].what == consoleSection(failure, "* What went wrong:")

        where:
        exception << [
            new GradleException(MESSAGE),
            new GradleException(),
            new LocationAwareException(new RuntimeException(MESSAGE, new RuntimeException("<cause>")), LOCATION, 42),
            new LocationAwareException(new DefaultMultiCauseException(MESSAGE,
                new DefaultMultiCauseException("<cause1>", new RuntimeException("<cause1.1>"), new RuntimeException("<cause1.2>")),
                new DefaultMultiCauseException("<cause2>", new RuntimeException("<cause2.1>"))), LOCATION, 42),
            new ContextAwareException(new TypedResolveException("task dependencies", "org:example:1.0", [
                new DefaultMultiCauseException("first failure", new RuntimeException("ultimate cause")),
                new DefaultMultiCauseException("second failure", new RuntimeException("ultimate cause"))]))
        ]
    }

    def "renders the location of a failure as where"() {
        def failure = failureFactory.create(new LocationAwareException(new RuntimeException(MESSAGE), LOCATION, 42))

        when:
        def entries = renderer.render(failure)

        then:
        entries*.where == ["$LOCATION line: 42"]
        entries*.what == [MESSAGE]
    }

    def "renders no where for a failure without a location"() {
        def failure = failureFactory.create(new GradleException(MESSAGE))

        when:
        def entries = renderer.render(failure)

        then:
        entries*.where == [null]
        entries*.what == [MESSAGE]
    }

    def "renders one entry for each failure of a build with several failures"() {
        def failure = failureFactory.create(new MultipleBuildFailures([
            new LocationAwareException(new RuntimeException("<error1>"), LOCATION, 42),
            new RuntimeException("<error2>")
        ]))

        when:
        def entries = renderer.render(failure)

        then:
        entries*.where == ["$LOCATION line: 42", null]
        entries*.what == ["<error1>", "<error2>"]
    }

    def "renders the nested cause chain in what"() {
        def cause1 = new DefaultMultiCauseException("<cause1>", new RuntimeException("<cause1.1>"), new RuntimeException("<cause1.2>"))
        def cause2 = new DefaultMultiCauseException("<cause2>", new RuntimeException("<cause2.1>"))
        def failure = failureFactory.create(new ContextAwareException(new DefaultMultiCauseException(MESSAGE, cause1, cause2)))

        when:
        def entries = renderer.render(failure)

        then:
        entries*.what == ["""
            $MESSAGE
            > <cause1>
               > <cause1.1>
               > <cause1.2>
            > <cause2>
               > <cause2.1>
        """.stripIndent().trim()]
    }

    def "renders the problems of a failure in what"() {
        ProblemsInternal problems = TestUtil.problemsService()
        ProblemGroups groups = problems.groups
        def problem = problems.internalReporter.create(groups.compilation.java.problemId("Unused import")) {
            it.details("Import of java.util.List is not used")
            it.solution("Remove the import.")
        } as ProblemInternal
        def failure = failureFactory.create(new GradleException(MESSAGE), { [problem] } as ProblemLocator)

        when:
        def entries = renderer.render(failure)

        then:
        entries*.what == ["""
            $MESSAGE
            Unused import
              Import of java.util.List is not used
                Possible solution: Remove the import.
        """.stripIndent().trim()]
    }

    def "uses \\n as the line end"() {
        ProblemsInternal problems = TestUtil.problemsService()
        def problem = problems.internalReporter.create(problems.groups.compilation.java.problemId("Unused import")) {
            it.details("Import of java.util.List is not used")
        } as ProblemInternal
        def cause = new GradleException(MESSAGE)
        def failure = failureFactory.create(
            new ContextAwareException(new GradleException("<outer>", cause)),
            { it.is(cause) ? [problem] : [] } as ProblemLocator
        )

        when:
        def entries = renderer.render(failure)

        then:
        entries.size() == 1
        entries[0].what.contains("\n")
        !entries[0].what.contains("\r")
    }

    def "leaves out the line breaks at the end of what"() {
        def failure = failureFactory.create(new ContextAwareException(new GradleException(MESSAGE, new RuntimeException("<cause>\n\n"))))

        when:
        def entries = renderer.render(failure)

        then:
        entries*.what == ["$MESSAGE\n> <cause>"]
    }

    def "renders styled text as plain text"() {
        def message = "Could not resolve ${StyledException.style(UserInput, "org:example:1.0")}: ${StyledException.style(FailureStyle, "not found")}."
        def failure = failureFactory.create(new StyledException(message, (Throwable) null))

        when:
        def entries = renderer.render(failure)

        then:
        entries*.what == ["Could not resolve org:example:1.0: not found."]
    }

    private String consoleSection(Failure failure, String title) {
        def output = new TestStyledTextOutput().ignoreStyle()
        def factory = Stub(StyledTextOutputFactory) {
            create(BuildExceptionReporter, LogLevel.ERROR) >> output
        }
        LoggingConfiguration configuration = new DefaultLoggingConfiguration()
        new BuildExceptionReporter(factory, configuration, Stub(BuildClientMetaData), failureFactory).buildFinished(failure)

        def lines = output.value.readLines()
        def start = lines.indexOf(title)
        if (start < 0) {
            return null
        }
        def section = lines.drop(start + 1).takeWhile { !it.isEmpty() }
        return section.join("\n")
    }
}
