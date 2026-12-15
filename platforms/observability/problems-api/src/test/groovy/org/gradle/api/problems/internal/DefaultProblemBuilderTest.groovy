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

package org.gradle.api.problems.internal


import org.gradle.api.problems.GradleProblemGroup
import org.gradle.api.problems.GradleSecondLevelProblemGroup
import org.gradle.api.problems.ProblemGroup
import org.gradle.api.problems.ProblemGroups
import org.gradle.api.problems.ProblemId
import org.gradle.internal.isolation.IsolatableFactory
import org.gradle.internal.problems.NoOpProblemDiagnosticsFactory
import org.gradle.internal.reflect.Instantiator
import org.gradle.tooling.internal.provider.serialization.PayloadSerializer
import spock.lang.Specification

import static org.gradle.internal.problems.NoOpProblemDiagnosticsFactory.EMPTY_STREAM

class DefaultProblemBuilderTest extends Specification {

    def problemGroup = ProblemGroup.create("group", "label")
    def problemId = ProblemId.create('id', 'Problem Id', problemGroup)
    def buildLogicGroup = ProblemGroup.create('Build Logic', 'Build Logic')
    def groups = Stub(ProblemGroups) {
        getGradle() >> Stub(GradleProblemGroup) {
            getBuildLogic() >> Stub(GradleSecondLevelProblemGroup) {
                problemId(_) >> { String name -> ProblemId.create(name, name, buildLogicGroup) }
            }
        }
    }

    def 'additionalData accepts GeneralDataInternalSpec'() {
        given:
        def problemBuilder = createProblemBuilder()

        when:
        def data = problemBuilder
            .id(problemId)
            .additionalDataInternal(GeneralDataSpec, spec -> {
                spec.put("key", "value")
            })
            .build().additionalData

        then:
        GeneralData.isInstance(data)
    }

    DefaultProblemBuilder createProblemBuilder() {
        new DefaultProblemBuilder(new ProblemsInfrastructure(new AdditionalDataBuilderFactory(), Mock(Instantiator.class), Mock(PayloadSerializer.class), Mock(IsolatableFactory), Mock(IsolatableToBytesSerializer), EMPTY_STREAM, groups))
    }

    def 'additionalData accepts DeprecationDataInternalSpec'() {
        given:
        def problemBuilder = createProblemBuilder()

        when:
        def data = problemBuilder
            .id(problemId)
            .additionalDataInternal(DeprecationDataSpec, spec -> {
                spec.type(DeprecationData.Type.USER_CODE_INDIRECT)
            })
            .build().additionalData

        then:
        DeprecationData.isInstance(data)
    }

    def 'additionalData accepts TypeValidationDataInternalSpec'() {
        given:
        def problemBuilder = createProblemBuilder()

        when:
        def data = problemBuilder
            .id(problemId)
            .additionalDataInternal(TypeValidationDataSpec, spec -> {
                spec.propertyName("propertyName")
                spec.parentPropertyName("parentPropertyName")
                spec.pluginId("pluginId")
                spec.typeName("typeName")
            })
            .build().additionalData

        then:
        TypeValidationData.isInstance(data)
    }

    def 'additionalData accepts PropertyTraceDataInternalSpec'() {
        given:
        def problemBuilder = createProblemBuilder()

        when:
        def data = problemBuilder
            .id(problemId)
            .additionalDataInternal(PropertyTraceDataSpec, spec -> {
                spec.trace("trace")
            })
            .build().additionalData

        then:
        PropertyTraceData.isInstance(data)
    }


    def 'additionalDataInternal fails with invalid type'() {
        given:
        def problemBuilder = createProblemBuilder()


        when:
        //noinspection GroovyAssignabilityCheck
        def problem = problemBuilder
            .id(problemId)
            .additionalDataInternal(NoOpProblemDiagnosticsFactory, spec -> {
                // won't reach here

            })
            .build()
        def data = problem.additionalData

        then:
        data == null
        problem.definition.id.name == 'Unsupported additional data type in reported problem'
        problem.definition.id.group == buildLogicGroup
    }

    def 'problem without id is reported in Build Logic'() {
        when:
        def problem = createProblemBuilder().build()

        then:
        problem.definition.id.name == 'Reported problem has no id'
        problem.definition.id.group == buildLogicGroup
    }

    def "keeps the group instance when building from name and group"() {
        given:
        def group = ProblemGroup.create("Root", "Root")
        def child = ProblemGroup.create("Child", "Child", group)

        when:
        def problem = createProblemBuilder().id("name", "display", child).build()

        then:
        problem.definition.id.group.is(child)
        ProblemGroupInternal.parentOf(problem.definition.id.group).is(group)
    }

    def "keeps the problem id instance"() {
        given:
        def id = ProblemId.create("name", "display", ProblemGroup.create("Root", "Root"))

        expect:
        createProblemBuilder().id(id).build().definition.id.is(id)
    }

    def "rejects a problem id that Gradle did not create"() {
        when:
        createProblemBuilder().id(Mock(ProblemId))

        then:
        def e = thrown(IllegalArgumentException)
        e.message.startsWith("Problem id of type ")
        e.message.endsWith(" is not supported. Create the id with problemId(name) on a group from Problems.getGroups().")
    }

    def "rejects a problem group that Gradle did not create"() {
        when:
        createProblemBuilder().id("name", "display", Mock(ProblemGroup))

        then:
        def e = thrown(IllegalArgumentException)
        e.message.startsWith("Problem group of type ")
        e.message.endsWith(" is not supported. Use a group from Problems.getGroups().")
    }

    def "can define contextual locations"() {
        given:
        def problemBuilder = createProblemBuilder()

        when:
        //noinspection GroovyAssignabilityCheck
        def problem = problemBuilder
            .id(problemId)
            .taskLocation(":taskPath")
            .build()


        then:
        problem.contextualLocations.every { it instanceof TaskLocation }
        problem.contextualLocations.collect { (it as TaskLocation).buildTreePath } == [':taskPath']
    }

    def "newlines from contextual labels are removed"() {
        given:
        def problemBuilder = createProblemBuilder()

        when:
        //noinspection GroovyAssignabilityCheck
        def problem = problemBuilder
            .id(problemId)
            .contextualLabel("line1\nline2\r\nline3")
            .build()

        then:
        problem.contextualLabel == "line1 line2 line3"
    }
}
