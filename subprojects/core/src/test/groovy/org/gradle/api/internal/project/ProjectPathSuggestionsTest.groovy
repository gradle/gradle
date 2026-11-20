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

package org.gradle.api.internal.project

import org.gradle.api.UnknownProjectException
import org.gradle.api.problems.internal.ExceptionProblemRegistry
import org.gradle.api.problems.internal.ProblemInternal
import org.gradle.api.problems.internal.ProblemReporterInternal
import org.gradle.api.problems.internal.ProblemsInternal
import org.gradle.util.TestUtil
import spock.lang.Specification

/**
 * Tests {@link ProjectPathSuggestions}.
 */
class ProjectPathSuggestionsTest extends Specification {

    def problems = Stub(ProblemsInternal) {
        getGroups() >> TestUtil.problemsService().groups
        getInternalReporter() >> Stub(ProblemReporterInternal) {
            internalCreate(_) >> Stub(ProblemInternal)
        }
    }
    def exceptionProblemRegistry = new ExceptionProblemRegistry()

    def "appends close existing paths to the message"() {
        when:
        ProjectPathSuggestions.unknownProject(problems, exceptionProblemRegistry, ":", "Project not here.", requested, requested, existing)

        then:
        def e = thrown(UnknownProjectException)
        e.message == "Project not here." + suffix

        where:
        requested | existing                            | suffix
        ":fooo"   | [":foo", ":fop", ":unrelated"]      | " Some candidates are: ':foo', ':fop'."
        ":lob"    | [":lab", ":lub", ":lib", ":other"]  | " Some candidates are: ':lab', ':lib', ':lub'."
        ":b"      | [":", ":bb"]                        | " Some candidates are: ':bb'."
        ":zzzzzz" | [":foo"]                            | ""
    }

    def "associates a problem with the exception"() {
        when:
        ProjectPathSuggestions.unknownProject(problems, exceptionProblemRegistry, ":", "Project not here.", ":fooo", ":fooo", [":foo"])

        then:
        def e = thrown(UnknownProjectException)
        exceptionProblemRegistry.problemLocator.findAll(e).size() == 1
    }
}
