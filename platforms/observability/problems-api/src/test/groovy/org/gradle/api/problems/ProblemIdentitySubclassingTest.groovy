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

import spock.lang.Specification

class ProblemIdentitySubclassingTest extends Specification {

    def "a group type cannot be subclassed outside Gradle"() {
        when:
        new CustomGroup()

        then:
        def e = thrown(UnsupportedOperationException)
        e.message == "Subclassing ProblemGroup is not supported. Use the predefined groups from Problems.getGroups() instead."
    }

    def "the constructors of ProblemGroup and ProblemId are package-private"() {
        expect:
        type.declaredConstructors.every { it.modifiers == 0 }

        where:
        type << [ProblemGroup, ProblemId]
    }

    private static class CustomGroup extends ThirdLevelProblemGroup {
        String getName() { "Custom" }

        ProblemId problemId(String name) { null }
    }
}
