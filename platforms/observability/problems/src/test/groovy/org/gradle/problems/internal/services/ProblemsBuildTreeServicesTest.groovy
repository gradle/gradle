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

package org.gradle.problems.internal.services

import org.gradle.api.internal.StartParameterInternal
import org.gradle.api.logging.configuration.WarningMode
import org.gradle.api.problems.Severity
import org.gradle.api.problems.internal.DefaultDeprecationData
import org.gradle.api.problems.internal.DeprecationData
import org.gradle.api.problems.internal.ProblemCounts
import org.gradle.internal.service.ServiceRegistry
import org.gradle.internal.service.ServiceRegistryBuilder
import org.gradle.internal.service.scopes.Scope
import spock.lang.Specification

import static org.gradle.problems.internal.services.ProblemCounterTest.problem

class ProblemsBuildTreeServicesTest extends Specification {

    def "provides the problem counter as the problem counts"() {
        given:
        def services = services(WarningMode.Summary)

        when:
        def counts = services.getAll(ProblemCounts)

        then:
        counts.size() == 1
        counts[0].is(services.get(ProblemCounter))
    }

    def "counts deprecations as #expected with warning mode #warningMode"() {
        given:
        def counter = services(warningMode).get(ProblemCounter)
        counter.start()

        when:
        counter.count(problem(Severity.WARNING, new DefaultDeprecationData(DeprecationData.Type.USER_CODE_DIRECT)))

        then:
        [failures: counter.failures, warnings: counter.warnings] == counts

        where:
        warningMode         | expected   | counts
        WarningMode.Summary | "warnings" | [failures: 0, warnings: 1]
        WarningMode.All     | "warnings" | [failures: 0, warnings: 1]
        WarningMode.Fail    | "failures" | [failures: 1, warnings: 0]
    }

    private ServiceRegistry services(WarningMode warningMode) {
        def startParameter = Stub(StartParameterInternal) {
            getWarningMode() >> warningMode
        }
        return ServiceRegistryBuilder.builder()
            .scopeStrictly(Scope.BuildTree)
            .provider { it.add(StartParameterInternal, startParameter) }
            .provider(new ProblemsBuildTreeServices())
            .build()
    }
}
