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

package org.gradle.api.problems

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

import static org.gradle.api.problems.fixtures.ReportingScript.getProblemReportingScript

class RemovedProblemIdentityApiIntegrationTest extends AbstractIntegrationSpec {

    def "a Groovy build script cannot call #call"() {
        given:
        buildFile getProblemReportingScript("""
            def group = problems.groups.others.group("Sample Group")
            def id = group.problemId("Sample problem")
            println("value: " + $call)
        """)

        when:
        fails("reportProblem")

        then:
        failure.assertHasCause("No signature of method: ${receiver}.${method}() is applicable for argument types: () values: []")

        where:
        call                     | receiver                                                       | method
        "group.getDisplayName()" | "org.gradle.api.problems.internal.DefaultSecondLevelProblemGroup" | "getDisplayName"
        "id.getDisplayName()"    | "org.gradle.api.problems.DefaultProblemId"                     | "getDisplayName"
        "group.getParent()"      | "org.gradle.api.problems.internal.DefaultSecondLevelProblemGroup" | "getParent"
    }

    def "a Groovy build script cannot read #expression"() {
        given:
        buildFile getProblemReportingScript("""
            def group = problems.groups.others.group("Sample Group")
            def id = group.problemId("Sample problem")
            def legacyGroup = ${ProblemGroup.name}.create("legacy", "Legacy", group)
            println("value: " + $expression)
        """)

        when:
        fails("reportProblem")

        then:
        failure.assertHasCause("No such property: ${property} for class: ${receiver}")

        where:
        expression                                      | receiver                                                                | property
        "problems.groups.others.displayName"            | "org.gradle.api.problems.internal.PredefinedOthersProblemGroup"         | "displayName"
        "problems.groups.others.parent"                 | "org.gradle.api.problems.internal.PredefinedOthersProblemGroup"         | "parent"
        "group.displayName"                             | "org.gradle.api.problems.internal.DefaultSecondLevelProblemGroup"       | "displayName"
        "group.parent"                                  | "org.gradle.api.problems.internal.DefaultSecondLevelProblemGroup"       | "parent"
        "group.group('Nested').displayName"             | "org.gradle.api.problems.internal.DefaultThirdLevelProblemGroup"        | "displayName"
        "group.group('Nested').parent"                  | "org.gradle.api.problems.internal.DefaultThirdLevelProblemGroup"        | "parent"
        "group.undefined.displayName"                   | "org.gradle.api.problems.internal.DefaultUndefinedProblemGroup"         | "displayName"
        "group.undefined.parent"                        | "org.gradle.api.problems.internal.DefaultUndefinedProblemGroup"         | "parent"
        "problems.groups.gradle.buildLogic.displayName" | "org.gradle.api.problems.internal.DefaultGradleSecondLevelProblemGroup" | "displayName"
        "problems.groups.gradle.buildLogic.parent"      | "org.gradle.api.problems.internal.DefaultGradleSecondLevelProblemGroup" | "parent"
        "id.displayName"                                | "org.gradle.api.problems.DefaultProblemId"                              | "displayName"
        "id.parent"                                     | "org.gradle.api.problems.DefaultProblemId"                              | "parent"
        "legacyGroup.displayName"                       | "org.gradle.api.problems.DefaultProblemGroup"                           | "displayName"
        "legacyGroup.parent"                            | "org.gradle.api.problems.DefaultProblemGroup"                           | "parent"
    }

    def "a Java plugin cannot subclass #type"() {
        given:
        file("buildSrc/src/main/java/Custom.java") << """
            import org.gradle.api.problems.*;

            public abstract class Custom extends $type {
            }
        """

        when:
        fails("help")

        then:
        failure.assertHasErrorOutput("$type() is not public in $type; cannot be accessed from outside package")

        where:
        type << ["ProblemGroup", "ProblemId"]
    }

    def "a Groovy build script cannot subclass #type"() {
        given:
        buildFile getProblemReportingScript("""
            new $type() {
                String getName() { "Custom" }
                $members
            }
        """)

        when:
        fails("reportProblem")

        then:
        failure.assertHasCause("class ProblemReportingTask\$1 tried to access method 'void org.gradle.api.problems.${type}.<init>()'")

        where:
        type           | members
        "ProblemGroup" | ""
        "ProblemId"    | "ProblemGroup getGroup() { null }"
    }

    def "a subclass of a group type fails when it is created"() {
        given:
        buildFile getProblemReportingScript("""
            new ThirdLevelProblemGroup() {
                String getName() { "Custom" }
                ProblemId problemId(String name) { null }
            }
        """)

        when:
        fails("reportProblem")

        then:
        failure.assertHasCause("Subclassing ProblemGroup is not supported. Use the predefined groups from Problems.getGroups() instead.")
    }
}
