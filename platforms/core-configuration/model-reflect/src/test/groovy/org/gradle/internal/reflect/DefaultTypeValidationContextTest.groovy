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

package org.gradle.internal.reflect

import org.gradle.util.TestUtil
import spock.lang.Specification

import static org.gradle.internal.reflect.ProblemRecordingTypeValidationContext.MISSING_NORMALIZATION

class DefaultTypeValidationContextTest extends Specification {

    def problems = TestUtil.problemsService()

    def "keeps cacheability errors apart when they are not reported"() {
        given:
        def context = DefaultTypeValidationContext.withoutRootType(false, problems)

        when:
        visitError(context, MISSING_NORMALIZATION)
        visitError(context, "Other problem")

        then:
        context.errors*.definition*.id*.displayName == ["Other problem"]
        context.skippedCacheabilityErrors*.definition*.id*.displayName == [MISSING_NORMALIZATION]
        context.warnings.empty
    }

    def "reports cacheability errors as errors when asked to"() {
        given:
        def context = DefaultTypeValidationContext.withoutRootType(true, problems)

        when:
        visitError(context, MISSING_NORMALIZATION)
        visitError(context, "Other problem")

        then:
        context.errors*.definition*.id*.displayName == [MISSING_NORMALIZATION, "Other problem"]
        context.skippedCacheabilityErrors.empty
        context.warnings.empty
    }

    private void visitError(DefaultTypeValidationContext context, String problemName) {
        context.visitTypeError { problem ->
            problem
                .id(problems.groups.gradle.pluginValidation.problemId(problemName))
                .contextualLabel("test problem")
        }
    }
}
