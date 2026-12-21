/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.integtests.tooling.r87

import org.gradle.integtests.tooling.fixture.TargetGradleVersion
import org.gradle.integtests.tooling.fixture.ToolingApiSpecification
import org.gradle.integtests.tooling.fixture.ToolingApiVersion
import org.gradle.integtests.tooling.r85.CustomModel
import org.gradle.tooling.events.ProgressEvent
import org.gradle.tooling.events.ProgressListener
import org.gradle.tooling.events.problems.ProblemEvent
import org.gradle.tooling.events.problems.SingleProblemEvent
import org.junit.jupiter.api.Assumptions

import static org.gradle.integtests.fixtures.AvailableJavaHomes.getJdk17
import static org.gradle.integtests.fixtures.AvailableJavaHomes.getJdk21
import static org.gradle.integtests.tooling.r86.ProblemsServiceModelBuilderCrossVersionSpec.getBuildScriptSampleContent

@TargetGradleVersion(">=8.7")
@ToolingApiVersion("=8.7")
class ProblemsServiceModelBuilderCrossVersionSpec extends ToolingApiSpecification {

    ProblemProgressListener listener

    def setup() {
        listener = new ProblemProgressListener()
    }

    def "Can use problems service in model builder and get failure objects"() {
        given:
        Assumptions.assumeTrue(javaHome != null)
        buildFile getBuildScriptSampleContent(false, false, targetVersion)

        when:
        withConnection {
            it.model(CustomModel)
                .setJavaHome(javaHome.javaHome)
                .addProgressListener(listener)
                .get()
        }
        def problems = getProblems()

        then:
        problems.size() == 0

        where:
        javaHome << [
            jdk17,
            jdk21
        ]
    }

    List<Object> getProblems() {
        listener.problems.collect { it.descriptor }
    }

    def "Can add additional metadata"() {
        given:
        buildFile getBuildScriptSampleContent(false, true, targetVersion)

        when:
        withConnection { connection ->
            connection.model(CustomModel)
                .addProgressListener(listener)
                .get()
        }


        then:
        def problems = getProblems()
        problems.size() == 0
    }

    class ProblemProgressListener implements ProgressListener {

        List<?> problems = []

        @Override
        void statusChanged(ProgressEvent event) {
            if (event instanceof ProblemEvent) {
                if (!(event instanceof SingleProblemEvent) || event.problem.definition.id.name != "executing-gradle-on-jvm-versions-and-lower") {
                    this.problems.add(event)
                }
            }
        }
    }
}
